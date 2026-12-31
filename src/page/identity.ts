/** What the document says about its own account, never about the author of a post it shows. */
export interface Viewer {
  id: string;
  handle: string;
}

const ORIGIN = "https://x.com";

interface Boot {
  __INITIAL_DATA__?: { viewerId?: unknown; viewerScreenName?: unknown };
}

function cookieOwner(doc: Document): string {
  const pair = doc.cookie.split("; ").find(part => part.startsWith("twid="));
  return pair ? (/^u=(\d{1,20})$/.exec(decodeURIComponent(pair.slice(5)))?.[1] ?? "") : "";
}

/** The site's own account button. It is absent on pushed pages, so only a mismatch counts. */
function menuHandle(doc: Document): string {
  const image = doc.querySelector('[aria-label="Account menu"] img[alt^="@"]');
  return image?.getAttribute("alt")?.slice(1).toLowerCase() ?? "";
}

/** X stops everything else until the person has confirmed something on this page. Nobody can be proven there. */
export const locked = (doc: Document) => doc.location?.pathname?.startsWith("/account/access") === true;

/**
 * The signed-in account, `false` while the site asks the person to sign in, and `null` when the
 * page says too little or contradicts itself.
 */
export function viewer(doc: Document): Viewer | false | null {
  if (doc.location?.origin !== ORIGIN || doc.readyState === "loading" || locked(doc)) return null;
  const boot = (doc.defaultView as (Window & Boot) | null)?.__INITIAL_DATA__;
  const id = typeof boot?.viewerId === "string" ? boot.viewerId : "";
  const handle = typeof boot?.viewerScreenName === "string" ? boot.viewerScreenName : "";
  const cookie = cookieOwner(doc);
  if (!id && !cookie) return boot ? false : null;
  if (!/^\d{1,20}$/.test(id) || id !== cookie || !/^\w{1,20}$/.test(handle)) return null;
  const shown = menuHandle(doc);
  if (shown && shown !== handle.toLowerCase()) return null;
  return { id, handle };
}

/** The value the host compares for account proof. */
export function account(doc: Document): string | false | null {
  const current = viewer(doc);
  return current ? current.id : current;
}
