import type { Command } from "@moksha/page";
import { aim, pick, type Area, type Call, type Json } from "../area.ts";
import { control, covered, locate, pressed, seen } from "../dom.ts";
import { begin, settled } from "../evidence.ts";
import { account } from "../identity.ts";

interface Repost extends Call {
  owner: string;
  id: string;
  on: boolean;
  menu: string;
}

interface Menu {
  doc: Document;
  url: string;
  button: HTMLButtonElement;
  label: string;
  choice: Repost;
  opened: number;
}

const MENU = '[role="menu"]';
const ITEM = '[role="menuitem"]';
const CREATE = "/CreateRetweet";
const UNDO = ["/retweetButtonUnretweetMutation", "/DeleteRetweet"];
let pending: Menu | null = null;

function same(doc: Document, args: Repost, choice: Repost): boolean {
  return doc.location.origin === "https://x.com" && account(doc) === choice.owner && args.owner === choice.owner &&
    typeof choice.id === "string" && /^[1-9]\d{0,19}$/.test(choice.id) && args.id === choice.id &&
    typeof choice.on === "boolean" && args.on === choice.on && typeof choice.menu === "string" &&
    /^[a-f0-9-]{36}$/.test(choice.menu) && args.menu === choice.menu;
}

/** A Repost button opens a menu. Never treat an unmarked button as a menu trigger. */
function trigger(doc: Document, choice: Repost): HTMLButtonElement | null {
  const button = control(doc, choice.id, "retweet");
  if (!button?.id || button.getAttribute("aria-haspopup") !== "menu" || pressed(button) !== !choice.on) return null;
  return doc.getElementById(button.id) === button ? button : null;
}

/** Only an item in the newly opened menu labelled by the very same post button can confirm a repost. */
function option(doc: Document, menu: Menu): Element | null {
  const { button, choice, label } = menu;
  const elapsed = Date.now() - menu.opened;
  if (menu.doc !== doc || doc.location.href !== menu.url || elapsed < 0 || elapsed > 12_000 ||
      !same(doc, choice, choice) || button.id !== label || trigger(doc, choice) !== button ||
      button.getAttribute("aria-expanded") === "false") return null;
  const visible = [...doc.querySelectorAll(MENU)].filter(seen);
  const popup = visible[0];
  if (!popup || visible.length !== 1 || popup.getAttribute("aria-labelledby") !== label) return null;
  if (button.hasAttribute("aria-controls") && button.getAttribute("aria-controls") !== popup.id) return null;
  const title = choice.on ? "Repost" : "Undo repost";
  const items = [...popup.querySelectorAll(ITEM)].filter(item =>
    item.closest(MENU) === popup && item.textContent?.trim() === title && seen(item));
  const item = items[0];
  if (items.length !== 1 || !item || item.closest('a, :disabled, [aria-disabled="true"]') || covered(item)) return null;
  const marker = item.getAttribute("data-testid");
  if (marker && marker !== (choice.on ? "retweetConfirm" : "unretweetConfirm")) return null;
  return item;
}

/** This first step only opens a menu. If X changes it, no write has been submitted. */
const openRepostMenu: Command<Repost> = ({ document: doc }, args) => {
  const choice = { ...args };
  const { kind, name } = aim(args.target);
  if (!same(doc, args, choice) || kind !== "repostMenu" || name !== choice.menu) throw new Error("The account or post changed");
  const button = trigger(doc, choice);
  if (!button) throw new Error("The repost menu is unavailable");
  const url = doc.location.href;
  const label = button.id;
  let used = false;
  return {
    steps: [{ op: "click", target: locate(doc, "retweet", button), timeoutMs: 1_000 }],
    guard(element: Element | null) {
      if (used || element !== button || doc.location.href !== url || !same(doc, args, choice) ||
          button.id !== label || trigger(doc, choice) !== button || button.getAttribute("aria-expanded") === "true" ||
          covered(button) || [...doc.querySelectorAll(MENU)].some(seen)) return false;
      used = true;
      pending = { doc, url, button, label, choice, opened: Date.now() };
      // Do not hold an abandoned post and its images after the command deadline.
      const key = choice.menu;
      setTimeout(() => { if (pending?.choice.menu === key) pending = null; }, 12_000);
      return true;
    },
    until: () => !!pending && pending.choice === choice && !!option(doc, pending),
    deadlineMs: 4_000,
  };
};

function tweet(result: Json | undefined): Json | undefined {
  return result?.__typename === "TweetWithVisibilityResults" ? result.tweet : result;
}

/** A newly created repost has a new ID. The nested source, or the returned source on undo, must match the original. */
function returned(data: Json | undefined, { on, id, owner }: Repost): boolean {
  const result = tweet(on ? data?.create_retweet?.retweet_results?.result : data?.unretweet?.source_tweet_results?.result);
  if (!result || typeof result.rest_id !== "string" || !/^[1-9]\d{0,19}$/.test(result.rest_id)) return false;
  if (!on) return result.rest_id === id && result.perspective?.retweeted !== true && result.legacy?.retweeted !== true;
  if (result.rest_id === id) return false;
  const author = result.core?.user_results?.result?.rest_id;
  if (author !== undefined && author !== owner) return false;
  const sources = [tweet(result.legacy?.retweeted_status_results?.result), tweet(result.legacy?.retweeted_status_result?.result)];
  const ids = [result.legacy?.retweeted_status_id_str, ...sources.map(source => source?.rest_id)].filter(value => value !== undefined);
  return ids.length > 0 && ids.every(value => value === id) && sources.every(source => source?.perspective?.retweeted !== false);
}

const repostFromMenu: Command<Repost> = ({ document: doc }, args) => {
  const menu = pending;
  const valid = () => menu && pending === menu && same(doc, args, menu.choice) && args.target === "retweet " + menu.choice.id;
  if (!menu || !valid()) throw new Error("The repost menu changed");
  const item = option(doc, menu);
  if (!item) throw new Error("The repost option is unavailable");
  const { choice } = menu;
  const target = { css: '[role="menu"] [role="menuitem"]', text: choice.on ? "Repost" : "Undo repost", exact: true };
  return {
    steps: [{ op: "click", target, timeoutMs: 1_000 }],
    guard(element: Element | null) {
      if (!valid() || element !== item || option(doc, menu) !== item) return false;
      pending = null;
      begin({ ...pick(args), names: choice.id, by: choice.on ? CREATE : UNDO, proof: data => returned(data, choice) });
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
  };
};

export const repost: Area = {
  writes: [CREATE, ...UNDO],
  commands: { openRepostMenu, repostFromMenu },
  views: { repostMenu: (doc, key) => pending?.choice.menu === key && option(doc, pending) ? 1 : 0 },
  forget: () => { pending = null; },
};
