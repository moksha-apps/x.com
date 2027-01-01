import type { Command, NetResponse } from "@moksha/page";
import { first, variable, type Area, type Call, type Json, type Target } from "../area.ts";
import { author, https, number, post, string } from "../post.ts";
import { info } from "../store.ts";

const PRODUCTS: Record<string, string> = { "": "top", live: "latest", user: "people", media: "media", list: "lists" };

/** The words of a search and the tab it is on, as in `search:latest:some words`. */
const search = (product: string, words: string) => `search:${product}:${words.trim()}`;

const searchList = (response: NetResponse): Target | null => {
  const [product, words] = [variable(response, "product").toLowerCase(), variable(response, "rawQuery")];
  // The quotes of a post are a search too, that X makes up itself.
  const quoted = /^quoted_tweet_id:(\d{1,20})\b/.exec(words)?.[1];
  if (quoted) return { key: `quotes:${product === "latest" && location.pathname === "/search" ? "latest:" : ""}${quoted}`, fresh: first(response) };
  return product && words ? { key: search(product, words), fresh: first(response) } : null;
};

/** X's search among the bookmarks. Its words are only in its own field. */
const savedList = (response: NetResponse): Target | null => {
  const words = variable(response, "rawQuery");
  return words ? { key: search("bookmarks", words), fresh: first(response) } : null;
};

const SAVED = 'input[placeholder="Search Bookmarks"]';

/** What X offers while words are typed: whole searches first, then people. */
function suggestions(data: Json, response: NetResponse) {
  const words = variable(response, "query");
  const items = data.viewer?.search_search_by_raw_query?.global_search_typeahead?.items;
  if (!words || !Array.isArray(items)) return;
  info(`suggest:${words}`, {
    words: items.flatMap((item: Json) => (item.query ? [string(item.query, 200)] : [])).slice(0, 5),
    people: items.flatMap((item: Json) => author(item.user_results?.result) ?? []).slice(0, 10),
  });
}

function list(content: Json) {
  const about = content.list;
  const id = string(about?.rest_id ?? about?.id_str, 20);
  if (!id) return null;
  const cover = about.custom_banner_media_results?.result?.media_info ?? about.default_banner_media?.media_info;
  return { kind: "list", data: {
    id, name: string(about.name, 80), members: string(about.members_context, 60), followers: string(about.followers_context, 120),
    faces: (about.facepile_urls ?? []).map(https).filter(Boolean).slice(0, 3), cover: https(cover?.original_img_url),
    owner: author(about.owner_results?.result), following: about.following === true, pinned: about.pinning === true, private: about.accessibility === "Private", at: Date.now(),
  } };
}

/** X's own correction of a search. It is a remark about the words, not a result, so it makes no row. */
function spelling(content: Json) {
  const asked = string(content.original_query ?? content.originalQuery, 500).trim();
  const words = string((content.spelling_result ?? content.spellingResult)?.text, 500).trim();
  if (asked && words && asked !== words) info(`spelling:${asked}`, { words });
  return null;
}

const BOX = '[data-testid="SearchBox_Search_Input"]';

/** Types into X's own search box, which then asks for its suggestions. */
const suggest: Command<Call & { words: string }> = ({ document }, { words }) => {
  if (!document.querySelector(BOX)) throw new Error("The search box is not on the page");
  return { steps: [{ op: "fill", target: { css: BOX }, value: words }], until: () => suggested.has(words), deadlineMs: 6_000 };
};

/** Words X has answered for, newest last. */
const suggested = new Set<string>();

function answered(data: Json, response: NetResponse) {
  suggestions(data, response);
  const words = variable(response, "query");
  suggested.delete(words);
  suggested.add(words);
  if (suggested.size > 30) suggested.delete(suggested.values().next().value!);
}

const TABS = ["for_you", "trending", "news", "sports"];

/** Explore opens with one of its tabs. The other three only have their names here. */
const explore = (): Target => {
  const opening = (data: Json) => data.explore_page?.page_body?.initial_timeline;
  return { key: "explore:for_you", part: data => (opening(data)?.id === "for_you" ? opening(data) : null), fresh: true };
};

