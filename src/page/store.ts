import type { PageRuntime } from "@moksha/page";
import { asked, holder, onMove } from "./holders.ts";
import type { Batch, Row } from "./timeline.ts";

/**
 * What the page holds for one list, such as `home:for-you`, `bookmarks` or `post:<id>`.
 * Kotlin reads `batches` replies in order from the `batch` feed under `<list>/<run>/<number>`.
 */
interface List {
  run: string;
  batches: number;
  newer: number;
  rows: number;
  top: bigint;
  bottom: bigint;
  more: boolean;
  ended: boolean;
  problem: string;
  /** Replies seen, good or bad. The evidence that asking for more had an answer. */
  replies: number;
  /** When it turned out that what stood here may belong to another list, or 0. */
  disputed: number;
  order: string[];
  /** The handle of the person whose list this is, or "". */
  person: string;
  /** Their ID and when they were first named, as far as X has said who has the handle. */
  owner: string;
  ownerAt: number;
  /** When X was asked for its first rows. */
  asked: number;
}

const LISTS_MAX = 40;
const lists = new Map<string, List>();
let runs = 0;
let page: PageRuntime | null = null;

export function connect(runtime: PageRuntime) {
  page = runtime;
}

const told = new Map<string, string>();

/** Every list starts again, and a record is sent even if it reads like the last one. */
export function forgetLists() {
  lists.clear();
  told.clear();
}
const encoder = new TextEncoder();
/** How much of a record [value] takes on its way, where every quote and line break counts twice. */
export const bytes = (value: unknown) => encoder.encode(JSON.stringify(JSON.stringify(value))).length;
/** The most one record can hold, in bytes. Whoever publishes a longer list leaves some of it out and says so. */
export const RECORD_MAX = 150_000;
let version = 0;

/**
 * Publishes one record of its own. The same value twice is sent once. X's page can hand over only about 32,000 bytes at
 * once, so a record travels in parts. Their keys say which record they belong to and how many there are.
 */
export function info(key: string, value: Record<string, unknown>) {
  const encoded = JSON.stringify(value);
  if (told.get(key) === encoded) return;
  told.delete(key);
  told.set(key, encoded);
  if (told.size > LISTS_MAX) told.delete(told.keys().next().value!);
  const parts = encoded.match(/[^]{1,5000}(?![\udc00-\udfff])/g)!;
  version++;
  page?.feed("info", key).publish(parts.map((part, at) => ({ key: `${version}/${at}/${parts.length}`, value: { text: part } })), { complete: true });
}

export const list = (key: string) => lists.get(key);

function open(key: string, person = ""): List {
  const now = person ? holder(person) : undefined;
  const fresh: List = {
    run: `${Date.now().toString(36)}-${++runs}`, batches: 0, newer: 0, rows: 0, top: 0n, bottom: 0n,
    more: true, ended: false, problem: "", replies: lists.get(key)?.replies ?? 0,
    disputed: lists.get(key)?.disputed ?? 0, order: [],
    person: person.toLowerCase(), owner: now?.id ?? "", ownerAt: now?.from ?? 0, asked: asked(),
  };
  lists.delete(key);
  lists.set(key, fresh);
  if (lists.size > LISTS_MAX) lists.delete(lists.keys().next().value!);
  return fresh;
}

function announce(key: string, current: List) {
  const { run, batches, newer, more, ended, problem, replies, disputed, person, owner, ownerAt } = current;
  page?.feed("timeline", key).set({ run, batches, newer, more, ended, problem, replies, disputed, ...(person ? { owner, ownerAt } : {}) });
}

/** How long before X named the owner a list can have been asked for and still be theirs. A page asks for both at once. */
const TOGETHER = 60_000;

// A list that belonged to whoever had the handle before says nothing of its owner now. One that came before the first word
// of who that is belongs to them.
onMove((handle, now) => {
  for (const [key, current] of lists) {
    if (current.person !== handle || current.owner && current.owner === now?.id) continue;
    if (!current.owner && now && !now.passed && now.from - current.asked < TOGETHER) {
      Object.assign(current, { owner: now.id, ownerAt: now.from });
      announce(key, current);
    } else lists.delete(key);
  }
});

function send(key: string, rows: Row[]) {
  page?.feed("batch", key).publish(rows.map(({ key: id, ...value }) => ({ key: id, value })), { complete: true });
}

/** Lists the website asks for newer rows of. An empty answer from their top says nothing about the end. */
const POLLED = /^(home|notifications|search:latest):/;

/** Places a reply by its sort position: after what is held, before it, or as a new start. `restart` is false for a reply known to continue a list. [person] is the handle it was asked by. */
export function accept(key: string, batch: Batch, restart?: boolean, person = "") {
  const now = person ? holder(person) : undefined;
  // What X was asked for before the handle passed on is about the one who had it then.
  if (now?.passed && asked() && asked() < now.from) return;
  // Neither can the rest of a list follow one that is gone.
  if (now?.passed && batch.append && !lists.get(key)?.batches) return reject(key, "changed", person);
  let current = restart ? undefined : lists.get(key);
  // A page that starts from the website's own saved copy asks only for the rest. An empty rest says nothing about the list.
  if (restart === false && !current?.batches && batch.rows.length === 0) return;
  const ids = batch.rows.flatMap(row => (row.post ? [row.post.id] : []));
  if (current?.batches) {
    // The next page may start at the very place the last one ended, and its own top mark is one above that.
    if (batch.append || batch.top < current.bottom || (batch.top <= current.bottom + 1n && batch.top > 0n)) {
      current.replies++;
      current.problem = "";
      // The website answered with the same place again, so asking once more would not move on.
      if (!batch.into) {
        current.more = batch.more && (batch.append ? batch.rows.length > 0 : batch.bottom < current.bottom);
        current.ended = batch.ended === true;
      }
      if (batch.rows.length) {
        send(`${key}/${current.run}/${current.batches++}`, batch.rows);
        current.order.push(...ids);
      }
      if (batch.bottom) current.bottom = batch.bottom;
      return announce(key, current);
    }
    if (batch.rows.length === 0) {
      current.replies++;
      // Nothing below the last place held is the end too.
      if (batch.bottom ? batch.bottom === current.bottom : !POLLED.test(key) || (batch.top > 0n && batch.top < current.top)) current.more = false;
      return announce(key, current);
    }
    if (batch.bottom ? batch.bottom >= current.top : batch.low > current.top) {
      current.replies++;
      send(`${key}/${current.run}/new${current.newer++}`, batch.rows);
      current.order.unshift(...ids);
      current.top = batch.top;
      return announce(key, current);
    }
  }
  current = open(key, person);
  current.replies++;
  current.top = batch.top;
  current.bottom = batch.bottom;
  current.more = batch.more;
  current.ended = batch.ended === true;
  current.order = ids;
  send(`${key}/${current.run}/0`, batch.rows);
  current.batches = 1;
  announce(key, current);
}

/** Takes back all that was told of a list, since nobody can say any more that it belongs there. */
export function withdraw(key: string) {
  const current = open(key, lists.get(key)?.person);
  current.disputed = Date.now();
  current.problem = "failed";
  announce(key, current);
}

export function reject(key: string, problem: string, person = "") {
  const current = lists.get(key) ?? open(key, person);
  current.replies++;
  current.ended = false;
  current.problem = problem;
  announce(key, current);
}
