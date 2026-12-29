import type { Command, NetResponse, Step } from "@moksha/page";
import { article, embed } from "../article.ts";
import { first, variable, type Area, type Call } from "../area.ts";
import { articles, byText, covered, currentList, homeTabs } from "../dom.ts";
import { info, list } from "../store.ts";

/** The pages about one post, by the last part of their address. */
const ABOUT: Record<string, string> = { quotes: "quotes", retweets: "reposts", hidden: "hidden" };

interface More extends Call {
  list: string;
  /** A post of the conversation the button continues. Without one X's button cannot be told from others. */
  id: string;
  text: string;
}

/** X's own button for more replies, in the same row as post [id] and with the words X sent for it. Two that fit are none. */
function moreButton(doc: Document, { id, text }: More): HTMLButtonElement | undefined {
  const line = articles(doc).get(id)?.closest("li");
  if (!line || !text) return undefined;
  const found = [...line.querySelectorAll<HTMLButtonElement>("button")].filter(button =>
    button.textContent?.trim() === text && !button.closest("article") && button.closest("li") === line);
  return found.length === 1 ? found[0] : undefined;
}

const showReplies: Command<More> = ({ document }, args) => {
  if (currentList(document) !== args.list) throw new Error("Another list is open");
  const button = moreButton(document, args);
  if (!button) throw new Error("The button is not on the page");
  const steps: Step[] = [{ op: "click", target: byText(document, "li button", button) }];
  if (covered(button)) steps.unshift({ op: "scroll", to: { x: 0, y: Math.max(0, scrollY + button.getBoundingClientRect().top - innerHeight / 2) } });
  const before = list(args.list)?.replies ?? 0;
  return {
    steps,
    guard: (element: Element | null, completed: number) => completed < steps.length - 1 || (!!element && element === moreButton(document, args)),
    until: () => (list(args.list)?.replies ?? 0) > before,
    // Short, since a button that is not drawn yet needs another scroll and not more waiting.
    deadlineMs: 5_000,
  };
};

const PIN = "home:pin:";
/** Home before X drew its tabs. */
const UNDRAWN = "home:";

/** The tabs of Home and the addresses elsewhere that were opened lately, oldest first. */
const turns: { at: number; list: string }[] = [];
/** The tab of a pinned topic or list, by the number X asks for it with. */
const pinned = new Map<string, string>();

function turn(list: string) {
  if (!list || turns.at(-1)?.list === list) return;
  turns.push({ at: Date.now(), list });
  if (turns.length > 20) turns.shift();
}

/**
 * X never says which tab a number belongs to, and two tabs or a page elsewhere can bear the same name. So the first request
 * with the number goes to the tab that was open as it left. That is a guess: its posts stand there, and nothing links to it.
 */
export function pinnedList(id: string, response: NetResponse) {
  if (!id) return null;
  const sent = turns.findLast(({ at }) => at <= (response.sentAt ?? Date.now()));
  const open = !sent || sent.list === UNDRAWN ? currentList(document) : sent.list;
  // A page elsewhere asked for it, so it is no tab's.
  if (open.startsWith("/")) return null;
  const known = pinned.get(id);
  if (!open.startsWith(PIN)) return known ? { key: known } : null;
  if (known === open) return { key: open };
  // Two numbers for one tab, or two tabs for one number: one of the guesses is wrong, and nobody can say which. The next request decides.
  const other = [...pinned].find(([, key]) => key === open)?.[0];
  if (known || other) {
    pinned.delete(id);
    if (other) pinned.delete(other);
    return null;
  }
  pinned.set(id, open);
  return { key: open };
}

/** Home's topic tabs and timelines, reply order, articles and post pages. */
export const feed: Area = {
  lists: {
    HomeTimeline: response => {
      const tag = variable(response, "tag");
      return tag ? pinnedList(tag, response) : { key: "home:for-you" };
    },
    /** A list's own page asks for the same thing. */
    ListTimeline: response => {
      const id = variable(response, "listId");
      return location.pathname === "/home" ? pinnedList(id, response) : id ? { key: `list:${id}`, fresh: first(response) } : null;
    },
    tweetRetweetersQuery: response => {
      const id = variable(response, "tweetId");
      return id ? { key: `reposts:${id}`, fresh: first(response) } : null;
    },
    hiddenRepliesModeratedTimelineQuery: response => {
      const id = variable(response, "rootTweetId");
      return id ? { key: `hidden:${id}`, fresh: first(response) } : null;
    },
  },
  place: path => {
    const [, id, part = ""] = /^\/\w+\/status\/(\d{1,20})\/(\w+)$/.exec(path) ?? [];
    return id && ABOUT[part] ? `${ABOUT[part]}:${id}` : "";
  },
  values: {
    ArticleByTweetId: (data, response) => article(variable(response, "restId"), data.tweet_result_by_rest_id?.result),
    articleReaderModeByTweetIdQuery: (data, response) => article(variable(response, "restId"), data.tweet_result_by_rest_id?.result),
    TweetResultByRestId: data => embed(data.tweet_result_by_rest_id?.result),
  },
  choose: (list, doc) => {
    if (!list.startsWith(PIN)) return null;
    const tab = homeTabs(doc).get(list);
    if (!tab) throw new Error("The tab is not on the page");
    turn(list);
    return [{ op: "click", target: byText(doc, '[role="tab"]', tab) }];
  },
  look: ({ document }) => {
    // What is asked for from another page belongs to no tab, also when it arrives on Home.
    if (document.location.pathname !== "/home") return turn(document.location.pathname);
    turn(currentList(document) || UNDRAWN);
    const tabs = [...homeTabs(document).keys()];
    if (tabs.length) info("tabs", { pins: tabs.filter(key => key.startsWith(PIN)).map(key => key.slice(PIN.length)) });
  },
  forget: () => { turns.length = 0; pinned.clear(); },
  commands: { showReplies },
};
