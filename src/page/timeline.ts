import type { Json } from "./area.ts";
import { all } from "./areas/index.ts";
import { lost, post, together, type Author, type Post } from "./post.ts";

/** One line of a timeline, in the website's order. `key` names the occurrence, not the post. */
export interface Row {
  key: string;
  /** `post`, `gone`, `more`, `title`, `link`, or what an area's `items` names. */
  kind: string;
  post?: Post;
  /** What a row that is not a post shows. */
  data?: Json;
  /** Whom X described along with this row and the row does not show, such as who reposted the post. It counts for what may show of them elsewhere. */
  people?: Author[];
  /** Other posts that X sent for this place. They do not show, but what X said of them counts as well. */
  posts?: Post[];
  /** The row continues the conversation above or below it, so their avatars are joined. */
  above?: boolean;
  below?: boolean;
  /** The first row of a conversation module or a post on its own. */
  group: string;
  /** The row stands in for what the website sent before under this key or group. */
  instead?: string;
}

export interface Batch {
  rows: Row[];
  /** Sort position of the first row and of the place the next batch starts. */
  top: bigint;
  bottom: bigint;
  /** Sort position of the last row. Newer rows can come without a place to continue from. */
  low: bigint;
  more: boolean;
  /** Pagination can also stop without an explicit end from X. */
  ended?: boolean;
  /** The website says this continues what it sent before. */
  append: boolean;
  /** The conversation already in the list that these rows belong to. */
  into: string;
}

const NODES_MAX = 4_000;
/** A row travels in one piece, so it takes only so many. */
const PEOPLE_MAX = 20;

/** Finds the one `instructions` list in a reply without walking into the posts themselves. */
function instructions(root: unknown): Json[] | null {
  const queue: unknown[] = [root];
  let found: Json[] | null = null;
  for (let seen = 0; queue.length && seen < NODES_MAX; seen++) {
    const node = queue.shift();
    if (!node || typeof node !== "object" || Array.isArray(node)) continue;
    const list = (node as Json).instructions;
    if (Array.isArray(list)) {
      if (found) return null;
      found = list;
      continue;
    }
    queue.push(...Object.values(node));
  }
  return found;
}

const position = (value: unknown) => (typeof value === "string" && /^\d{1,20}$/.test(value) ? BigInt(value) : 0n);

function line(content: Json | undefined, key: string, group: string, focus: string): Row | null {
  if (!content) return null;
  if (content.__typename === "TimelineTimelineCursor") {
    return /ShowMore/.test(String(content.cursor_type))
      ? { key, kind: "more", group, data: { text: text(content.display_treatment?.action_text) || "Show replies" } } : null;
  }
  if (content.__typename !== "TimelineTweet") {
    const item = all("items")[content.__typename]?.(content);
    return item ? { key, group, ...item } : null;
  }
  const result = content.tweet_results?.result;
  const met: Author[] = [];
  const value = post(result, { full: !!focus && (result?.rest_id ?? result?.tweet?.rest_id) === focus, met });
  const people = met.length ? { people: met } : {};
  if (!value) {
    const { why } = lost(result);
    return { key, kind: "gone", group, ...(why ? { data: { why } } : {}), ...people };
  }
  if (content.promotedMetadata || content.promoted_metadata) value.ad = true;
  if (focus && (content.social_context || /recommend|suggest|promoted|related|who-to-follow/i.test(key + " " + group))) value.threadExcluded = true;
  const context = content.social_context;
  if (typeof context?.text === "string" && !value.repostedBy) {
    value.context = context.text.slice(0, 120);
    value.contextOf = context.context_type === "Pin" ? "pin" : /\/i\/communities\/(\d{1,20})$/.exec(context.landing_url?.url ?? "")?.[1] ?? "";
  }
  return { key, kind: "post", post: value, group, ...people };
}

/** A row that is not sent leaves what it said of people with one that is. */
function leave(row: Row, to: Row) {
  const quote = row.post?.quote;
  const said = [...row.people ?? [], ...(row.post ? [row.post.author] : []), ...(quote && "author" in quote ? [quote.author] : [])];
  if (said.length) to.people = [...to.people ?? [], ...said].slice(0, PEOPLE_MAX);
  const posts = [...row.posts ?? [], ...(row.post && row.post.id !== to.post?.id ? [row.post] : [])];
  if (posts.length) to.posts = [...to.posts ?? [], ...posts];
}

const text = (value: unknown, max = 160) => (typeof value === "string" ? value.slice(0, max) : "");

function moduleRows(list: unknown, key: string, focus: string): Row[] {
  if (!Array.isArray(list)) return [];
  return list.flatMap((item: Json) => {
    const row = line(item?.item?.itemContent ?? item?.item, String(item?.entry_id ?? ""), key, focus);
    return row && row.key ? [row] : [];
  });
}

/** Marks the rows of one conversation, so a line runs from each to the next. */
function joined(rows: Row[]): Row[] {
  rows.forEach((row, index) => {
    if (index > 0) row.above = true;
    if (index < rows.length - 1) row.below = true;
  });
  return rows;
}