/** The name of a timeline is packed: a tab of Explore in letters, or one side of a story with its number in eight bytes. */
function general(response: NetResponse): Target | null {
  let packed = "";
  try { packed = atob(variable(response, "timelineId")); } catch { return null; }
  const tab = TABS.find(name => packed.includes(name));
  if (tab) return { key: `explore:${tab}`, fresh: first(response), whole: true };
  const side = { "\x9a": "top", "\x9e": "latest" }[packed[11] ?? ""];
  if (!packed.startsWith("Timeline:") || !side || packed.length < 20) return null;
  let id = 0n;
  for (const letter of packed.slice(12, 20)) id = id * 256n + BigInt(letter.charCodeAt(0));
  return { key: `story:${id}:${side}`, fresh: first(response) };
}

/** A story comes with the first posts of both its tabs. */
const storyLists = (response: NetResponse): Target[] => {
  const id = variable(response, "trendId");
  const posts = (label: string) => (data: Json) =>
    data.ai_trend_by_rest_id?.result?.page?.post_timelines?.find((side: Json) => side.label === label)?.post_timeline;
  return id ? [{ key: `story:${id}:top`, part: posts("Top"), fresh: true }, { key: `story:${id}:latest`, part: posts("Latest"), fresh: true }] : [];
};

function story(data: Json, response: NetResponse) {
  const id = variable(response, "trendId");
  const about = data.ai_trend_by_rest_id?.result;
  if (!id || !about?.core?.name) return;
  const page = about.page ?? {};
  info(`story:${id}`, {
    name: string(page.article?.title || about.core.name, 300), text: string(page.article?.article_text?.text || about.core.summary, 6_000),
    note: string(page.disclaimer, 400), at: number(page.last_updated_at_ms), picture: https(about.thumbnail?.original_img_url),
  });
}

/** The words a trend searches for, in the address X gives it. */
const wanted = (address: unknown, name: string) => {
  try { return (new URL(String(address)).searchParams.get("query") || name).slice(0, 200); } catch { return name.slice(0, 200); }
};

/** Something many people post about: words to search for, or a story X wrote itself. */
function trend(content: Json) {
  const name = string(content.name, 300);
  const id = /^twitter:\/\/trending\/(\d{1,20})$/.exec(string(content.url?.url))?.[1];
  if (!name) return null;
  if (id) return { kind: "story", data: {
    id, name, context: string(content.social_context?.text, 160), picture: https(content.thumbnail_image?.original_img_url),
    faces: (content.social_context?.context_image_urls ?? []).map(https).filter(Boolean).slice(0, 3),
  } };
  return { kind: "trend", data: {
    name, words: wanted(content.url?.url, name), rank: string(String(content.rank ?? ""), 4), context: string(content.trend_metadata?.domain_context, 160),
    detail: string(content.promotedMetadata ? content.description : content.trend_metadata?.meta_description, 200), by: string(content.promotedMetadata?.advertiser_name, 80),
  } };
}

/** Read display fields on this event alone. Titles, promotions and other rows cannot supply a score. */
function eventDetails(content: Json) {
  if (content.promotedMetadata || content.promoted_metadata) return {};
  const label = (value: unknown) => {
    const text = typeof value === "string" ? value.trim() : "";
    return text.length <= 100 && !/[\u0000-\u001f\u007f]/.test(text) ? text : "";
  };
  const score = label(content.score_label ?? content.score);
  if (/(?:^|\s)\d{1,3}\s*[-–—:]\s*\d{1,3}(?:\s|$)/.test(score)) return { score };
  const start = label(content.start_time_label ?? content.time_string ?? content.start_time);
  if (/(?:^|\s)(?:[01]?\d|2[0-3]):[0-5]\d\b|\b(?:1[0-2]|[1-9])\s*[ap]m\b/i.test(start)) return { start };
  const ms = content.start_time_ms;
  if ((typeof ms === "string" || typeof ms === "number") && /^[1-9]\d{12}$/.test(String(ms))) return { startMs: Number(ms) };
  return {};
}

