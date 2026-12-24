import type { Command, NetResponse, PageRuntime } from "@moksha/page";
import { pick, variable, type Area, type Call, type Json } from "../area.ts";
import { begin, settled } from "../evidence.ts";
import { author, bio, flag, https, number, string } from "../post.ts";
import { info } from "../store.ts";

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
  return handle ? { key: `${part}:${handle}` } : null;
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
    at: Date.now(), follows: flag(now.following), requested: flag(result.follow_request_sent), back: flag(now.followed_by),
    muting: flag(now.muting), blocking: flag(now.blocking), blocked: flag(now.blocked_by),
  };
}

function profile(data: Json, response: NetResponse) {
  const result = data.user_result_by_screen_name?.result;
  const asked = (variable(response, "screenName") || /^\/(\w{1,15})(?:\/|$)/.exec(location.pathname)?.[1] || "").toLowerCase();
  if (result?.__typename === "UserUnavailable" || !result) {
    if (asked) info(`profile:${asked}`, { state: result?.unavailable_reason === "Suspended" ? "suspended" : "missing" });
    return;
  }
  const by = author(result);
  if (!by) return;
  const site = result.profile_bio?.entities?.url?.urls?.[0];
  const born = result.legacy_extended_profile?.birthdate;
  info(`profile:${by.handle.toLowerCase()}`, {
    state: "ok", author: by, bio: bio(result), ...relation(result),
    banner: https(result.banner?.image_url),
    site: site ? { text: string(site.display_url, 80), to: string(site.expanded_url, 600) } : null,
    place: string(result.location?.location, 80),
    work: string(result.professional?.category?.[0]?.name, 60),
    born: born ? { day: number(born.day), month: number(born.month), year: number(born.year) } : null,
    joined: number(result.core?.created_at_ms),
    followers: number(result.relationship_counts?.followers), following: number(result.relationship_counts?.following),
    posts: number(result.tweet_counts?.tweets), media: number(result.tweet_counts?.media_tweets),
  });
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
    since: number(label.reason?.verified_since_msec), identity: label.is_identity_verified === true,
  });
}

/** The tabs X offers for this person, and whom the reader knows among their followers. Only the page itself says both. */
function look(page: PageRuntime) {
  const doc = page.document;
  const [, handle = "", part = ""] = /^\/(\w{1,15})(?:\/(\w+))?$/.exec(doc.location.pathname) ?? [];
  if (!handle || PAGES.test(handle)) return;
  const own = `a[href^="/${CSS.escape(handle)}/" i]`;
  if (/^(verified|known|followers|following|affiliates)$/.test(PARTS[part] ?? "")) {
    const tabs = [...doc.querySelectorAll<HTMLAnchorElement>(`${own}[role="tab"]`)]
      .map(tab => PARTS[tab.pathname.split("/")[2] ?? ""]).filter(Boolean);
    if (tabs.length) info(`tabs:${handle.toLowerCase()}`, { tabs });
    return;
  }
  const links = [...doc.querySelectorAll(own)].filter(link => link.getAttribute("href")?.endsWith("/followers_you_follow"));
  const text = links.map(link => link.textContent?.trim() ?? "").find(words => words.startsWith("Followed by")) ?? "";
  const faces = links.flatMap(link => [...link.querySelectorAll("img")]).map(face => https(face.getAttribute("src"))).filter(Boolean).slice(0, 3);
  if (text) info(`known:${handle.toLowerCase()}`, { text: text.slice(0, 200), faces });
}

const FOLLOW = ["Follow", "Follow back", "Unfollow", "Cancel follow request for", "Unblock"];

/** The button that says how the reader stands to `handle`. X draws the same one on a profile, in lists and beside a post. */
function followButton(doc: Document, handle: string): HTMLButtonElement | null {
  const names = new Set(FOLLOW.map(word => `${word} @${handle}`.toLowerCase()));
  for (const button of doc.querySelectorAll<HTMLButtonElement>("button[aria-label]")) {
    if (names.has(button.getAttribute("aria-label")!.toLowerCase())) return button;
  }
  return null;
}

type Standing = "off" | "on" | "asked" | "blocked";

function standing(button: Element): Standing {
  const label = button.getAttribute("aria-label")!.toLowerCase();
  return label.startsWith("unfollow") ? "on" : label.startsWith("cancel") ? "asked" : label.startsWith("unblock") ? "blocked" : "off";
}

