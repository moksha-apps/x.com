import type { PageRuntime } from "@moksha/page";
import { asked, learn } from "./holders.ts";
import { viewer } from "./identity.ts";
import { within } from "./post.ts";

/** The signed-in person's own profile line and unread counts, for the drawer and the bars. */
// The page starts with the following count alone, and the reader's own profile has both. What X has not said yet is
// undefined, which is something else than an empty picture or a zero.
const profile: { name?: string; avatar?: string; following?: number; followers?: number } = {};
const badges: { notifications?: number; messages?: number } = {};
/** When X was asked for the answer that last gave each of these, also one that gave it as empty or zero. */
const stated = new Map<string, number>();
let page: PageRuntime | null = null;
let last = "";
/** The ID and handle that were noted last. */
let noted = "";
/** Who may read them, as the answer to the latest question said. Undefined when that answer left it out. */
let privacy: { owner: string; protectedPosts?: boolean; asked: number } | undefined;

export function forgetSelf() {
  Object.assign(profile, { name: undefined, avatar: undefined, following: undefined, followers: undefined });
  Object.assign(badges, { notifications: undefined, messages: undefined });
  stated.clear();
  last = "";
  noted = "";
  privacy = undefined;
}

const count = (value: unknown) => (typeof value === "number" && value >= 0 ? value : undefined);

/** Takes each part of [said] that has a word, unless one that was asked for later has come before it. */
function keep<T extends object>(held: T, said: T) {
  const at = asked() || Date.now();
  for (const part of Object.keys(said) as (keyof T & string)[]) {
    if (said[part] === undefined || at < (stated.get(part) ?? 0)) continue;
    held[part] = said[part];
    stated.set(part, at);
  }
}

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
  keep(profile, {
    name: name === undefined ? undefined : String(name ?? "").slice(0, 80), avatar: avatar === undefined ? undefined : String(avatar ?? ""),
    following: count(result.relationship_counts?.following), followers: count(result.relationship_counts?.followers),
  });
  publishSelf();
}

export function setBadges(data: any) {
  const counts = data.viewer_v2?.user_results?.result?.badge_counts;
  if (!counts) return;
  keep(badges, { notifications: count(counts.ntab_unread_count), messages: count(counts.xchat_unread_count) });
  publishSelf();
}

/** The inbox itself knows this sooner than X counts it again. */
export function setMessages(unread: number) {
  keep(badges, { messages: unread });
  publishSelf();
}

/** X took note that the reader looked at the notifications. It counts them again only much later. */
export function clearNotifications(data: any) {
  if (!data.user_set_notification_last_seen_cursor) return;
  keep(badges, { notifications: 0 });
  publishSelf();
}
