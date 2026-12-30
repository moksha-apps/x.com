/**
 * Who has which handle. X names people and their lists by handle, and a handle can pass to somebody else, so every answer
 * that names a person says who has it, and the answer to the latest question counts.
 */

/** When X was asked for what is being read now, or 0 outside an answer. */
let moment = 0;
/** Everything the answer being read has said of one thing, by its ID. */
let said = new Map<string, unknown[]>();

export const asked = () => moment;

/** Reads one answer. Everybody it names is known to be who they were at that time, also when it is read late. */
export function during<T>(at: number, read: () => T): T {
  const before = moment;
  const other = said;
  moment = at;
  said = new Map();
  try { return read(); } finally { moment = before; said = other; }
}

/** All that this answer has said of the post with this [id], with what it says [now]. Outside an answer that is alone. */
export function copies<T>(id: string, now: T): T[] {
  const all = moment ? said.get(id) as T[] ?? [] : [];
  all.push(now);
  if (moment) said.set(id, all);
  return all;
}

interface Holder {
  /** Empty when X found nobody there. */
  id: string;
  /** When X was first asked for an answer that named them here, and last. */
  from: number;
  at: number;
  /** Somebody else had it before. */
  passed: boolean;
}

const HOLDERS_MAX = 1_000;
const claims = new Map<string, Holder>();
/** The handle each person had last, by their ID. */
const names = new Map<string, { handle: string; at: number }>();
const acts: ((handle: string, now?: Holder) => void)[] = [];

/** Tells [act] of each handle that has a new holder, or none. */
export function onMove(act: typeof acts[number]) { acts.push(act); }

function keep<T>(map: Map<string, T>, key: string, value: T) {
  map.delete(key);
  map.set(key, value);
  if (map.size > HOLDERS_MAX) map.delete(map.keys().next().value!);
}

/** Who has this handle now, if X has said so and they have not left it. */
export function holder(handle: string): Holder | undefined {
  const name = handle.toLowerCase();
  const claim = claims.get(name);
  return claim?.id && names.get(claim.id)?.handle === name ? claim : undefined;
}

/** How long before X named the holder a list can have been asked for and still be theirs. A page asks for both at once. */
const TOGETHER = 60_000;

/** A list by this handle that was asked for before this time may be somebody else's. */
export function since(handle: string): number {
  const name = handle.toLowerCase();
  const claim = claims.get(name);
  if (!claim) return 0;
  const last = names.get(claim.id);
  if (claim.id && last && last.handle !== name) return last.at;
  return claim.passed ? claim.from : claim.from - TOGETHER;
}

/** The person with this [id] had the [handle] when X was asked, or with no ID nobody had it. */
export function learn(id: string, handle: string, at = moment) {
  if (!at || !handle) return;
  const name = handle.toLowerCase();
  const left = names.get(id)?.handle;
  const before = new Map([name, ...(left ? [left] : [])].map(each => [each, holder(each)?.id]));
  if (id && at >= (names.get(id)?.at ?? 0)) keep(names, id, { handle: name, at });
  const last = claims.get(name);
  if (at >= (last?.at ?? 0)) keep(claims, name, last?.id === id ? { ...last, at } : { id, at, from: at, passed: !!last });
  // An answer that comes late can still say that somebody else had it in between.
  const late = !!last && at < last.at && last.id !== id && (!last.passed || at >= last.from);
  if (late) keep(claims, name, { ...last, passed: true, from: at >= last.from ? last.at : last.from });
  for (const [each, was] of before) if (late && each === name || holder(each)?.id !== was) acts.forEach(act => act(each, holder(each)));
}

export function forgetHolders() {
  claims.clear();
  names.clear();
}
