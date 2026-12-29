import type { Command, Step } from "@moksha/page";
import { pick, type Area, type Call } from "../area.ts";
import { articles } from "../dom.ts";
import { begin, settled, type Attempt } from "../evidence.ts";
import { source } from "../source.ts";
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

/** Where X's note stands in place of a post that was hidden, and X's number for that place. Only that note can undo it. */
const notes = new Map<string, { place: Element; entry: string }>();

/**
 * The post a feedback request is about. Its body does not say. Its address does, in a short binary record: a field of
 * type 6, whose number follows as a varint with its sign in the lowest bit. Anything else names nothing.
 */
function feedbackOn(address: string): string {
  try {
    const packed = new URL(address, "https://x.com").searchParams.get("action_metadata") ?? "";
    const bytes = [...atob(packed.replaceAll(" ", "+"))].map(letter => letter.charCodeAt(0));
    if (bytes[2] !== 0x16) return "";
    let value = 0n;
    for (let at = 3; at < Math.min(bytes.length, 13); at++) {
      value |= BigInt(bytes[at]! & 127) << BigInt(7 * (at - 3));
      if (bytes[at]! < 128) return String(value >> 1n);
    }
  } catch { /* It names nothing. */ }
  return "";
}

const undoButtons = (doc: Document) => [...doc.querySelectorAll("button")].filter(button => button.textContent?.trim() === "Undo");

/** X answers this request with nothing, so its status proves it. */
const hidePost: Command<OnPost & { ad: boolean }> = ({ document }, args) => {
  // A repost has a number of its own in the list, beside that of the post.
  const record = (entry: string) => begin({
    ...pick(args), by: "/2/timeline/feedback.json",
    names: (sent, address) => sent.feedback_type === "DontLike" && sent.undo === String(!args.on) && [args.id, entry].includes(feedbackOn(address) || "none"),
    proof: () => true,
  });
  const end = { until: () => settled(args.submissionId), deadlineMs: 14_000 };
  if (args.on) {
    return {
      ...fromMenu(document, args.id, [row(`Not interested in this ${args.ad ? "ad" : "post"}`)], () => {
        const article = articles(document).get(args.id);
        const place = article?.parentElement?.closest("li");
        const entry = source(article ?? null, props => /-(\d{1,20})$/.exec(String(props.value?.entryId ?? ""))?.[1]) ?? "";
        if (place) notes.set(args.id, { place, entry });
        record(entry);
      }),
      ...end,
    };
  }
  const buttons = undoButtons(document);
  const note = notes.get(args.id);
  const undo = buttons.find(button => note?.place.contains(button));
  if (!note || !undo) throw new Error("The note is no longer on the page");
  return {
    steps: [{ op: "click", target: { css: "button", text: "Undo", exact: true, nth: buttons.indexOf(undo) } }],
    guard: (element: Element | null) => {
      if (element !== undo) return false;
      record(note.entry);
      return true;
    },
    ...end,
  };
};

/** What X's note asks once a post is hidden: the start of its button, and the name its request gives the answer. */
const REASONS = { person: ["Show fewer", "SeeFewer"], topic: ["This post isn", "NotRelevant"] } as const;

/** Answers one question of X's note, so only while that note still stands where the post was. */
const tellMore: Command<OnPost & { why: keyof typeof REASONS }> = ({ document }, args) => {
  const [words, type] = REASONS[args.why];
  const note = notes.get(args.id);
  const buttons = [...document.querySelectorAll("button")];
  const button = buttons.find(one => note?.place.contains(one) && one.textContent?.trim().startsWith(words));
  if (!note || !button) throw new Error("X does not ask this about the post");
  return {
    steps: [{ op: "click", target: { css: "button", nth: buttons.indexOf(button) } }],
    guard: (element: Element | null) => {
      if (element !== button) return false;
      begin({
        ...pick(args), by: "/2/timeline/feedback.json",
        names: (sent, address) => sent.feedback_type === type && sent.undo === "false" && [args.id, note.entry].includes(feedbackOn(address) || "none"),
        proof: () => true,
      });
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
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
    tellMore,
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
