import type { Command, NetResponse } from "@moksha/page";
import { first, variable, type Area, type Call, type Json, type Target } from "../area.ts";
import { author, https, string } from "../post.ts";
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

/** Explore, search and notifications. */
export const discover: Area = {
  lists: { SearchByRawQuery: searchList, bookmarkSearchQuery: savedList },
  values: { globalSearchTypeaheadQuery: answered },
  items: { TimelineTwitterList: list },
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
    return "";
  },
  choose: (list, doc) => list.startsWith("search:bookmarks:") && doc.querySelector(SAVED)
    ? [{ op: "fill", target: { css: SAVED }, value: list.slice("search:bookmarks:".length) }] : null,
  views: { suggest: (_, words) => Number(suggested.has(words)) },
  commands: { suggest },
};
