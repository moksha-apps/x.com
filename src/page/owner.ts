import type { NetResponse } from "@moksha/page";

/** Who the page was last read for, and since when. X can change the account without a new document. */
let owner = "";
let since = 0;

/** True when [id] takes the place of somebody else, so nothing the page has read so far may stay. */
export function replaces(id: string): boolean {
  if (id === owner) return false;
  const other = owner !== "";
  owner = id;
  if (other) since = Date.now();
  return other;
}

/** X was asked for this before the account changed, so the answer belongs to the last person. */
export const outdated = (response: NetResponse) => since > 0 && response.sentAt !== undefined && response.sentAt <= since;
