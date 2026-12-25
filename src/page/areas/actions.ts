import type { Command, Step } from "@moksha/page";
import { pick, type Area, type Call } from "../area.ts";
import { articles } from "../dom.ts";
import { begin, settled, type Attempt } from "../evidence.ts";
import { answerButton, SLOW } from "./people.ts";

interface OnPost extends Call {
  id: string;
  on: boolean;
}

const MORE = 'button[aria-haspopup="menu"][aria-label="More"]';

/** The button that opens the menu of post `id`, never the one of a quoted post. */
function menuButton(doc: Document, id: string): Element | null {
  const article = articles(doc).get(id);
  return [...(article?.querySelectorAll(MORE) ?? [])].find(button => button.closest("article") === article) ?? null;
}

const row = (text: string) => ({ css: '[role="menu"] [role="menuitem"]', text, exact: true });
type Press = Extract<Step, { op: "click" }>["target"];

/**
 * Opens the menu of a post and presses `presses` one after another. Only the last one changes something, so
 * `record` runs just before it.
 */
function fromMenu(document: Document, id: string, presses: Press[], record: () => void) {
  const trigger = menuButton(document, id);
  if (!trigger) throw new Error("The post is not on the page");
  // An attempt that stopped half way leaves its menu open, and a second press would close it.
  const open = trigger.getAttribute("aria-expanded") === "true" ? 0 : 1;
  const first: Step[] = [{ op: "click", target: { css: MORE, nth: [...document.querySelectorAll(MORE)].indexOf(trigger) } }];
  return {
    steps: [...first.slice(0, open), ...presses.map(target => ({ op: "click" as const, target, timeoutMs: SLOW }))],
    guard: (element: Element | null, completed: number) => {
      const now = menuButton(document, id);
      if (!element || !now) return false;
      if (completed < open) return element === now;
      if (completed === open && element.closest('[role="menu"]')?.getAttribute("aria-labelledby") !== now.id) return false;
      if (completed === open + presses.length - 1) record();
      return true;
    },
  };
}

/** One change from a post's menu. `presses`, the request and its proof depend on which way it goes. */
const change = <T extends OnPost>(presses: (args: T) => Press[], by: (args: T) => string, proof: (args: T) => Attempt["proof"]): Command<T> => ({ document }, args) => ({
  ...fromMenu(document, args.id, presses(args), () => begin({ ...pick(args), by: by(args), names: args.id, proof: proof(args) })),
  until: () => settled(args.submissionId),
  deadlineMs: 14_000,
});

/** Where X's note stands in place of a post that was hidden. Only that note can undo it. */
const notes = new Map<string, Element>();

const undoButtons = (doc: Document) => [...doc.querySelectorAll("button")].filter(button => button.textContent?.trim() === "Undo");

/** X answers this request with nothing, so its status proves it. */
const hidePost: Command<OnPost & { ad: boolean }> = ({ document }, args) => {
  const record = () => begin({
    ...pick(args), by: "/2/timeline/feedback.json", names: sent => sent.feedback_type === "DontLike" && sent.undo === String(!args.on), proof: () => true,
  });
  const end = { until: () => settled(args.submissionId), deadlineMs: 14_000 };
  if (args.on) {
    return {
      ...fromMenu(document, args.id, [row(`Not interested in this ${args.ad ? "ad" : "post"}`)], () => {
        const place = articles(document).get(args.id)?.parentElement?.closest("li");
        if (place) notes.set(args.id, place);
        record();
      }),
      ...end,
    };
  }
  const buttons = undoButtons(document);
  const undo = buttons.find(button => notes.get(args.id)?.contains(button));
  if (!undo) throw new Error("The note is no longer on the page");
  return {
    steps: [{ op: "click", target: { css: "button", text: "Undo", exact: true, nth: buttons.indexOf(undo) } }],
    guard: (element: Element | null) => {
      if (element !== undo) return false;
      record();
      return true;
    },
    ...end,
  };
};

/** Opens one of X's own dialogs from the menu of a post. Nothing is sent. */
const openDialog: Command<Call & { id: string; row: string }> = ({ document }, args) => ({
  ...fromMenu(document, args.id, [row(args.row)], () => {}),
  until: () => dialog(document),
  deadlineMs: 10_000,
});

const dialog = (doc: Document) => !!doc.querySelector('[role="dialog"]');

/** What the reader can do with one post, from its menu. */
export const actions: Area = {
  views: { dialog: doc => Number(dialog(doc)) },
  writes: ["/2/timeline/feedback.json", "/1.1/mutes/conversations/create.json", "/1.1/mutes/conversations/destroy.json",
    "/pinTweetMutation", "/unpinTweetMutation", "/changeConversationControlPutMutation", "/changeConversationControlDeleteMutation",
    "/deleteTweetMutation"],
  commands: {
    hidePost,
    setConversationMuted: change(
      ({ on }) => [row(`${on ? "Mute" : "Unmute"} this conversation`)],
      ({ on }) => `/1.1/mutes/conversations/${on ? "create" : "destroy"}.json`,
      () => (_, id, reply) => reply?.id_str === id),
    setPinned: change(
      ({ on }) => (on ? [row("Pin to your profile"), answerButton("Pin")] : [row("Unpin from profile"), answerButton("Unpin")]),
      ({ on }) => (on ? "/pinTweetMutation" : "/unpinTweetMutation"),
      ({ on }) => data => (on ? data?.pin_tweet : data?.unpin_tweet)?.success === true),
    /** `who` is X's own wording of the choice. */
    setAudience: change<OnPost & { who: string }>(
      ({ who }) => [row("Change who can reply"), { css: '[role="menuitemradio"]', text: who, exact: true }],
      ({ who }) => (who === "Everyone" ? "/changeConversationControlDeleteMutation" : "/changeConversationControlPutMutation"),
      ({ who }) => data => (who === "Everyone" ? data?.tweet_conversation_control_delete : data?.tweet_conversation_control_put) === "Done"),
    deletePost: change(
      () => [row("Delete"), answerButton("Delete")],
      () => "/deleteTweetMutation",
      () => (data, id) => data?.delete_tweet?.tweet_results?.rest_id === id),
    openDialog,
  },
};