/** A single event card in Explore, sometimes promoted. */
function event(content: Json) {
  const media = content.media?.media_entity?.tweet_results?.result?.media_entities2?.[0];
  const promoted = content.promotedMetadata ?? content.promoted_metadata;
  const name = string(content.title, 200);
  return name ? { kind: "event", data: {
    name, detail: string(promoted?.promoted_trend_description, 200), by: string(promoted?.advertiserResults?.result?.core?.name, 80),
    picture: https(media?.media_url_https), words: wanted(content.url?.url, name), ...eventDetails(content),
  } } : null;
}

/** X names the two lists "All" and "Mentions". */
const notices = (response: NetResponse) => `notifications:${variable(response, "timelineType").toLowerCase() || "all"}`;

/** Where each row of a list of notifications stands in time, since X only says from when on they are unread. */
const standing = new Map<string, { rows: Map<string, bigint>; seen?: bigint }>();

function position(value: unknown) {
  if (typeof value === "string" && /^\d{1,20}$/.test(value)) return BigInt(value);
  if (typeof value === "number" && Number.isSafeInteger(value) && value >= 0) return BigInt(value);
  return undefined;
}

function unread(data: Json, response: NetResponse) {
  const steps: Json[] = data.viewer_v2?.user_results?.result?.notification_timeline?.timeline?.instructions;
  if (!Array.isArray(steps)) return;
  const key = notices(response);
  const previous = first(response) ? undefined : standing.get(key);
  const rows = previous?.rows ?? new Map<string, bigint>();
  const mark = steps.find(step => step.__typename === "TimelineMarkEntriesUnreadGreaterThanSortIndex");
  const seen = mark ? position(mark.sort_index) : previous?.seen;
  for (const entry of steps.flatMap(step => step.entries ?? [])) {
    const id = string(entry?.entry_id, 200);
    const at = position(entry?.sort_index);
    if (id && !id.startsWith("cursor-") && at !== undefined) rows.set(id, at);
  }
  // Keep only the newest hundred keys, the same limit as the applet's unread list.
  const newest = [...rows].sort(([, a], [, b]) => a > b ? -1 : a < b ? 1 : 0).slice(0, 100);
  standing.set(key, { rows: new Map(newest), seen });
  if (standing.size > 8) standing.delete(standing.keys().next().value!);
  info(key, { unread: seen === undefined ? [] : newest.filter(([, at]) => at > seen).map(([id]) => id) });
}

/** What happened, who did it, and the post or person it is about. X sends only part of that post, so it is never kept as one. */
function notice(content: Json) {
  const text = string(content.rich_message?.text, 400);
  if (!text) return null;
  const { from_users: from = [], target_objects: targets = [], additional_context: more } = content.template ?? {};
  const about = Array.isArray(targets) ? targets : null;
  const people = (Array.isArray(from) ? from : []).flatMap((user: Json) => author(user?.id_results?.result) ?? []);
  const person = people.length === 1 && about?.length === 0 ? people[0] : null;
  const posts = (about ?? []).flatMap((target: Json) => target?.__typename === "TimelineNotificationTweetRef"
    ? post(target.id_results?.result, { nested: true }) ?? [] : []);
  const single = about?.length === 1 ? posts[0] : null;
  const entities = content.rich_message.entities;
  // X counts whole characters, and the applet the halves some of them are made of.
  const letters = Array.from(text);
  const place = (at: unknown) => letters.slice(0, number(at)).join("").length;
  return { kind: "notice", data: {
    icon: string(content.icon, 40), text,
    spans: (Array.isArray(entities) ? entities : []).filter((part: Json) => part?.format === "Strong").slice(0, 20)
      .map((part: Json) => ({ start: place(part.from_index), end: place(part.to_index), kind: "bold" })),
    hasVerifiedActor: people.some(person => !!person.verified),
    people: people.slice(0, 8), detail: (single?.text || string(more?.text, 300)).slice(0, 300).replace(/\s*\n\s*/g, "\n"),
    at: Date.parse(content.timestamp_ms) || Number(content.timestamp_ms) || 0,
    to: https(content.url?.url) || (single ? `https://x.com/${single.author.handle}/status/${single.id}`
      : person ? `https://x.com/${person.handle}` : ""),
  } };
}

