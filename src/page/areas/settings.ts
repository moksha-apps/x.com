import type { PageRuntime } from "@moksha/page";
import { type Area } from "../area.ts";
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

/** The switches and choices of X's own settings. */
export const settings: Area = {
  look,
};
