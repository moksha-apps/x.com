import type { NetResponse, PageRuntime } from "@moksha/page";
import { variable, type Area, type Json } from "../area.ts";
import { focal } from "../dom.ts";
import { author, bio, flag, https, missed, number, string, within } from "../post.ts";
import { missing } from "../owner.ts";
import { setSelf } from "../self.ts";
import { asked, holder, learn } from "../holders.ts";
import { info } from "../store.ts";
import { composing } from "./writing.ts";

// Handles are written in any case, so lists and records are named by their lower case.

/** The part of a profile's address → the name of the list it shows. */
const PARTS: Record<string, string> = {
  "": "posts", with_replies: "replies", reposts: "reposts", media: "media",
  verified_followers: "verified", followers_you_follow: "known", followers: "followers", following: "following", affiliates: "affiliates",
};

/** First words of an address that are pages of X itself. */
const PAGES = /^(home|explore|notifications|messages|settings|search|compose|i|jobs|login|logout|account|tos|privacy)$/i;

const listOf = (part: string) => (response: NetResponse) => {
  const handle = variable(response, "screenName").toLowerCase();
  return handle ? { key: `${part}:${handle}`, person: handle } : null;
};

const connect = (search: string) => (/is_creator_only=true/.test(search) ? "connect:creators" : "connect:people");

function person(content: Json) {
  const result = content.user_results?.result;
  const by = author(result);
  return by ? { kind: "person", data: { author: by, bio: bio(result), ...relation(result) } } : null;
}

/** How the reader and this person stand to each other, and when X said so. Null is what X did not say. */
function relation(result: Json) {
  const now = result.relationship_perspectives ?? {};
  return {
    at: asked() || Date.now(), follows: flag(now.following), requested: flag(result.follow_request_sent), back: flag(now.followed_by),
    muting: flag(now.muting), blocking: flag(now.blocking), blocked: flag(now.blocked_by),
  };
}


const HELD_MAX = 40;
/** The last record of each person by ID, for what X leaves out of its next answer about them. */
const held = new Map<string, Json>();

function hold<T>(map: Map<string, T>, key: string, value: T) {
  map.delete(key);
  map.set(key, value);
  if (map.size > HELD_MAX) map.delete(map.keys().next().value!);
}

/** Who X showed last on the page of each handle, and when it was asked. */
const shown = new Map<string, { id: string; at: number }>();
/** The handle whose pages X stands at, when it was last seen anywhere else, and when it was last looked at. */
let visit = { handle: "", since: 0, looked: 0 };

/** The first word of the address, if that is a handle. */
const handleAt = (path: string) => { const word = /^\/(\w{1,15})(?:\/|$)/.exec(path)?.[1] ?? ""; return PAGES.test(word) ? "" : word.toLowerCase(); };

function notice(path: string) {
  const handle = handleAt(path);
  visit = { handle, since: handle === visit.handle ? visit.since : visit.looked, looked: Date.now() };
}

/** X has answered who has [handle] since its page came to that profile. What was read before says nothing about this visit. */
function answered(handle: string, id: string): boolean {
  const last = shown.get(handle.toLowerCase());
  return last?.id === id && visit.handle === handle.toLowerCase() && last.at >= visit.since;
}

/**
 * Each of [parts] is what the latest question that brought a word of it got, also when that word was empty. `stated` keeps
 * when that was asked, and what X has never sent stays named in `gaps`.
 */
function fill(now: Json, at: number, parts: string[], before?: Json) {
  const left = new Set<string>(now.gaps ?? []);
  now.stated = {};
  for (const part of parts) {
    const mine = left.has(part) ? -1 : at;
    const old = before?.stated[part] ?? -1;
    if (old > mine) now[part] = before![part];
    if (Math.max(old, mine) >= 0) now.stated[part] = Math.max(old, mine);
  }
  now.gaps = parts.filter(part => !(part in now.stated));
}

/** What is kept of a person, and of their profile. */
const FACE = ["name", "avatar", "verified", "square", "badge"];
const FACTS = ["banner", "bio", "site", "place", "work", "born", "joined", "followers", "following", "posts", "media"];