/** The menu a profile's header holds, never one of a post below it. */
const menuButton = (doc: Document) => [...doc.querySelectorAll('button[aria-haspopup="menu"][aria-label="More"]')]
  .find(button => !button.closest('article, [role="article"]')) ?? null;

interface Person extends Call {
  id: string;
  handle: string;
  on: boolean;
}

/** Every one of these writes names the person by number and answers with that person. */
const record = (args: Person) => begin({
  ...pick(args), names: sent => sent.user_id === args.id, proof: (_, __, reply) => reply?.id_str === args.id,
});

const checked = ({ id, handle }: Person) => {
  if (!/^\d{1,20}$/.test(id) || !/^\w{1,15}$/.test(handle)) throw new Error("No such person");
};

/** X fetches its menus and dialogs the first time they open. */
const SLOW = 8_000;
const answerButton = (text: string) => ({ css: '[role="dialog"] button, [role="alertdialog"] button', text, exact: true });

const setFollowing: Command<Person> = ({ document }, args) => {
  checked(args);
  const button = followButton(document, args.handle);
  if (!button) throw new Error("The person is not on the page");
  const now = standing(button);
  if (now === "blocked") throw new Error("The person is blocked");
  if ((now !== "off") === args.on) return { satisfied: true };
  const css = `button[aria-label="${CSS.escape(button.getAttribute("aria-label")!)}"]`;
  return {
    steps: [{ op: "click", target: { css, nth: 0 } },
      ...(args.on ? [] : [{ op: "click" as const, target: answerButton(now === "asked" ? "Discard" : "Unfollow"), timeoutMs: SLOW }])],
    guard: (element, completed) => {
      if (!element) return false;
      if (completed === 0 && (element !== followButton(document, args.handle) || standing(element) !== now)) return false;
      if (completed === (args.on ? 0 : 1)) record(args);
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
  };
};

/** Mute and Block sit in the profile's menu. Blocking and undoing it are asked about once more. */
const fromMenu = (word: { on: string; off: string }, asks: boolean): Command<Person> => ({ document }, args) => {
  checked(args);
  const trigger = menuButton(document);
  if (!trigger || document.location.pathname.split("/")[1]?.toLowerCase() !== args.handle.toLowerCase()) throw new Error("The profile is not open");
  const name = args.on ? word.on : word.off;
  const last = asks ? 2 : 1;
  return {
    steps: [
      { op: "click", target: { css: 'button[aria-haspopup="menu"][aria-label="More"]', nth: [...document.querySelectorAll('button[aria-haspopup="menu"][aria-label="More"]')].indexOf(trigger) } },
      { op: "click", target: { css: '[role="menu"] [role="menuitem"]', text: `${name} @${args.handle}`, exact: true }, timeoutMs: SLOW },
      ...(asks ? [{ op: "click" as const, target: answerButton(name), timeoutMs: SLOW }] : []),
    ],
    guard: (element, completed) => {
      if (!element) return false;
      if (completed === 0 && element !== menuButton(document)) return false;
      // X may draw the button anew while it loads the menu, so the menu is held against the button of now.
      if (completed === 1 && element.closest('[role="menu"]')?.getAttribute("aria-labelledby") !== menuButton(document)?.id) return false;
      if (completed === last) record(args);
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
  };
};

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
    /** 1 when a button for this person is on the page and following is off, 2 when it is on or asked for. */
    follow: (doc, handle) => {
      const button = followButton(doc, handle);
      return button ? (/^(on|asked)$/.test(standing(button)) ? 2 : 1) : 0;
    },
    /** 2 when X's button offers to unblock this person, 1 when it says anything else. */
    block: (doc, handle) => {
      const button = followButton(doc, handle);
      return button ? (standing(button) === "blocked" ? 2 : 1) : 0;
    },
    /** The profile's menu is there to be opened. */
    menu: (doc, handle) => Number(doc.location.pathname.split("/")[1]?.toLowerCase() === handle.toLowerCase() && !!menuButton(doc)),
  },
  writes: ["/1.1/friendships/create.json", "/1.1/friendships/destroy.json", "/1.1/friendships/cancel.json",
    "/1.1/mutes/users/create.json", "/1.1/mutes/users/destroy.json", "/1.1/blocks/create.json", "/1.1/blocks/destroy.json"],
  commands: {
    setFollowing,
    setMuted: fromMenu({ on: "Mute", off: "Unmute" }, false),
    setBlocked: fromMenu({ on: "Block", off: "Unblock" }, true),
  },
  look,
};