function entryRows(entry: Json, focus: string): Row[] {
  const key = String(entry.entry_id ?? "");
  const content = entry.content;
  if (!key || !content) return [];
  if (!Array.isArray(content.items)) {
    const row = line(content.itemContent ?? content, key, key, focus);
    return row ? [row] : [];
  }
  const rows = moduleRows(content.items, key, focus);
  if (/Conversation/.test(String(content.display_type)) || /conversation/.test(key)) {
    joined(rows);
  }
  if (rows.length === 0) return rows;
  const title = text(content.header?.text);
  if (title && rows.every(row => row.kind === "person")) {
    // Suggested people carry their link beside the title.
    const to = text(content.footer?.landing_url?.url, 600);
    rows.unshift({ key: `${key}-title`, kind: "title", group: key, data: { text: /^who to follow$/i.test(title) ? "People to follow" : title, to } });
    return rows;
  }
  if (title) rows.unshift({ key: `${key}-title`, kind: "title", group: key, data: { text: title } });
  const link = text(content.footer?.text);
  if (link) rows.push({ key: `${key}-link`, kind: "link", group: key, data: { text: link, to: text(content.footer.landing_url?.url, 600) } });
  return rows;
}

/** One place in the list: the posts that X sent for it, and whether it sent a notice there as well. */
interface Spot { posts: Set<string>; gone: boolean }

/** The post that the name of an entry speaks of. In a module the name of each child ends with its own. */
const named = (key: string) => /.*(?:^|-)(?:tweet|conversationthread)-(\d{1,20})(?!\d)/.exec(key)?.[1];

/** Reads one timeline reply, or null when it is not one this version understands. */
export function timeline(data: unknown, focus = ""): Batch | null {
  const steps = instructions(data);
  return steps && together(gone => collect(steps, focus, gone));
}

function collect(steps: Json[], focus: string, gone: (id: string) => void): Batch | null {
  const rows: Row[] = [];
  const seen = new Map<string, Row>();
  let top = 0n;
  let bottom = 0n;
  let low = 0n;
  let more = false;
  let known = false;
  let append = false;
  let into = "";
  let ended = false;
  let bottomEnded = false;
  const spots = new Map<string, Spot>();
  const note = (row: Row) => {
    const spot = spots.get(row.key) ?? { posts: new Set(), gone: false };
    spots.set(row.key, spot);
    if (row.post) spot.posts.add(row.post.id);
    if (row.kind === "gone") {
      spot.gone = true;
      const id = named(row.key);
      if (id) spot.posts.add(id);
    }
  };
  /** One place in the list takes one row. The first one stays, and what a later one says of its post and people still counts. */
  const put = (row: Row) => {
    note(row);
    const same = seen.get(row.key);
    if (same) return leave(row, same);
    seen.set(row.key, row);
    rows.push(row);
  };
  const add = (entry: Json) => {
    const at = position(entry.sort_index);
    if (at > top) top = at;
    const content = entry.content;
    if (content?.__typename === "TimelineTimelineCursor" && /^(Top|Bottom)$/.test(content.cursor_type)) {
      if (content.cursor_type === "Bottom" && typeof content.value === "string") {
        // Lists of people end with a cursor that points at 0.
        more = !content.value.startsWith("0|");
        bottom = at;
      }
      return;
    }
    if (!low || at < low) low = at;
    entryRows(entry, focus).forEach(put);
  };
  const replace = (entry: Json, old: string) => {
    if (entry.content?.__typename === "TimelineTimelineCursor") return add(entry);
    const key = String(entry.entry_id ?? "");
    const found = entryRows(entry, focus);
    // What cannot be read any more takes the old row away all the same.
    const next: Row[] = (found.length ? found : [{ key, kind: "gone", group: key }]).map(row => ({ ...row, instead: old }));
    const first = next[0];
    if (!first) return;
    const rest: Row[] = [];
    let at = -1;
    for (const row of rows) {
      if (row.key !== old && row.group !== old) rest.push(row);
      else {
        if (at < 0) at = rest.length;
        leave(row, first);
      }
    }
    // One entry in place of another is the same place under a new name. The children of a module each have their own.
    const single = old !== key && next.length === 1 && first.key === key;
    if (single && first.kind === "gone") note({ ...first, key: old });
    const spot = spots.get(old);
    if (single && spot) {
      const other = spots.get(key);
      other?.posts.forEach(id => spot.posts.add(id));
      if (other?.gone) spot.gone = true;
      spots.set(key, spot);
    }
    next.forEach(note);
    rest.splice(at < 0 ? rest.length : at, 0, ...next);
    rows.splice(0, rows.length, ...rest);
    for (const row of next) seen.set(row.key, row);
  };
  for (const step of steps) {
    switch (step.__typename) {
      case "TimelinePinEntry": {
        known = true;
        const at = rows.length;
        if (step.entry) add(step.entry);
        const pinned = rows.splice(at);
        for (const row of pinned) if (row.post) row.post.pinned = true;
        rows.unshift(...pinned);
        break;
      }
      case "TimelineAddEntries": known = true; (step.entries ?? []).forEach(add); break;
      case "TimelineAddToModule":
        known = append = true;
        into = String(step.module_entry_id ?? "");
        joined(moduleRows(step.module_items, into, focus)).forEach(put);
        if (rows[0]) rows[0].above = true;
        break;
      case "TimelineReplaceEntry":
        known = append = true;
        if (step.entry) replace(step.entry, String(step.entry_id_to_replace ?? step.entry.entry_id ?? ""));
        break;
      case "TimelineTerminateTimeline":
        if (step.direction !== "Top") ended = true;
        if (step.direction === "Bottom") bottomEnded = true;
        break;
    }
  }
  if (!known) {
    if (!ended) return null;
    // The end is all this reply holds.
    append = true;
  }
  for (const spot of spots.values()) if (spot.gone) spot.posts.forEach(gone);
  // A reply with a cursor and no posts is how the website ends a list.
  if (rows.length === 0 || ended) more = false;
  return { rows, top, bottom, low, more, append, into, ended: bottomEnded };
}
