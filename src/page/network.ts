import type { NetResponse, PageRuntime } from "@moksha/page";
import { first, variable, type Area } from "./area.ts";
import { sorted } from "./dom.ts";
import { all, areas } from "./areas/index.ts";
import { accept, reject } from "./store.ts";
import { timeline } from "./timeline.ts";
import { clearNotifications, setBadges, setSelf } from "./self.ts";
import { settle } from "./evidence.ts";
import { bind } from "./owner.ts";
import { during } from "./holders.ts";

const shown = () => /\/status\/(\d{1,20})/.exec(location.pathname)?.[1] ?? "";

/** The lists every part shares. The other parts name theirs in `areas`. */
const lists: NonNullable<Area["lists"]> = {
  HomeLatestTimelineQuery: () => ({ key: "home:following" }),
  HomeLatestTimeline: () => ({ key: "home:following" }),
  BookmarkTimeline: () => ({ key: "bookmarks" }),
  likesQuery: () => ({ key: "likes" }),
  TweetDetail: response => {
    const id = variable(response, "focalTweetId") || shown();
    return id ? { key: `post:${id}${sorted(variable(response, "rankingMode"))}`, focus: id, next: !first(response) } : null;
  },
};

/** Replies that are not lists. */
const values: NonNullable<Area["values"]> = {
  viewerQuery: data => setSelf(data.viewer?.user_results?.result),
  fetchNotificationBadgeCountsQuery: data => setBadges(data),
  useReportNotificationsSeenMutation: data => clearNotifications(data),
};

/** This request says only in its body which of Home's lists it is for. */
const POSTED = "/HomeTimeline";

function apiPath(address: string): string {
  const { origin, pathname } = new URL(address, location.origin);
  return origin === "https://x.com" || origin === "https://api.x.com" ? pathname : "";
}

const read = (response: NetResponse, name: string) => during(response.sentAt ?? Date.now(), () => sort(response, name));

function sort(response: NetResponse, name: string) {
  const found = (lists[name] ?? all("lists")[name])?.(response);
  const targets = Array.isArray(found) ? found : found ? [found] : [];
  const value = values[name] ?? all("values")[name];
  if (!targets.length && !value) return;
  let data: any = null;
  if (response.status === 200) {
    try { data = JSON.parse(response.body); } catch { /* An unreadable reply is a problem below. */ }
  }
  if (value && data?.data) value(data.data, response);
  for (const { key, focus, part, fresh, next, whole, person } of targets) {
    const batch = data?.data ? timeline(part ? part(data.data) : data.data, focus) : null;
    if (batch && next) batch.append = true;
    for (const { post } of batch?.rows ?? []) for (const each of [post, post?.quote]) if (each && "id" in each) each.asked = response.sentAt ?? Date.now();
    if (batch) accept(key, whole ? { ...batch, more: false } : batch, fresh, person);
    else reject(key, response.status === 429 ? "limit" : response.status === 200 && !data?.errors ? "changed" : "failed", person);
  }
}

/** Reads an answer once more, now that it is known where it belongs. */
export const replay = (response: NetResponse, name: string) => bind(response, () => { try { read(response, name); } catch { unread(name); } });

/** The error itself can quote what someone wrote, so only the name of the reply is told. */
const unread = (name: string) => console.warn(`X: the reply to ${name} did not read`);

export function startNetwork(page: PageRuntime) {
  if (!page.net.supported) return;
  const take = (response: NetResponse) => {
    const name = /^(?:\/i\/api)?\/graphql\/[\w-]+\/(\w+)\/?$/.exec(apiPath(response.url))?.[1];
    if (name) bind(response, () => { try { read(response, name); } catch { unread(name); } });
  };
  page.net.tap(["/graphql/"], response => { if (!response.url.includes(POSTED)) take(response); });
  page.net.tap([POSTED], take, { requestBody: true });
  for (const [part, use] of Object.entries(all("replies"))) page.net.tap([part], response => {
    if (response.status !== 200 || !apiPath(response.url).endsWith(part)) return;
    bind(response, () => { try { during(response.sentAt ?? Date.now(), () => use(JSON.parse(response.body))); } catch { unread(part); } });
  });
  // Only these operations carry their request here, to tell what they changed.
  page.net.tap(["/FavoriteTweet", "/likeButtonControlUnfavoriteMutation", "/UnfavoriteTweet",
    "/CreateRetweet", "/retweetButtonUnretweetMutation", "/DeleteRetweet",
    ...areas.flatMap(area => area.writes ?? [])], response => during(response.sentAt ?? Date.now(), () => settle(response)), { requestBody: true });
}

const needing = new Set<string>();

/** Pictures are held back while the website is hidden. A form that takes a chosen photo needs them, since that is one too. */
export function images(page: PageRuntime, form: string, open: boolean) {
  if (open) needing.add(form); else needing.delete(form);
  page.net.block({ types: needing.size ? ["font"] : ["image", "font"] });
}

/** X runs a shimmer over every picture it waits for. Held back they never come, and it would redraw the hidden page forever. */
export function still(doc: Document) {
  const sheet = new CSSStyleSheet();
  sheet.replaceSync('[class*="skeleton-shimmer"]::after, [class*="image-shimmer"]::after { animation: none !important; }');
  doc.adoptedStyleSheets = [...doc.adoptedStyleSheets, sheet];
}

/** The smallest picture there is, carried in its own address, so nothing has to be fetched. */
const EMPTY = "data:image/gif;base64,R0lGODlhAQABAAAAACH5BAEKAAEALAAAAAABAAEAAAICTAEAOw==";

/**
 * A picture held back stays waiting, and the browser keeps whatever waits, with the whole post around it, after X has
 * taken it off the page. Only a load that finishes ends the wait, so everything that left is given an empty picture. A
 * video waits for its cover in the same way, and for its own file.
 */
export function release(doc: Document) {
  new MutationObserver(records => {
    for (const { removedNodes } of records) for (const node of removedNodes) {
      if (node instanceof Element && !node.isConnected) for (const each of [node, ...node.querySelectorAll("img, video")]) finish(each);
    }
  }).observe(doc, { childList: true, subtree: true });
}

function finish(element: Element) {
  if (element instanceof HTMLImageElement && !element.complete) {
    // A picture meant to load late would wait until it is near the screen, where it never comes again.
    element.loading = "eager";
    element.removeAttribute("srcset");
    element.src = EMPTY;
  }
  if (element instanceof HTMLVideoElement) {
    element.poster = EMPTY;
    element.removeAttribute("src");
    element.load();
  }
}
