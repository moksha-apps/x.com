import type { NetResponse, PageRuntime } from "@moksha/page";
import { accept, reject } from "./store.ts";
import { timeline } from "./timeline.ts";
import { setBadges, setSelf } from "./self.ts";
import { settle } from "./evidence.ts";

type Reader = (response: NetResponse, data: any) => void;

/** The website puts GET variables in the address. Only the value a list is named by is read. */
function variable(response: NetResponse, name: string): string {
  try {
    const value = JSON.parse(new URL(response.url, "https://x.com").searchParams.get("variables") ?? "{}")[name];
    return typeof value === "string" ? value : "";
  } catch { return ""; }
}

const shown = () => /\/status\/(\d{1,20})/.exec(location.pathname)?.[1] ?? "";

/** The list a reply belongs to, by operation name. A later screen adds its own line here. */
const LISTS: Record<string, (response: NetResponse) => { key: string; focus?: string } | null> = {
  HomeTimeline: () => ({ key: "home:for-you" }),
  HomeLatestTimelineQuery: () => ({ key: "home:following" }),
  HomeLatestTimeline: () => ({ key: "home:following" }),
  BookmarkTimeline: () => ({ key: "bookmarks" }),
  likesQuery: () => ({ key: "likes" }),
  TweetDetail: response => {
    const id = variable(response, "focalTweetId") || shown();
    return id ? { key: `post:${id}`, focus: id } : null;
  },
};

/** Replies that are not lists. */
const VALUES: Record<string, Reader> = {
  viewerQuery: (_, data) => setSelf(data),
  fetchNotificationBadgeCountsQuery: (_, data) => setBadges(data),
};

const operation = (url: string) => /\/graphql\/[^/]+\/(\w+)/.exec(url)?.[1] ?? "";

function read(response: NetResponse) {
  const name = operation(response.url);
  const target = LISTS[name]?.(response);
  const value = VALUES[name];
  if (!target && !value) return;
  let data: any = null;
  if (response.status === 200) {
    try { data = JSON.parse(response.body); } catch { /* An unreadable reply is a problem below. */ }
  }
  if (value) {
    if (data?.data) value(response, data.data);
    return;
  }
  if (!target) return;
  const batch = data?.data ? timeline(data.data, target.focus) : null;
  if (batch) accept(target.key, batch);
  else reject(target.key, response.status === 429 ? "limit" : response.status === 200 ? "changed" : "failed");
}

export function startNetwork(page: PageRuntime) {
  page.net.tap(["/graphql/"], response => {
    try { read(response); } catch (error) { console.warn("X: a reply did not read", operation(response.url), error); }
  });
  // Only these operations carry their request here, to tell which post they changed.
  page.net.tap(["/FavoriteTweet", "UnfavoriteMutation", "/UnfavoriteTweet", "/BookmarkAdd", "/CreateBookmark", "/BookmarkDelete",
    "/DeleteBookmark", "/CreateRetweet", "UnretweetMutation", "/DeleteRetweet"], settle, { requestBody: true });
}
