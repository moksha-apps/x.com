import type { Command, Step } from "@moksha/page";
import { first, variable, type Area, type Call } from "../area.ts";
import { articles, byText, covered, currentList } from "../dom.ts";
import { list } from "../store.ts";

/** The pages about one post, by the last part of their address. */
const ABOUT: Record<string, string> = { quotes: "quotes", retweets: "reposts", hidden: "hidden" };

interface More extends Call {
  list: string;
  /** A post of the conversation the button continues, or nothing for the one at the end of the page. */
  id: string;
  text: string;
}

/** X's own button for more replies, which says Retry once it has failed. It stands below the posts of its conversation, or on its own. */
function moreButton(doc: Document, { id, text }: More): HTMLButtonElement | undefined {
  const line = id ? articles(doc).get(id)?.closest("li") : null;
  if (id && !line) return undefined;
  return [...doc.querySelectorAll<HTMLButtonElement>("li button")].find(button => {
    const own = button.closest("li");
    return [text, "Retry"].includes(button.textContent?.trim() ?? "") && !button.closest("article") && (line ? own === line : !own?.querySelector("article"));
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

/** Home's topic tabs and timelines, reply order, articles and post pages. */
export const feed: Area = {
  lists: {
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
  commands: { showReplies },
};
