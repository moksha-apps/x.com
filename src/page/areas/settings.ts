import type { Command, PageRuntime, Step } from "@moksha/page";
import { pick, type Area, type Call, type Json } from "../area.ts";
import { approach } from "../dom.ts";
import { begin, settled } from "../evidence.ts";
import { answerButton, SLOW } from "./people.ts";
import { info } from "../store.ts";

/**
 * X's settings pages that are read. Pages that protect the account or show what identifies its owner are not here, and
 * the reader sees those on X itself.
 */
const READ = new RegExp("^/settings/(?:audience_and_tagging|tagging|your_tweets|location|content_you_see|contacts|contacts_dashboard|about_your_account"
  + "|account/(?:personalization|automation)|ads_preferences|off_twitter_activity|data_sharing_with_business_partners|location_information|grok_settings"
  + "|notifications(?:/filters|/advanced_filters|/preferences)?|push_notifications|email_notifications|notifications/(?:push|email)_notifications"
  + "|direct_messages|explore|explore/location|spaces|languages|sports|accessibility)$");
const CONTROLS = 'main input[type="checkbox"], main input[type="radio"], main [role="switch"]:not(input), main [role="radio"]:not(input), main [role="checkbox"]:not(input)';
const MOST = 80;

const tidy = (text: string | null | undefined, max: number) => (text ?? "").replace(/\s+/g, " ").trim().slice(0, max);

/** The first words inside an element, which name it. What explains it stands after them. */
function first(element: Element | null | undefined): string {
  if (!element) return "";
  const texts = element.ownerDocument.createTreeWalker(element, NodeFilter.SHOW_TEXT);
  while (texts.nextNode()) if (tidy(texts.currentNode.textContent, 1)) return tidy(texts.currentNode.parentElement?.textContent, 160);
  return "";
}

const name = (control: Element) =>
  first(control.ownerDocument.getElementById(control.getAttribute("aria-labelledby")?.split(" ")[0] ?? "")) || tidy(control.getAttribute("aria-label"), 160)
  || first(control.closest("label")) || first((control as HTMLInputElement).labels?.[0]);

interface Choice {
  element: Element;
  id: string;
  label: string;
  /** The words above it on the page. */
  head: string;
  radio: boolean;
  on: boolean;
  shut: boolean;
}

/** Every switch and choice on the page, in order. Two with the same name are told apart by the words above them, then by their order. */
function choices(doc: Document): Choice[] {
  const page = [...doc.querySelectorAll("main")].at(-1);
  const seen = new Map<string, number>();
  let head = "";
  return [...page?.querySelectorAll(`h2, h3, [role="heading"], ${CONTROLS}`) ?? []].flatMap(element => {
    if (!element.matches(CONTROLS)) { head = tidy(element.textContent, 80); return []; }
    const label = name(element);
    // One that does not say whether it is on is left out. Guessing "off" could change it the wrong way.
    if (!label || !(element instanceof HTMLInputElement) && !["true", "false"].includes(element.getAttribute("aria-checked") ?? "")) return [];
    const input = element instanceof HTMLInputElement ? element : null;
    const radio = input ? input.type === "radio" : element.getAttribute("role") === "radio";
    // It is part of a name that can be no longer than 256.
    const key = `${head}|${label.slice(0, 90)}`;
    const at = seen.get(key) ?? 0;
    seen.set(key, at + 1);
    return [{
      element, id: at ? `${key}|${at}` : key, label, head, radio,
      on: input ? input.checked : element.getAttribute("aria-checked") === "true",
      shut: input ? input.disabled : element.getAttribute("aria-disabled") === "true",
    }];
  }).slice(0, MOST);
}

