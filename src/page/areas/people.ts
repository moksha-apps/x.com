import type { Command, NetResponse, PageRuntime, Step } from "@moksha/page";
import { pick, variable, type Area, type Call, type Json } from "../area.ts";
import { approach } from "../dom.ts";
import { begin, settled } from "../evidence.ts";
import { images } from "../network.ts";
import { author, bio, flag, https, number, string } from "../post.ts";
import { setSelf } from "../self.ts";
import { source } from "../source.ts";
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
  setSelf(result);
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
    since: number(label.reason?.verified_since_msec),
  });
}

const EDIT = "/settings/profile";
let editing = false;
let told = false;

/** One of the words in X's own form for editing a profile. */
const blank = (doc: Document, name: string) => doc.querySelector<HTMLInputElement | HTMLTextAreaElement>(`[role="dialog"] [name="${name}"]`);

const photoInput = (kind: string) => `[role="dialog"] input[type="file"][aria-label="Add ${kind} photo"]`;

/** The picture the form draws for "avatar" or "banner", or null when it has none. */
function drawn(doc: Document, kind: string): HTMLImageElement | null {
  const input = doc.querySelector(photoInput(kind));
  let block = input?.parentElement ?? null;
  for (let up = 0; up < 3 && block && block.querySelectorAll('input[type="file"]').length === 1; up++, block = block.parentElement) {
    const picture = block.querySelector("img");
    if (picture) return picture;
  }
  return null;
}

/** The photos chosen since the form opened. One lives only in this page until it is saved. */
let photos: string[] = [];

/** Which of the chosen photos the form holds for "avatar" or "banner", counted from 1. 0 is none. */
function chosen(doc: Document, kind: string): number {
  const address = drawn(doc, kind)?.src ?? "";
  if (!address.startsWith("blob:")) return 0;
  if (!photos.includes(address)) photos.push(address);
  return photos.indexOf(address) + 1;
}

/** The pictures X had when the form opened. */
let saved = { avatar: "", banner: "" };