/** Spaces X has described, newest last. */
const spaces = new Map<string, Json>();
const SPACE = /^[A-Za-z0-9]{8,20}$/;

/** X asks about each Space it draws a card for. Only one that is on, or still to come, is worth a row. */
function space(data: Json) {
  const about = data.audioSpace?.metadata;
  const id = string(about?.rest_id, 20);
  if (!SPACE.test(id)) return;
  spaces.delete(id);
  const state = ({ Running: "live", NotStarted: "planned" } as Record<string, string>)[string(about.state)];
  const at = number(about.scheduled_start);
  if (state && string(about.title, 140)) {
    const held = data.audioSpace.participants ?? {};
    const hosts = (Array.isArray(held.admins) ? held.admins : []).map((one: Json) => string(one?.display_name, 60)).filter(Boolean);
    const host = author(about.creator_results?.result)?.name ?? hosts[0] ?? "";
    spaces.set(id, { id, state, name: string(about.title, 140), host, others: Math.max(0, hosts.length - 1), listening: number(held.total), at });
    if (spaces.size > 40) spaces.delete(spaces.keys().next().value!);
  }
  info("spaces", { all: [...spaces.values()].reverse() });
}

const SIDES = '[role="tablist"][aria-label="Trend Timeline"] [role="tab"]';

/** Explore, search and notifications. */
export const discover: Area = {
  lists: { SearchByRawQuery: searchList, bookmarkSearchQuery: savedList, explorePageQuery: explore, genericTimelineQuery: general, AiTrendById: storyLists,
    NotificationsTimeline: response => ({ key: notices(response), fresh: first(response) }) },
  values: { globalSearchTypeaheadQuery: answered, AiTrendById: story, NotificationsTimeline: unread, AudioSpaceById: space },
  items: { TimelineTwitterList: list, TimelineTrend: trend, TimelineEventSummary: event, TimelineNotification: notice, TimelineSpelling: spelling },
  place: (path, doc) => {
    if (path === "/search") {
      const asked = new URLSearchParams(doc.location.search);
      const product = PRODUCTS[asked.get("f") ?? ""];
      return product ? search(product, asked.get("q") ?? "") : "";
    }
    if (path === "/i/history") {
      const words = doc.querySelector<HTMLInputElement>(SAVED)?.value.trim();
      return words ? search("bookmarks", words) : "";
    }
    if (path === "/notifications") return "notifications:all";
    if (path === "/notifications/mentions") return "notifications:mentions";
    if (path === "/explore") return "explore:for_you";
    const tab = /^\/explore\/tabs\/(\w+)$/.exec(path)?.[1];
    if (tab) return `explore:${tab}`;
    const id = /^\/i\/trending\/(\d{1,20})$/.exec(path)?.[1];
    if (id) {
      const at = [...doc.querySelectorAll(SIDES)].findIndex(side => side.getAttribute("aria-selected") === "true");
      return at < 0 ? "" : `story:${id}:${at ? "latest" : "top"}`;
    }
    return "";
  },
  choose: (list, doc) => {
    if (list.startsWith("search:bookmarks:") && doc.querySelector(SAVED)) return [{ op: "fill", target: { css: SAVED }, value: list.slice("search:bookmarks:".length) }];
    if (list.startsWith("story:") && doc.querySelector(SIDES)) return [{ op: "click", target: { css: SIDES, nth: list.endsWith(":latest") ? 1 : 0 } }];
    return null;
  },
  views: { suggest: (_, words) => Number(suggested.has(words)) },
  forget: () => { suggested.clear(); standing.clear(); spaces.clear(); },
  commands: { suggest },
};