/** Rows that lead to another settings page. [read] says whether that one is read here too. */
function doors(doc: Document) {
  const page = [...doc.querySelectorAll("main")].at(-1);
  const here = doc.location.pathname;
  return [...page?.querySelectorAll<HTMLAnchorElement>('a[href^="/settings/"]') ?? []].flatMap(link => {
    const to = link.getAttribute("href")!.split(/[?#]/)[0]!;
    const label = first(link);
    if (!label || to === here || link.closest('nav, [role="tablist"]')) return [];
    const detail = tidy(link.textContent, 300).slice(label.length).trim();
    return [{ label, detail, to, read: READ.test(to) }];
  }).slice(0, 30);
}

function look({ document: doc }: PageRuntime) {
  const path = doc.location.pathname;
  if (!READ.test(path)) return;
  const rows = choices(doc).map(({ element: _, ...choice }) => choice);
  const links = doors(doc);
  if (rows.length || links.length) info(`choices:${path}`, { rows, links });
}

const wanted = (doc: Document, id: string) => READ.test(doc.location.pathname) ? choices(doc).find(choice => choice.id === id) : undefined;

/** The requests X makes from these pages. The first one answers with every setting it holds. */
const SAVES = ["/1.1/account/settings.json", "/1.1/account/personalization/p13n_preferences.json", "/1.1/mutes/advanced_filters.json",
  "/1.1/notifications/settings/save.json", "/1.1/users/email_notification_settings/update.json", "/2/guide/set_explore_settings.json"];

/** [answer] is the button of the question X asks first, when it does. */
const setChoice: Command<Call & { id: string; on: boolean; answer?: string }> = ({ document }, args) => {
  const found = wanted(document, args.id);
  if (!found) throw new Error("The setting is not on the page");
  if (found.on === args.on) return { satisfied: true };
  if (found.shut || found.radio && !args.on) throw new Error("The setting cannot change");
  const before = approach(found.element);
  let sent: Record<string, unknown> = {};
  return {
    steps: [...before, { op: "click", target: { css: CONTROLS, nth: [...document.querySelectorAll(CONTROLS)].indexOf(found.element) } },
      ...(args.answer ? [{ op: "click" as const, target: answerButton(args.answer), timeoutMs: SLOW }] : [])],
    guard: (element: Element | null, done: number) => {
      const completed = done - before.length;
      if (completed < 0) return true;
      const now = wanted(document, args.id);
      if (!element || !now || completed === 0 && (element !== now.element || now.on === args.on)) return false;
      if (completed === (args.answer ? 1 : 0)) begin({
        ...pick(args), by: SAVES,
        names: variables => { sent = variables; return true; },
        // X answers with the settings as they are now. One that it was sent has to be among them as it was sent.
        proof: (_, __, reply: Json) => !!reply && typeof reply === "object" && Object.entries(sent).every(([key, value]) => !(key in reply) || String(reply[key]) === String(value)),
      });
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 9_000,
  };
};

const WORDS = "/settings/muted_keywords";
const WORD = 'main input[name="keyword"]';

/** Fills X's form for a word to mute and saves it. [picks] are the switches and choices of the form that have to be on or off, by X's words on them. */
const muteWord: Command<Call & { word: string; picks: { label: string; on: boolean }[] }> = ({ document }, args) => {
  const field = document.querySelector<HTMLInputElement>(WORD);
  if (document.location.pathname !== "/settings/add_muted_keyword" || !field) throw new Error("The form is not open");
  const find = (label: string) => choices(document).find(choice => new RegExp(`^${label}$`, "i").test(choice.label));
  const all = [...document.querySelectorAll(CONTROLS)];
  const steps: Step[] = [{ op: "fill", target: { css: WORD }, value: args.word }];
  for (const { label, on } of args.picks) {
    const found = find(label);
    if (!found) throw new Error("The form has changed");
    if (found.on !== on) steps.push({ op: "click", target: { css: CONTROLS, nth: all.indexOf(found.element) } });
  }
  steps.push({ op: "click", target: { css: "main button", text: "Save", exact: true }, timeoutMs: 2_000 });
  return {
    steps,
    guard: (element: Element | null, completed: number) => {
      if (!element) return false;
      if (completed < steps.length - 1) return true;
      if (field.value !== args.word || args.picks.some(({ label, on }) => find(label)?.on !== on)) return false;
      begin({ ...pick(args), by: "/1.1/mutes/keywords/create.json", names: sent => sent.keyword === args.word, proof: (_, __, reply: Json) => !!reply && !reply.errors });
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
  };
};

/** The button beside one muted word that takes it off the list. */
function wordButton(doc: Document, id: string): Element | null {
  if (doc.location.pathname !== WORDS) return null;
  const link = doc.querySelector(`main a[href="${WORDS}/${id}"]`);
  return link?.querySelector("button") ?? link?.parentElement?.querySelector("button") ?? null;
}

const unmuteWord: Command<Call & { id: string }> = ({ document }, args) => {
  if (!/^\d{1,20}$/.test(args.id)) throw new Error("No such word");
  const button = wordButton(document, args.id);
  if (!button) throw new Error("The word is not on the page");
  const steps: Step[] = [...approach(button), { op: "click", target: { css: "main button", nth: [...document.querySelectorAll("main button")].indexOf(button as HTMLButtonElement) } }];
  return {
    steps,
    guard: (element: Element | null, completed: number) => {
      if (completed < steps.length - 1) return true;
      if (!element || element !== wordButton(document, args.id)) return false;
      begin({ ...pick(args), by: "/1.1/mutes/keywords/destroy.json", names: sent => String(sent.ids ?? sent.id) === args.id, proof: (_, __, reply: Json) => !!reply && !reply.errors });
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 9_000,
  };
};

/** The switches and choices of X's own settings. */
export const settings: Area = {
  writes: [...SAVES, "/1.1/mutes/keywords/create.json", "/1.1/mutes/keywords/destroy.json"].map(path => path.slice(path.indexOf("/", 1))),
  views: {
    // The name is the address of the page and then the choice.
    choice: (doc, target) => {
      const [path = "", ...rest] = target.split(" ");
      const found = doc.location.pathname === path ? wanted(doc, rest.join(" ")) : undefined;
      return found ? (found.on ? 2 : 1) : 0;
    },
    /** X's form for a word to mute is ready to be filled in. */
    wordform: doc => Number(!!doc.querySelector(WORD) && choices(doc).length > 0),
    word: (doc, id) => Number(!!wordButton(doc, id)),
  },
  commands: { setChoice, muteWord, unmuteWord },
  look,
};