/** What X's form says when it opens, once. */
function form(doc: Document) {
  const [name, about, place, site] = ["name", "description", "location", "url"].map(field => blank(doc, field));
  if (!name || !about || !place || !site) return;
  told = true;
  photos = [];
  saved = { avatar: drawn(doc, "avatar")?.src ?? "", banner: drawn(doc, "banner")?.src ?? "" };
  info("edit", { open: true, since: Date.now(), banner: saved.banner, name: name.value, bio: about.value, place: place.value, site: site.value });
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
function look(page: PageRuntime) {
  const doc = page.document;
  info("profileHighlights", { handle: highlights(doc) });
  // X crops a chosen photo from the picture it draws, so pictures must load while its form is open.
  if (editing !== (doc.location.pathname === EDIT)) {
    images(page, "profile", editing = !editing);
    told = false;
    if (!editing) info("edit", { open: false });
  }
  if (editing && !told) form(doc);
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

/** The person X drew a button for, by number. A handle can pass from one person to another. */
const drawnFor = (button: Element) => source(button, props => props.user?.rest_id);

/** The button that says how the reader stands to one person. X draws the same one on a profile, in lists and beside a post. */
function followButton(doc: Document, { id, handle }: Pick<Person, "id" | "handle">): HTMLButtonElement | null {
  const names = new Set(FOLLOW.map(word => `${word} @${handle}`.toLowerCase()));
  return [...doc.querySelectorAll<HTMLButtonElement>("button[aria-label]")]
    .find(button => names.has(button.getAttribute("aria-label")!.toLowerCase()) && drawnFor(button) === id) ?? null;
}

type Standing = "off" | "on" | "asked" | "blocked";

function standing(button: Element): Standing {
  const label = button.getAttribute("aria-label")!.toLowerCase();
  return label.startsWith("unfollow") ? "on" : label.startsWith("cancel") ? "asked" : label.startsWith("unblock") ? "blocked" : "off";
}

const MORE = 'button[aria-haspopup="menu"][aria-label="More"]';

/** The menu in the header of one person's profile, never one of a post below it. */
const menuButton = (doc: Document, { id, handle }: Pick<Person, "id" | "handle">) =>
  (doc.location.pathname.split("/")[1]?.toLowerCase() === handle.toLowerCase()
    ? [...doc.querySelectorAll(MORE)].find(button => !button.closest('article, [role="article"]') && drawnFor(button) === id) : null) ?? null;

/** Views name a person as `<id>/<handle>`. */
const named = (name: string) => { const [id = "", handle = ""] = name.split("/"); return { id, handle }; };

interface Person extends Call {
  id: string;
  handle: string;
  on: boolean;
}

/** Every one of these writes names the person by number and answers with that person. */
const record = (args: Person, by: string) => begin({
  ...pick(args), by, names: sent => sent.user_id === args.id, proof: (_, __, reply) => reply?.id_str === args.id,
});

const checked = ({ id, handle }: Person) => {
  if (!/^\d{1,20}$/.test(id) || !/^\w{1,15}$/.test(handle)) throw new Error("No such person");
};

/** X fetches its menus and dialogs the first time they open. */
export const SLOW = 8_000;
export const answerButton = (text: string) => ({ css: '[role="dialog"] button, [role="alertdialog"] button', text, exact: true });

const setFollowing: Command<Person> = ({ document }, args) => {
  checked(args);
  const button = followButton(document, args);
  if (!button) throw new Error("The person is not on the page");
  const now = standing(button);
  if (now === "blocked") throw new Error("The person is blocked");
  if ((now !== "off") === args.on) return { satisfied: true };
  const css = `button[aria-label="${CSS.escape(button.getAttribute("aria-label")!)}"]`;
  const nth = [...document.querySelectorAll(css)].indexOf(button);
  const first = approach(button);
  return {
    steps: [...first, { op: "click", target: { css, nth } },
      ...(args.on ? [] : [{ op: "click" as const, target: answerButton(now === "asked" ? "Discard" : "Unfollow"), timeoutMs: SLOW }])],
    guard: (element: Element | null, done: number) => {
      const completed = done - first.length;
      if (completed < 0) return true;
      if (!element) return false;
      if (completed === 0 && (element !== followButton(document, args) || standing(element) !== now)) return false;
      // X asks only about the person whose button was pressed, and takes the question away with that button.
      if (completed === 1 && !followButton(document, args)) return false;
      if (completed === (args.on ? 0 : 1)) record(args, `/1.1/friendships/${args.on ? "create" : now === "asked" ? "cancel" : "destroy"}.json`);
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
  };
};

/** The two presses that choose [name] in the profile's menu, how many steps come [before] them, and whether an element is the one to press. */
function menuChoice(document: Document, args: Person, name: string) {
  checked(args);
  const trigger = menuButton(document, args);
  if (!trigger) throw new Error("The profile is not open");
  const first = approach(trigger);
  return {
    before: first.length,
    steps: [
      ...first,
      { op: "click" as const, target: { css: MORE, nth: [...document.querySelectorAll(MORE)].indexOf(trigger) } },
      { op: "click" as const, target: { css: '[role="menu"] [role="menuitem"]', text: `${name} @${args.handle}`, exact: true }, timeoutMs: SLOW },
    ],
    fits: (element: Element, completed: number) => {
      // X may draw the button anew while it loads the menu, so the menu is held against the button of now.
      const now = menuButton(document, args);
      if (!now) return false;
      if (completed === 0) return element === now;
      return completed !== 1 || element.closest('[role="menu"]')?.getAttribute("aria-labelledby") === now.id;
    },
  };
}

/** Only opens X's form. The reader fills it in and sends it on X. */
const openReport: Command<Person> = ({ document }, args) => {
  const { steps, fits, before } = menuChoice(document, args, "Report");
  return {
    steps,
    guard: (element: Element | null, done: number) => done < before || !!element && fits(element, done - before),
    until: () => reporting(document),
    deadlineMs: 10_000,
  };
};

/** X's form is open. It moves on to an address of its own once it has loaded. */
const reporting = (doc: Document) => /^\/i\/(report|safety)\//.test(doc.location.pathname) && !!doc.querySelector('[role="dialog"]');

/** Mute and Block sit in the profile's menu. Blocking and undoing it are asked about once more. */
const fromMenu = (word: { on: string; off: string }, asks: boolean, by: string): Command<Person> => ({ document }, args) => {
  const name = args.on ? word.on : word.off;
  const { steps, fits, before } = menuChoice(document, args, name);
  const last = asks ? 2 : 1;
  return {
    steps: [...steps, ...(asks ? [{ op: "click" as const, target: answerButton(name), timeoutMs: SLOW }] : [])],
    guard: (element: Element | null, done: number) => {
      const completed = done - before;
      if (completed < 0) return true;
      if (!element || !fits(element, completed)) return false;
      if (completed === last) record(args, `${by}/${args.on ? "create" : "destroy"}.json`);
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
  };
};

interface Photo extends Call {
  kind: string;
  file: string;
}

/** Puts a chosen photo into X's form, cropped around its middle as X proposes. Nothing is saved yet. */
const placePhoto: Command<Photo> = ({ document }, { kind, file }) => {
  if (!/^(avatar|banner)$/.test(kind) || !document.querySelector(photoInput(kind))) throw new Error("The form is not open");
  const before = chosen(document, kind);
  return {
    steps: [
      { op: "attachFiles", target: { css: photoInput(kind) }, files: [file] },
      { op: "click", target: answerButton("Apply"), timeoutMs: SLOW },
    ],
    until: () => chosen(document, kind) > before,
    deadlineMs: 14_000,
  };
};

interface Edit extends Call {
  id: string;
  name: string;
  bio: string;
  place: string;
  site: string;
  /** A photo placed before is saved with the words. */
  avatar: boolean;
  banner: "keep" | "new" | "none";
}

/** The part of a picture's address that is different for every picture. */
const picture = (address: unknown) => /\/(?:profile_images|profile_banners\/\d+)\/(\d+)/.exec(String(address ?? ""))?.[1] ?? "";

/** The picture X's form would leave in place for "avatar" or "banner" is still the one it opened with, or none for [gone]. */
const keeps = (doc: Document, kind: "avatar" | "banner", gone = false) => (drawn(doc, kind)?.src ?? "") === (gone ? "" : saved[kind]);

/** How often X's own answer showed the profile as wanted. X leaves the form with that answer, too soon for the host to read it as proof. */
let saves = 0;

const saveProfile: Command<Edit> = ({ document }, args) => {
  const words: Record<string, string> = { name: args.name, description: args.bio, location: args.place, url: args.site };
  // After a refusal X's form still holds the words, so then only Save is left to press.
  const changed = Object.entries(words).filter(([name, value]) => {
    const now = blank(document, name);
    if (!now) throw new Error("The form is not open");
    return now.value !== value;
  });
  /** The form holds the photos the reader wants and no other. One that was chosen and taken back can still be in it. */
  const photosFit = () => (args.avatar ? !!chosen(document, "avatar") : keeps(document, "avatar"))
    && (args.banner === "new" ? !!chosen(document, "banner") : keeps(document, "banner", args.banner === "none"));
  const remove = '[role="dialog"] button[aria-label="Remove photo"]';
  const gone = args.banner === "none" ? drawn(document, "banner") : null;
  if (!gone && !photosFit()) throw new Error("The form holds another photo");
  // X draws the picture for a moment after it was taken away.
  const removal: Step[] = gone ? [
    { op: "click", target: { css: remove } },
    { op: "wait", for: { target: { css: `[role="dialog"] img[src="${CSS.escape(gone.src)}"]` }, state: "detached" }, timeoutMs: 3_000 },
  ] : [];
  const last = removal.length + changed.length;
  const old = { avatar: picture(saved.avatar), banner: picture(saved.banner) };
  return {
    steps: [
      ...removal,
      ...changed.map(([name, value]) => ({ op: "fill" as const, target: { css: `[role="dialog"] [name="${name}"]` }, value })),
      { op: "click", target: answerButton("Save"), timeoutMs: 2_000 },
    ],
    guard: (element: Element | null, completed: number) => {
      if (!element) return false;
      if (completed < last) return true;
      if (!photosFit() || Object.entries(words).some(([name, value]) => blank(document, name)?.value !== value)) return false;
      begin({
        ...pick(args), by: "/1.1/account/update_profile.json",
        // Moksha hides what is sent to account addresses, so the answer alone has to prove it.
        names: () => true,
        // X sends the photos first and answers this last request with the whole profile, so a photo it did not take shows here.
        proof: (_, __, reply) => {
          const [avatar, banner] = [picture(reply?.profile_image_url_https), picture(reply?.profile_banner_url)];
          const taken = reply?.id_str === args.id && args.avatar === (avatar !== old.avatar)
            && (args.banner === "new" ? !!banner && banner !== old.banner : banner === (args.banner === "none" ? "" : old.banner));
          if (taken) saves++;
          return taken;
        },
      });
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 15_000,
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
    highlights: (doc, handle) => Number(!!handle && highlights(doc) === handle),
    /** 1 when a button for this person is on the page and following is off, 2 when it is on or asked for. */
    follow: (doc, name) => {
      const button = followButton(doc, named(name));
      return button ? (/^(on|asked)$/.test(standing(button)) ? 2 : 1) : 0;
    },
    /** 2 when X's button offers to unblock this person, 1 when it says anything else. */
    block: (doc, name) => {
      const button = followButton(doc, named(name));
      return button ? (standing(button) === "blocked" ? 2 : 1) : 0;
    },
    /** The profile's menu is there to be opened. */
    menu: (doc, name) => Number(!!menuButton(doc, named(name))),
    report: doc => Number(reporting(doc)),
    photo: chosen,
    saves: () => saves,
    /** What X's server wrote still covers the page, because X was moved on before it had taken that over. */
    shell: doc => Number(doc.querySelectorAll("main").length > 1),
  },
  writes: ["/1.1/friendships/create.json", "/1.1/friendships/destroy.json", "/1.1/friendships/cancel.json",
    "/1.1/mutes/users/create.json", "/1.1/mutes/users/destroy.json", "/1.1/blocks/create.json", "/1.1/blocks/destroy.json",
    "/1.1/account/update_profile.json"],
  commands: {
    setFollowing,
    setMuted: fromMenu({ on: "Mute", off: "Unmute" }, false, "/1.1/mutes/users"),
    setBlocked: fromMenu({ on: "Block", off: "Unblock" }, true, "/1.1/blocks"),
    openReport,
    placePhoto,
    saveProfile,
  },
  look,
};
