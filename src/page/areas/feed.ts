import type { Command, NetResponse, Step } from "@moksha/page";
import { article, embed } from "../article.ts";
import { first, variable, type Area, type Call } from "../area.ts";
import { articles, byText, covered, currentList, homeTabs } from "../dom.ts";
import { replay } from "../network.ts";
import { info, list, withdraw } from "../store.ts";
import { timeline } from "../timeline.ts";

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
/** The tabs two numbers laid claim to. No request says anything about them until the reader comes to them again. */
const disputed = new Set<string>();
/** Answers nobody can say the tab of yet, with the name they came under and their posts. Only the latest are kept whole. */
let unnamed: { id: string; name: string; posts: Set<string>; response: NetResponse | null; at: number }[] = [];
const UNNAMED_MAX = 4;
const COMPARED_MAX = 24;

/** The reader came to [list], or [chose] it once more where X may still show it. */
function turn(list: string, chose = false) {
  if (!list || turns.at(-1)?.list === list && !(chose && disputed.has(list))) return;
  // What left while two numbers laid claim to the tab says nothing about it any more.
  if (disputed.delete(list)) for (const each of turns) if (each.list === list) each.list = "";
  turns.push({ at: Date.now(), list });
  if (turns.length > 20) turns.shift();
}

const sentIn = ({ sentAt }: NetResponse) => (sentAt === undefined ? undefined : turns.findLast(({ at }) => at <= sentAt)?.list);

/**
 * X never says which tab a number belongs to, and two tabs or a page elsewhere can bear the same name. So the first request
 * with the number goes to the tab that was open as it left. That is a guess: its posts stand there, and nothing links to it.
 * What left before any tab was known waits until its posts are drawn under one, see [recognize].
 */
export function pinnedList(id: string, response: NetResponse, name: string) {
  if (!id) return null;
  const open = sentIn(response);
  // A page elsewhere asked for it, so it is no tab's.
  if (open?.startsWith("/")) return null;
  const known = pinned.get(id);
  if (!open || open === UNDRAWN) {
    if (known) return { key: known };
    if (response.sentAt !== undefined) unnamed = [...unnamed, { id, name, posts: postsOf(response), response, at: response.sentAt }].slice(-COMPARED_MAX)
      .map((each, index, all) => index < all.length - UNNAMED_MAX ? { ...each, response: null } : each);
    return null;
  }
  if (!open.startsWith(PIN)) return known ? { key: known } : null;
  if (known === open) return { key: open };
  return claims(id, open) ? { key: open } : null;
}

/** The posts that have a row of their own in an answer. One that is only quoted or mentioned has none. */
function postsOf({ body }: NetResponse): Set<string> {
  try { return new Set((timeline(JSON.parse(body).data)?.rows ?? []).flatMap(({ post }) => post && "id" in post ? [post.id] : [])); } catch { return new Set(); }
}

/** Whether number [id] is now the one of tab [open]. */
function claims(id: string, open: string) {
  if (disputed.has(open)) return false;
  const known = pinned.get(id);
  // A later request said the same already.
  if (known === open) return true;
  // Two numbers for one tab, or two tabs for one number: one of the guesses is wrong, and nobody can say which. So what
  // was shown under either of the names goes too.
  const other = [...pinned].find(([, key]) => key === open)?.[0];
  if (known || other) {
    pinned.delete(id);
    if (other) pinned.delete(other);
    for (const key of new Set([open, known])) if (key) { disputed.add(key); withdraw(key); }
    return false;
  }
  pinned.set(id, open);
  return true;
}

/** Finds the tab of an answer that came too early by what X drew: every post under the open tab is in that answer, and in no other. */
function recognize(doc: Document, open: string) {
  if (!unnamed.length || !open.startsWith(PIN)) return;
  const ids = [...articles(doc).keys()];
  if (ids.length < 2) return;
  const fits = unnamed.filter(({ posts }) => ids.every(id => posts.has(id)));
  const found = fits.find(({ response }) => response);
  if (!found || fits.some(({ id }) => id !== found.id)) return;
  // Posts of the tab before can still stand there after another was chosen.
  const since = turns.filter(({ at, list }) => at > found.at && list !== UNDRAWN);
  if (since.some(({ list }) => list !== open)) return;
  unnamed = unnamed.filter(({ id }) => id !== found.id);
  if (claims(found.id, open)) for (const { response, name } of fits) if (response) replay(response, name);
}

/** Home's topic tabs and timelines, reply order, articles and post pages. */
export const feed: Area = {
  lists: {
    HomeTimeline: response => {
      const tag = variable(response, "tag");
      return tag ? pinnedList(tag, response, "HomeTimeline") : { key: "home:for-you" };
    },
    /** A list's own page asks for the same thing. */
    ListTimeline: response => {
      const id = variable(response, "listId");
      return location.pathname === "/home" ? pinnedList(id, response, "ListTimeline") : id ? { key: `list:${id}`, fresh: first(response) } : null;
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
    if (doc.location.pathname === "/home") turn(currentList(doc) || UNDRAWN);
    if (!list.startsWith(PIN)) return null;
    const tab = homeTabs(doc).get(list);
    if (!tab) throw new Error("The tab is not on the page");
    turn(list, true);
    return [{ op: "click", target: byText(doc, '[role="tab"]', tab) }];
  },
  doubts: list => disputed.has(list),
  again: list => { if (disputed.has(list)) turn(list, true); },
  look: ({ document }) => {
    // What is asked for from another page belongs to no tab, also when it arrives on Home.
    if (document.location.pathname !== "/home") return turn(document.location.pathname);
    const open = currentList(document);
    turn(open || UNDRAWN);
    recognize(document, open);
    const tabs = [...homeTabs(document).keys()];
    if (tabs.length) info("tabs", { pins: tabs.filter(key => key.startsWith(PIN)).map(key => key.slice(PIN.length)) });
  },
  forget: () => { turns.length = 0; pinned.clear(); disputed.clear(); unnamed = []; },
  commands: { showReplies },
};
