import type { Command, NetResponse, Step } from "@moksha/page";
import { article, embed } from "../article.ts";
import { first, pick, variable, type Area, type Call, type Json } from "../area.ts";
import { articles, byText, covered, currentList, homeTabs, live } from "../dom.ts";
import { begin, settled } from "../evidence.ts";
import { info, list } from "../store.ts";
import { SLOW } from "./people.ts";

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

/** A topic or a list, as X offers it for a tab. Null for a kind that is not known here. */
function offer(item: Json) {
  if (item.tag) return { id: String(item.tag), kind: "topic", name: item.name, tab: item.tab_label || item.name, icon: item.icon_name ?? "" };
  if (item.list?.rest_id) return { id: String(item.list.rest_id), kind: "list", name: item.list.name, tab: item.list.name, icon: "" };
  const community = item.community_results?.result;
  if (community?.rest_id) return { id: String(community.rest_id), kind: "community", name: community.name, tab: community.name, icon: "" };
  return null;
}

const offers = (items: Json[] = []) => items.map(offer).filter(item => item?.name);

const sheet = (doc: Document) => [...doc.querySelectorAll('[role="dialog"]')].find(dialog => dialog.querySelector('[aria-label="Search timelines"]'));

const inSheet = (css: string) => ({ css: `[role="dialog"] ${css}` });
const openSheet: Step = { op: "click", target: live('button[aria-label="Manage timelines"]'), timeoutMs: SLOW };
const closeSheet: Step = { op: "click", target: inSheet('button[aria-label="Close"]'), timeoutMs: SLOW };

/** Shows or closes X's own sheet. Nothing is changed. */
const showTimelines: Command<Call & { on: boolean }> = ({ document }, { on }) =>
  !!sheet(document) === on ? { satisfied: true } : { steps: [on ? openSheet : closeSheet], until: () => !!sheet(document) === on, deadlineMs: on ? 2_500 : 5_000 };

const GROK = /^\/i\/(jf\/)?grok/;
const EXPLAIN = 'article button[aria-label="Explain this post"]';

/** Presses X's own button on a post. X then goes to Grok, or first asks the reader to link their account to it. */
const showExplain: Command<Call & { id: string }> = ({ document }, { id }) => {
  const nth = [...document.querySelectorAll(EXPLAIN)].findIndex(button => articles(document).get(id)?.contains(button));
  if (nth < 0) throw new Error("The button is not on the page");
  return { steps: [{ op: "click", target: { css: EXPLAIN, nth } }], until: () => GROK.test(document.location.pathname), deadlineMs: 5_000 };
};

/** What opens the whole of a part in X's sheet. It shows only its first few topics, and no list or community, until it is asked. */
const PART: Record<string, { css: string; text?: string }> = { list: inSheet('button[aria-label="Expand Lists"]'), community: inSheet('button[aria-label="Expand Communities"]'), topic: { ...inSheet("section button"), text: "See " } };

/** Adds a tab to Home or takes it away, with the button X has for it in its sheet. */
const setTimeline: Command<Call & { id: string; kind: string; name: string; on: boolean }> = ({ document }, args) => {
  const change = inSheet(`button[aria-label=${JSON.stringify(`${args.on ? "Pin" : "Unpin"} ${args.name}`)}]`);
  const way: Step = { op: "click", target: args.on ? PART[args.kind] : { ...inSheet("section button"), text: "Edit" }, timeoutMs: SLOW };
  const steps: Step[] = [...(sheet(document) ? [closeSheet] : []), openSheet, way, { op: "click", target: change, timeoutMs: SLOW }, closeSheet];
  return {
    steps,
    guard: (element: Element | null, completed: number) => {
      if (!element) return false;
      if (completed === steps.length - 2) {
        begin({
          ...pick(args), by: args.on ? "/pinButtonMutation" : "/unpinButtonMutation", names: sent => (sent.strId ?? sent.communityId ?? sent.id) === args.id,
          proof: data => (args.on ? data?.pin_timeline?.__typename === "PinTimelineSuccessResult" : data?.unpin_timeline?.__typename === "UnpinTimelineSuccessResult"),
        });
      }
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
  };
};

const CHOICES = '[role="radiogroup"][aria-label="Poll options"] button[role="radio"]';

/** Casts the one vote a reader has in a poll. X lets nobody change it or take it back. */
const votePoll: Command<Call & { id: string; choice: number }> = ({ document }, args) => {
  const find = () => [...(articles(document).get(args.id)?.querySelectorAll(CHOICES) ?? [])][args.choice - 1];
  const button = find();
  if (!button) throw new Error("The poll takes no vote");
  return {
    steps: [{ op: "click", target: { css: CHOICES, nth: [...document.querySelectorAll(CHOICES)].indexOf(button) } }],
    guard: (element: Element | null) => {
      if (!element || element !== find()) return false;
      begin({
        ...pick(args), by: "/v2/capi/passthrough/1",
        names: sent => sent["twitter:long:original_tweet_id"] === args.id && sent["twitter:string:selected_choice"] === String(args.choice),
        proof: (_data, _id, reply) => reply?.card?.binding_values?.selected_choice?.string_value === String(args.choice),
      });
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
  };
};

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
    pinnedTimelinesManagementSheetQuery: data => {
      info("offers", { pinned: offers(data.pinned_timelines?.pinned_timelines), all: offers(data.pinnable_timelines?.pinnable_timelines) });
    },
  },
  writes: ["/pinButtonMutation", "/unpinButtonMutation", "/v2/capi/passthrough/1"],
  views: { sheet: doc => Number(!!sheet(doc)), shut: doc => Number(!sheet(doc)), grok: doc => Number(GROK.test(doc.location.pathname)) },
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
  commands: { showReplies, showTimelines, showExplain, setTimeline, votePoll },
};
