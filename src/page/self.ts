import type { PageRuntime } from "@moksha/page";
import { asked, learn } from "./holders.ts";
import { viewer } from "./identity.ts";
import { within } from "./post.ts";

/** The signed-in person's own profile line and unread counts, for the drawer and the bars. */
// The page starts with the following count alone, and the reader's own profile has both. What X has not said yet is
// undefined, which is something else than an empty picture or a zero.
const profile: { name?: string; avatar?: string; following?: number; followers?: number } = {};
const badges: { notifications?: number; messages?: number } = {};
let page: PageRuntime | null = null;
let last = "";
/** The ID and handle that were noted last. */
let noted = "";
/** Who may read them, as the answer to the latest question said. Undefined when that answer left it out. */
let privacy: { owner: string; protectedPosts?: boolean; asked: number } | undefined;

export function forgetSelf() {
  Object.assign(profile, { name: undefined, avatar: undefined, following: undefined, followers: undefined });
  Object.assign(badges, { notifications: undefined, messages: undefined });
  last = "";
  noted = "";
  privacy = undefined;
}

const count = (value: unknown, held?: number) => (typeof value === "number" && value >= 0 ? value : held);

export function publishSelf(runtime: PageRuntime | null = page) {
  page = runtime;
  if (!page) return;
  const current = viewer(page.document);
  if (!current) return;
  // The page says itself which handle is the reader's, and X may not say it again for their own lists.
  if (noted !== `${current.id} ${current.handle}`) {
    noted = `${current.id} ${current.handle}`;
    learn(current.id, current.handle, Date.now());
  }
  const image = page.document.querySelector<HTMLImageElement>('[aria-label="Account menu"] img[alt^="@"]')?.getAttribute("src") ?? "";
  // A post's page has no account menu, so the picture seen last stays.
  if (profile.avatar === undefined && image.startsWith("https://pbs.twimg.com/")) profile.avatar = image;
  const boot = page.document.defaultView as (Window & { __INITIAL_DATA__?: { viewerFollowingCount?: unknown } }) | null;
  const following = boot?.__INITIAL_DATA__?.viewerFollowingCount;
  if (profile.following === undefined) profile.following = count(following);
  if (privacy?.owner !== current.id) privacy = undefined;
  const value = { ...current, ...profile, ...badges, protectedPosts: privacy?.protectedPosts, asked: privacy?.asked };
  const encoded = JSON.stringify(value);
  if (encoded === last) return;
  last = encoded;
  page.feed("self").set(value);
}

/** [result] is a person as X describes one. Anyone but the reader is passed over. */
export function setSelf(result: any) {
  if (!result || !page) return;
  const current = viewer(page.document);
  if (!current || result.rest_id !== current.id) return;
  const shut = result.privacy?.protected;
  const now = asked() || Date.now();
  if (privacy?.owner !== current.id || now >= privacy.asked) privacy = { owner: current.id, protectedPosts: typeof shut === "boolean" ? shut : undefined, asked: now };
  // An answer can leave the name or the picture out, which takes neither of them away.
  const name = result.core?.name;
  const avatar = within(result, "avatar", "image_url");
  if (name !== undefined) profile.name = String(name ?? "").slice(0, 80);
  if (avatar !== undefined) profile.avatar = String(avatar ?? "");
  profile.following = count(result.relationship_counts?.following, profile.following);
  profile.followers = count(result.relationship_counts?.followers, profile.followers);
  publishSelf();
}

export function setBadges(data: any) {
  const counts = data.viewer_v2?.user_results?.result?.badge_counts;
  if (!counts) return;
  badges.notifications = count(counts.ntab_unread_count, badges.notifications);
  badges.messages = count(counts.xchat_unread_count, badges.messages);
  publishSelf();
}

/** The inbox itself knows this sooner than X counts it again. */
export function setMessages(unread: number) {
  badges.messages = unread;
  publishSelf();
}

/** X took note that the reader looked at the notifications. It counts them again only much later. */
export function clearNotifications(data: any) {
  if (!data.user_set_notification_last_seen_cursor) return;
  badges.notifications = 0;
  publishSelf();
}
