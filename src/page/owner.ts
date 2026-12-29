import type { NetResponse } from "@moksha/page";
import { viewer } from "./identity.ts";

/** Who the page was last read for, and since when. X can change the account without a new document. */
let owner = "";
let since = 0;

/** Answers that came while the page did not say whose they are. Each waits for the page to name somebody again. */
let held: { asker: string; response: NetResponse; use: () => void }[] = [];
const HELD = 60;

/**
 * True when [id] takes the place of somebody else, so nothing the page has read so far may stay. The first one replaces
 * nobody, but what X was asked for before may still be somebody else's.
 */
export function replaces(id: string): boolean {
  if (id === owner) return false;
  const other = owner !== "";
  owner = id;
  since = Date.now();
  return other;
}

/** X was asked for this before the page named this person, or does not say when, so the answer may belong to the last person. */
const outdated = (response: NetResponse) => since > 0 && (response.sentAt === undefined || response.sentAt <= since);

/** An answer was asked for or came before the page had named its person. Nobody can say whose it is, so it is gone and has to be read again. */
let missed = false;
let tell = () => {};
export const missing = () => missed;
/** Runs [run] once, when the first answer is thrown away. */
export const onMissing = (run: () => void) => { tell = run; };
function miss() {
  if (missed) return;
  missed = true;
  tell();
}

/** Hands an answer to [use] only while the page itself names the person it is read for. The applet asks again for the rest. */
export function bind(response: NetResponse, use: () => void) {
  const current = viewer(document);
  if (current && current.id === owner) {
    release();
    if (outdated(response)) miss(); else use();
    return;
  }
  const asker = owner || (current ? current.id : "");
  if (!asker) miss();
  else if (held.length < HELD) held.push({ asker, response, use });
}

/** The page was just read for its owner. What waited is theirs, unless it was asked for in somebody else's time. */
export function release() {
  const ready = held;
  held = [];
  for (const { asker, response, use } of ready) if (asker === owner) { if (outdated(response)) miss(); else use(); }
}
