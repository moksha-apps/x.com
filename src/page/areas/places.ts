import { type Area, type Json } from "../area.ts";
import { number, string } from "../post.ts";
import { info } from "../store.ts";

const SHOWN: Record<string, string> = { "/settings/blocked/all": "blocked", "/settings/muted/all": "muted" };

/** A muted word: where it is muted, from whom, and until when. 0 is until the reader unmutes it. */
function word(item: Json) {
  const where: unknown[] = Array.isArray(item.mute_surfaces) ? item.mute_surfaces : [];
  const but: unknown[] = Array.isArray(item.mute_options) ? item.mute_options : [];
  return {
    id: string(item.id, 40), word: string(item.keyword, 200), until: number(item.valid_until),
    home: where.includes("home_timeline"), alerts: where.includes("notifications"), strangers: but.includes("exclude_following_accounts"),
  };
}

/** Lists, communities, settings and what else the drawer opens. */
export const places: Area = {
  lists: {
    blockedAccountsQuery: () => ({ key: "blocked" }),
    mutedAccountsQuery: () => ({ key: "muted" }),
  },
  replies: {
    "/mutes/keywords/list.json": data => { if (Array.isArray(data.muted_keywords)) info("words", { all: data.muted_keywords.slice(0, 200).map(word) }); },
  },
  place: path => SHOWN[path] ?? "",
};