function profile(data: Json, response: NetResponse) {
  const result = data.user_result_by_screen_name?.result;
  const sought = (variable(response, "screenName") || /^\/(\w{1,15})(?:\/|$)/.exec(location.pathname)?.[1] || "").toLowerCase();
  if (result?.__typename === "UserUnavailable" || !result) {
    if (!sought) return;
    learn("", sought);
    info(`profile:${sought}`, { state: result?.unavailable_reason === "Suspended" ? "suspended" : "missing", at: asked() });
    return;
  }
  const by = author(result);
  if (!by) return;
  setSelf(result);
  if (asked() >= (shown.get(by.handle.toLowerCase())?.at ?? 0)) hold(shown, by.handle.toLowerCase(), { id: by.id, at: asked() });
  const { relationship_counts: people, tweet_counts: posts } = result;
  // X can name somebody before it sends the rest. Even that says who may see them now, so no answer is passed over. A missing number is not zero.
  // Each detail is looked for where it is kept itself. That the part around it came says nothing about it.
  const sites = within(result, "profile_bio", "entities", "url", "urls");
  const site = sites?.[0];
  const born = within(result, "legacy_extended_profile", "birthdate");
  const jobs = within(result, "professional", "category");
  const counted = {
    followers: people?.followers ?? undefined, following: people?.following ?? undefined, posts: posts?.tweets ?? undefined, media: posts?.media_tweets ?? undefined,
  };
  const record = {
    state: "ok", author: by, bio: bio(result), ...relation(result),
    gaps: missed({
      banner: within(result, "banner", "image_url"), bio: within(result, "profile_bio", "description"), site: site ? site.expanded_url : sites,
      place: within(result, "location", "location"), work: jobs?.[0] ? jobs[0].name : jobs, born, joined: result.core?.created_at_ms, ...counted,
    }),
    banner: https(result.banner?.image_url),
    site: site ? { text: string(site.display_url, 80), to: string(site.expanded_url, 600) } : null,
    place: string(result.location?.location, 80),
    work: string(jobs?.[0]?.name, 60),
    born: born ? { day: number(born.day), month: number(born.month), year: number(born.year) } : null,
    joined: number(result.core?.created_at_ms),
    followers: people?.followers == null ? null : number(people.followers), following: people?.following == null ? null : number(people.following),
    posts: posts?.tweets == null ? null : number(posts.tweets), media: number(posts?.media_tweets),
  };
  const before = held.get(by.id);
  fill(by, record.at, FACE, before?.author);
  fill(record, record.at, FACTS, before);
  hold(held, by.id, record);
  info(`profile:${by.handle.toLowerCase()}`, record);
}

function about(data: Json, response: NetResponse) {
  const result = data.user_result_by_screen_name?.result;
  const by = author(result);
  if (!by) return;
  const facts = result.about_profile ?? {};
  const label = result.verification_info ?? {};
  info(`about:${by.handle.toLowerCase()}`, {
    author: by, joined: number(result.core?.created_at_ms),
    based: string(facts.account_based_in, 80), exact: flag(facts.location_accurate), source: string(facts.source, 80),
    affiliate: string(facts.affiliate_username, 20),
    changes: number(facts.username_changes?.count), changed: number(facts.username_changes?.last_changed_at_msec),
    since: number(label.reason?.verified_since_msec),
  });
}

/** Only a visible tab on this exact profile can offer its Highlights collection. */
function highlights(doc: Document): string {
  if (doc.location.origin !== "https://x.com") return "";
  const handle = /^\/(\w{1,15})(?:\/(?:with_replies|media|reposts))?\/?$/i.exec(doc.location.pathname)?.[1]?.toLowerCase();
  if (!handle || PAGES.test(handle)) return "";
  for (const tab of doc.querySelectorAll<HTMLAnchorElement>('a[role="tab"][href]')) {
    if (typeof tab.href !== "string" || tab.href.toLowerCase() !== `https://x.com/${handle}/highlights`) continue;
    if (tab.getClientRects().length && !tab.closest('[hidden], [aria-hidden="true"], [aria-disabled="true"]')) return handle;
  }
  return "";
}

/** The tabs X offers for this person, and whom the reader knows among their followers. Only the page itself says both. */
const NAMED = /\/(status|lists|communities|spaces|trending|muted_keywords|chat)\/(?=[\w:-]*\d)([\w:-]+)/;

/** An address without what X may change by itself: the case of its letters, a last slash, and the name before a post's number. */
const plainly = (path: string, kind?: string) => (kind ? path.slice(path.indexOf(`/${kind}/`)) : path).replace(/(.)\/+$/, "$1").toLowerCase();

/**
 * Whether X stands at what [address] names, once it has followed its own redirects: 0 for anything else, 2 for exactly
 * that, and 1 where it cannot be told: a post, composer or person that is not proven, or a page X swapped for one of its
 * own. A handle can pass to somebody else, so `person` names who has to be the one X shows there.
 */
