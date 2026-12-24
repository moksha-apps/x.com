import type { Command, NetResponse } from "@moksha/page";
import { first, variable, type Area, type Call, type Json, type Target } from "../area.ts";
import { author, https, number, string } from "../post.ts";
import { info } from "../store.ts";

const PRODUCTS: Record<string, string> = { "": "top", live: "latest", user: "people", media: "media", list: "lists" };

/** The words of a search and the tab it is on, as in `search:latest:some words`. */
const search = (product: string, words: string) => `search:${product}:${words.trim()}`;

const searchList = (response: NetResponse): Target | null => {
  const [product, words] = [variable(response, "product").toLowerCase(), variable(response, "rawQuery")];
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
    owner: author(about.owner_results?.result),
  } };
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

/** The large picture an advertiser has at the top of Explore. */
function event(content: Json) {
  const media = content.media?.media_entity?.tweet_results?.result?.media_entities2?.[0];
  const promoted = content.promotedMetadata;
  const name = string(content.title, 200);
  return name ? { kind: "event", data: {
    name, detail: string(promoted?.promoted_trend_description, 200), by: string(promoted?.advertiserResults?.result?.core?.name, 80),
    picture: https(media?.media_url_https), words: wanted(content.url?.url, name),
  } } : null;
}

const SIDES = '[role="tablist"][aria-label="Trend Timeline"] [role="tab"]';

/** Explore, search and notifications. */
export const discover: Area = {
  lists: { SearchByRawQuery: searchList, bookmarkSearchQuery: savedList, explorePageQuery: explore, genericTimelineQuery: general, AiTrendById: storyLists },
  values: { globalSearchTypeaheadQuery: answered, AiTrendById: story },
  items: { TimelineTwitterList: list, TimelineTrend: trend, TimelineEventSummary: event },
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
  commands: { suggest },
};
