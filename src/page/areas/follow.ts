import type { Command } from "@moksha/page";
import { pick, type Area, type Call } from "../area.ts";
import { covered, seen } from "../dom.ts";
import { begin, settled } from "../evidence.ts";
import { holder } from "../holders.ts";
import { account } from "../identity.ts";
import { source } from "../source.ts";

interface Follow extends Call {
  owner: string;
  id: string;
  handle: string;
  on: boolean;
}

const BUTTONS = "main button[aria-label]";
const DIALOG = '[role="dialog"], [role="alertdialog"]';
const CONFIRM = '[role="dialog"] button, [role="alertdialog"] button';
const CREATE = "/1.1/friendships/create.json";
const DESTROY = "/1.1/friendships/destroy.json";

function matches(doc: Document, id: string, handle: string): boolean {
  return doc.location.origin === "https://x.com" && typeof id === "string" && /^[1-9]\d{0,19}$/.test(id) &&
    typeof handle === "string" && /^\w{1,15}$/.test(handle) && holder(handle)?.id === id;
}

/** Match the button's rendered person, relationship and operation independently of its position in a list. */
function control(doc: Document, id: string, handle: string) {
  if (!matches(doc, id, handle)) return null;
  const name = handle.toLowerCase();
  const main = [...doc.querySelectorAll("main")].at(-1);
  if (!main) return null;
  let found: { button: HTMLButtonElement; following: boolean } | null = null;
  for (const button of main.querySelectorAll<HTMLButtonElement>("button[aria-label]")) {
    const label = button.getAttribute("aria-label")?.toLowerCase();
    const following = label === "unfollow @" + name;
    if (!following && label !== "follow @" + name && label !== "follow back @" + name) continue;
    if (!button.isConnected || !seen(button) || button.closest(DIALOG + ', article, [role="article"], aside, [role="link"]')) continue;
    if (found || button.closest(':disabled, [aria-disabled="true"]')) return null;
    const person = source(button, props => props.user?.rest_id ? props.user : null);
    const relation = person?.relationship_perspectives;
    if (person?.rest_id !== id || typeof person.core?.screen_name !== "string" || person.core.screen_name.toLowerCase() !== name ||
        person.privacy?.protected !== false || person.follow_request_sent === true || relation?.following !== following ||
        relation.blocking === true || relation.blocked_by === true) return null;
    const marker = button.getAttribute("data-testid");
    if (marker && marker !== id + (following ? "-unfollow" : "-follow")) return null;
    const title = button.textContent?.trim();
    if (!marker && !(following ? title === "Following" || title === "Unfollow" : title === "Follow" || title === "Follow back")) return null;
    found = { button, following };
  }
  return found;
}

/** The dialog must ask about this exact handle. A generic affirmative button cannot identify the person. */
function confirm(doc: Document, choice: Follow): Element | null {
  const dialogs = [...doc.querySelectorAll(DIALOG)].filter(seen);
  const dialog = dialogs[0];
  if (!dialog || dialogs.length !== 1) return null;
  const titles = [...dialog.querySelectorAll('h1, h2, [role="heading"], [data-testid="confirmationSheetTitle"]')].filter(seen);
  if (titles.length !== 1 || titles[0]?.textContent?.trim().toLowerCase() !== "unfollow @" + choice.handle.toLowerCase() + "?") return null;
  const buttons = [...dialog.querySelectorAll("button")].filter(button => seen(button) && button.textContent?.trim() === "Unfollow");
  const button = buttons[0];
  if (!button || buttons.length !== 1 || button.closest(DIALOG) !== dialog || covered(button) ||
      button.closest(':disabled, [aria-disabled="true"], a')) return null;
  const id = source(button, props => props.user?.rest_id);
  const marker = button.getAttribute("data-testid");
  if (id != null && id !== choice.id || marker && marker !== "confirmationSheetConfirm") return null;
  return button;
}

const followPerson: Command<Follow> = ({ document: doc }, args) => {
  const choice = { ...args };
  const { id, on, handle, owner } = choice;
  const url = doc.location.href;
  const valid = () => typeof on === "boolean" && args.on === on && args.id === id && args.handle === handle &&
    args.owner === owner && owner !== id && args.target === "follow " + id && doc.location.href === url &&
    account(doc) === owner && matches(doc, id, handle);
  if (!valid()) throw new Error("The account or person changed");
  const current = control(doc, id, handle);
  if (!current) throw new Error("The follow button is unavailable");
  if (current.following === on) return { satisfied: true };
  const button = current.button;
  const nth = [...doc.querySelectorAll(BUTTONS)].indexOf(button);
  let pressed = false;
  let confirmed = false;
  return {
    steps: [
      { op: "click", target: { css: BUTTONS, nth }, timeoutMs: 1_000 },
      ...(on ? [] : [{ op: "click", target: { css: CONFIRM, text: "Unfollow", exact: true }, timeoutMs: 5_000 }]),
    ],
    guard(element: Element | null, completed: number) {
      if (!element || !valid()) return false;
      if (completed === 0) {
        const now = control(doc, id, handle);
        if (pressed || !now || now.button !== button || element !== button || now.following === on ||
            covered(button) || [...doc.querySelectorAll(DIALOG)].some(seen)) return false;
        pressed = true;
        // A site can commit at the first click, even if a confirmation is normally shown.
        begin({
          ...pick(choice), by: on ? CREATE : DESTROY,
          names: sent => sent.user_id === id && (sent.screen_name === undefined ||
            typeof sent.screen_name === "string" && sent.screen_name.toLowerCase() === handle.toLowerCase()),
          proof: (_, __, reply) => reply?.id_str === id && reply.following === on && reply.follow_request_sent !== true &&
            (reply.screen_name === undefined || typeof reply.screen_name === "string" && reply.screen_name.toLowerCase() === handle.toLowerCase()),
        });
        return true;
      }
      if (on || completed !== 1 || !pressed || confirmed || settled(choice.submissionId) || !button.isConnected ||
          source(button, props => props.user?.rest_id) !== id || confirm(doc, choice) !== element) return false;
      confirmed = true;
      return true;
    },
    until: () => settled(choice.submissionId),
    deadlineMs: 14_000,
  };
};

export const follow: Area = {
  writes: [CREATE, DESTROY],
  commands: { followPerson },
  views: {
    followButton: (doc, name) => {
      const [id, handle, other] = name.split("/");
      if (!id || !handle || other !== undefined || account(doc) === id) return 0;
      const found = control(doc, id, handle);
      return !found ? 0 : found.following ? 2 : 1;
    },
  },
};
