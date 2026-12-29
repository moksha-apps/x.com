import type { Command, NetResponse, Step } from "@moksha/page";
import { article, embed } from "../article.ts";
import { first, variable, type Area, type Call } from "../area.ts";
import { articles, byText, covered, currentList, homeTabs } from "../dom.ts";
import { info, list } from "../store.ts";

/** The pages about one post, by the last part of their address. */
const ABOUT: Record<string, string> = { quotes: "quotes", retweets: "reposts", hidden: "hidden" };

interface More extends Call {
  list: string;
  /** A post of the conversation the button continues, or nothing for the one at the end of the page. */
  id: string;
  text: string;
}

/** X's own button for more replies. It stands below the posts of its conversation, or on its own. */
function moreButton(doc: Document, { id, text }: More): HTMLButtonElement | undefined {
  const line = id ? articles(doc).get(id)?.closest("li") : null;
  if (id && !line) return undefined;
  return [...doc.querySelectorAll<HTMLButtonElement>("li button")].find(button => {
    const own = button.closest("li");
    return button.textContent?.trim() === text && !button.closest("article") && (line ? own === line : !own?.querySelector("article"));
  });
}

const showReplies: Command<More> = ({ document }, args) => {
  if (currentList(document) !== args.list) throw new Error("Another list is open");
  const button = moreButton(document, args);
  if (!button && args.id) throw new Error("The button is not on the page");
  const steps: Step[] = [{ op: "click", target: { css: "li button", text: args.text, exact: true } }];
  if (button) {
    steps[0] = { op: "click", target: byText(document, "li button", button) };
    if (covered(button)) steps.unshift({ op: "scroll", to: { x: 0, y: Math.max(0, scrollY + button.getBoundingClientRect().top - innerHeight / 2) } });
  } else {
    // The one at the end is drawn once the page has been scrolled there.
    steps.unshift({ op: "scroll", to: "end" });
  }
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

/** The tabs of Home that were opened lately, oldest first. */
const turns: { at: number; list: string }[] = [];
/** The tab of a pinned topic or list, by the number X asks for it with. */
const pinned = new Map<string, string>();

function turn(list: string) {
  if (!list || turns.at(-1)?.list === list) return;
  turns.push({ at: Date.now(), list });
  if (turns.length > 20) turns.shift();
}

/** X never says which tab a number belongs to, so the first request with it goes to the tab that was open as it left. */
export function pinnedList(id: string, response: NetResponse) {
  const free = (list?: string) => !!list?.startsWith(PIN) && ![...pinned.values()].includes(list);
  const key = pinned.get(id) ?? [turns.findLast(({ at }) => at <= (response.sentAt ?? Date.now()))?.list, currentList(document)].find(free);
  if (!key) return null;
  pinned.set(id, key);
  return { key };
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
    if (document.location.pathname !== "/home") return;
    turn(currentList(document));
    const tabs = [...homeTabs(document).keys()];
    if (tabs.length) info("tabs", { pins: tabs.filter(key => key.startsWith(PIN)).map(key => key.slice(PIN.length)) });
  },
  commands: { showReplies },
};