function opened(doc: Document, address: string): number {
  const want = new URL(address, "https://x.com");
  const now = doc.location;
  const [, kind, id] = NAMED.exec(want.pathname) ?? [];
  if (kind && !`${now.pathname}/`.includes(`/${kind}/${id}/`)) return 0;
  const asked = new URLSearchParams(now.search);
  const writes = want.pathname === "/compose/post";
  if (writes && now.pathname !== want.pathname) return 0;
  for (const [key, value] of want.searchParams) if ((writes || key.endsWith("_id")) && asked.get(key) !== value) return 0;
  // An empty composer or one for another post stands at the same address.
  if (writes) return composing(want) ? 2 : 1;
  const [, handle = "", part = ""] = /^\/(\w{1,15})(?:\/(\w+))?$/.exec(want.pathname) ?? [];
  if (handle && !PAGES.test(handle) && part in PARTS && now.pathname.split("/")[1]?.toLowerCase() !== handle.toLowerCase()) return 0;
  notice(now.pathname);
  const person = want.searchParams.get("person");
  const shows = holder(handle)?.id;
  if (person && shows && shows !== person) return 0;
  // X can answer a settings page with another one, and what the reader is told to press is not there.
  if (plainly(now.pathname, kind) !== plainly(want.pathname, kind) || person && !(shows && answered(handle, person))) return 1;
  if (kind !== "status" || !want.pathname.endsWith(`/${id}`)) return 2;
  // Another post can link to this one or quote it, so only the page's own article for it counts.
  return focal(doc, id!) ? 2 : 1;
}

/** The page names somebody by their handle alone, so whoever has it goes with what is read there. */
const whose = (handle: string) => { const now = holder(handle); return { owner: now?.id ?? "", ownerAt: now?.from ?? 0 }; };

function look(page: PageRuntime) {
  const doc = page.document;
  notice(doc.location.pathname);
  info("profileHighlights", { handle: highlights(doc) });
  const [, handle = "", part = ""] = /^\/(\w{1,15})(?:\/(\w+))?$/.exec(doc.location.pathname) ?? [];
  if (!handle || PAGES.test(handle)) return;
  const own = `a[href^="/${CSS.escape(handle)}/" i]`;
  if (/^(verified|known|followers|following|affiliates)$/.test(PARTS[part] ?? "")) {
    const tabs = [...doc.querySelectorAll<HTMLAnchorElement>(`${own}[role="tab"]`)]
      .map(tab => PARTS[tab.pathname.split("/")[2] ?? ""]).filter(Boolean);
    if (tabs.length) info(`tabs:${handle.toLowerCase()}`, { ...whose(handle), tabs });
    return;
  }
  const links = [...doc.querySelectorAll(own)].filter(link => link.getAttribute("href")?.endsWith("/followers_you_follow"));
  const text = links.map(link => link.textContent?.trim() ?? "").find(words => words.startsWith("Followed by")) ?? "";
  const faces = links.flatMap(link => [...link.querySelectorAll("img")]).map(face => https(face.getAttribute("src"))).filter(Boolean).slice(0, 3);
  if (text) info(`known:${handle.toLowerCase()}`, { ...whose(handle), text: text.slice(0, 200), faces });
}

/** Profiles, relationships and suggestions. */
export const people: Area = {
  lists: {
    UserOriginalsTimeline: listOf("posts"),
    UserRepliesTimeline: listOf("replies"),
    UserRepostsTimeline: listOf("reposts"),
    UserPhotoTimeline: listOf("media"),
    verifiedFollowersQuery: listOf("verified"),
    followersYouFollowQuery: listOf("known"),
    followersQuery: listOf("followers"),
    followingQuery: listOf("following"),
    affiliatesQuery: listOf("affiliates"),
    connectQuery: () => ({ key: connect(location.search) }),
  },
  values: { UserByScreenName: profile, AboutAccountQuery: about },
  items: { TimelineUser: person },
  place: (path, doc) => {
    if (path === "/i/connect_people") return connect(doc.location.search);
    const [, handle = "", part = ""] = /^\/(\w{1,15})(?:\/(\w+))?$/.exec(path) ?? [];
    return handle && !PAGES.test(handle) && part in PARTS ? `${PARTS[part]}:${handle.toLowerCase()}` : "";
  },
  views: {
    highlights: (doc, handle) => Number(!!handle && highlights(doc) === handle),
    /** What X's server wrote still covers the page, because X was moved on before it had taken that over. */
    opened,
    missed: () => Number(missing()),
    shell: doc => Number(doc.querySelectorAll("main").length > 1),
  },
  look,
  forget: () => { held.clear(); shown.clear(); },
};
