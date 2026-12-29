import type { NetResponse } from "@moksha/page";
import { viewer } from "./identity.ts";

/** Who the page was last read for, and since when. X can change the account without a new document. */
let owner = "";
let since = 0;

/** Answers that came while the page did not say whose they are. Each waits for the page to name somebody again. */
let held: { asker: string; response: NetResponse; use: () => void }[] = [];
const HELD = 60;

/** True when [id] takes the place of somebody else, so nothing the page has read so far may stay. */
export function replaces(id: string): boolean {
  if (id === owner) return false;
  const other = owner !== "";
  owner = id;
  if (other) since = Date.now();
  return other;
}

/** X was asked for this before the account changed, or does not say when, so the answer may belong to the last person. */
const outdated = (response: NetResponse) => since > 0 && (response.sentAt === undefined || response.sentAt <= since);

/** An answer came before the page had named anybody. Nobody can say whose it is, so it is gone and has to be read again. */
let missed = false;
export const missing = () => missed;

/** Hands an answer to [use] only while the page itself names the person it is read for. The applet asks again for the rest. */
export function bind(response: NetResponse, use: () => void) {
  const current = viewer(document);
  if (current && current.id === owner) {
    release();
    if (!outdated(response)) use();
    return;
  }
  const asker = owner || (current ? current.id : "");
  if (!asker) missed = true;
  else if (held.length < HELD) held.push({ asker, response, use });
}

/** The page was just read for its owner. What waited is theirs, unless it was asked for in somebody else's time. */
export function release() {
  const ready = held;
  held = [];
  for (const { asker, response, use } of ready) if (asker === owner && !outdated(response)) use();
}
