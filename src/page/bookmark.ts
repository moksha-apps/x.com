import type { Command } from "@moksha/page";
import { type Call, pick } from "./area.ts";
import { covered, currentList, focal, locate, seen } from "./dom.ts";
import { begin, settled } from "./evidence.ts";
import { account } from "./identity.ts";

const ACTION = '[data-engagement-action="bookmark"]';

/** The posts that an element names in its own attributes, by their number or by their address. */
function named(element: Element): string[] {
  return [...element.attributes].flatMap(({ value }) => /^\d{15,20}$/.exec(value)?.[0] ?? /\/status\/(\d{1,20})(?:[/?#]|$)/.exec(value)?.[1] ?? []);
}

/**
 * X's button that adds post `id` to the bookmarks, on that post's own page. The button, or the element right around
 * it, has to say all of it by itself: that it is about bookmarks, about this post and no other, and that the post is
 * not bookmarked yet. Null when any of that is missing, said twice in different ways, or out of a person's reach.
 */
export function adding(doc: Document, id: string): HTMLButtonElement | null {
  if (currentList(doc) !== `post:${id}`) return null;
  const article = focal(doc, id);
  const marked = [...(article?.querySelectorAll(ACTION) ?? [])];
  const holder = marked[0];
  if (!holder || marked.length > 1 || holder.closest("article") !== article) return null;
  const inner = holder.querySelectorAll("button");
  const button = holder instanceof HTMLButtonElement ? holder : inner.length === 1 && inner[0]!.parentElement === holder ? inner[0]! : null;
  if (!button) return null;
  const parts = new Set([holder, button]);
  const posts = new Set([...parts].flatMap(named));
  if (posts.size !== 1 || !posts.has(id)) return null;
  const states = [...parts].map(part => part.getAttribute("aria-pressed")).filter(state => state !== null);
  if (!states.length || states.some(state => state !== "false")) return null;
  if (button.disabled || [...parts].some(part => part.getAttribute("aria-disabled") === "true")) return null;
  return seen(button) && !covered(button) ? button : null;
}

/**
 * Adds one bookmark with one press. Whose page it is, the post, the action and its state are looked at again right
 * before the press, in the same step. There is no command that takes a bookmark away.
 */
export const addBookmark: Command<Call & { owner: string; id: string }> = ({ document }, args) => {
  const button = adding(document, args.id);
  if (!button) throw new Error("X's button doesn't say that it adds this post");
  return {
    steps: [{ op: "click", target: locate(document, "bookmark", button), timeoutMs: 1_000 }],
    guard: (element: Element | null) => {
      if (!element || account(document) !== args.owner || element !== button || adding(document, args.id) !== element) return false;
      begin({ ...pick(args), names: args.id, by: ["/BookmarkAdd", "/CreateBookmark"], proof: data => data?.tweet_bookmark_put === "Done" });
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
  };
};
