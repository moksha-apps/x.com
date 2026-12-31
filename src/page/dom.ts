import { areas } from "./areas/index.ts";
import { list } from "./store.ts";

/** The website's own page for a post: the one status link an article holds outside a quoted post, whose box is itself a link. An edited post links its history instead. */
function own(article: Element): string {
  for (const link of article.querySelectorAll<HTMLAnchorElement>('a[href*="/status/"]')) {
    if (link.closest("article") !== article || link.closest('[role="link"]')) continue;
    const id = /^\/\w+\/status\/(\d{1,20})(?:\/history)?$/.exec(link.getAttribute("href") ?? "")?.[1];
    if (id) return id;
  }
  return "";
}

const outer = (article: Element) => !article.parentElement?.closest("article");

const sized = (element: Element) => element.getBoundingClientRect().height > 0;

/** X gives a button that it leaves out, or no longer uses, no size. */
export const hasSize = (button: Element) => { const { width, height } = button.getBoundingClientRect(); return width > 0 && height > 0; };

/** Drawn where a person can see it: with a size, and in no part that X hides or has switched off. */
export function seen(element: Element): boolean {
  if (!hasSize(element) || element.closest('[hidden], [aria-hidden="true"], [inert]')) return false;
  return element.checkVisibility?.({ visibilityProperty: true, opacityProperty: true }) ?? true;
}

/** Every post an article links to outside a quoted one. More than one leaves open which of them the article is. */
function claims(article: Element): Set<string> {
  const ids = new Set<string>();
  for (const link of article.querySelectorAll<HTMLAnchorElement>('a[href*="/status/"]')) {
    if (link.closest("article") !== article || link.closest('[role="link"]')) continue;
    const id = /\/status\/(\d{1,20})(?:[/?#]|$)/.exec(link.getAttribute("href") ?? "")?.[1];
    if (id) ids.add(id);
  }
  return ids;
}

/** The one article a person can see for post `id`. Null when there is none, when there are two, or when it could be another post. */
export function focal(doc: Document, id: string): Element | null {
  const page = [...doc.querySelectorAll("main")].at(-1);
  const found = [...doc.querySelectorAll("article")].filter(article => {
    const main = article.closest("main");
    return (!main || main === page) && outer(article) && seen(article) && claims(article).has(id);
  });
  return found.length === 1 && claims(found[0]!).size === 1 && own(found[0]!) === id ? found[0]! : null;
}

/** Each post on the page. After a load X can leave a dead copy of its page before the live one, and only the last one counts, also while it is still empty. */
export function articles(doc: Document): Map<string, Element> {
  const found = new Map<string, Element>();
  const page = [...doc.querySelectorAll("main")].at(-1);
  for (const article of doc.querySelectorAll("article")) {
    const main = article.closest("main");
    if (main && main !== page) continue;
    const id = outer(article) ? own(article) : "";
    const first = found.get(id);
    if (id && (!first || (first.closest("main") !== main || !sized(first)) && sized(article))) found.set(id, article);
  }
  return found;
}

const CONTROL = '[data-engagement-action="';

/** Bind a marked button to the one visible article with exactly this permalink. */
export function control(doc: Document, id: string, action: string): HTMLButtonElement | null {
  if (!/^[1-9]\d{0,19}$/.test(id)) return null;
  const article = focal(doc, id);
  if (!article) return null;
  const holders = [...article.querySelectorAll(`${CONTROL}${action}"]`)].filter(node =>
    node.closest("article") === article && !node.closest('[role="link"]'));
  if (holders.length !== 1) return null;
  const holder = holders[0]!;
  const inner = holder instanceof HTMLButtonElement ? [holder] : [...holder.querySelectorAll("button")];
  const button = inner[0];
  if (!button || inner.length !== 1 || button.ownerDocument !== doc || !button.isConnected || !seen(button) ||
      button.closest("article") !== article || button.closest(':disabled,[aria-disabled="true"],[role="link"]') ||
      button.closest("[data-engagement-action]") !== holder || holder !== button && button.parentElement !== holder) return null;
  return button;
}

/** The middle of `element` is on screen but under one of X's bars, so a click would not reach it. */
export function covered(element: Element): boolean {
  const { left, top, width, height } = element.getBoundingClientRect();
  // X leaves out a button by giving it no size.
  if (!width || !height) return false;
  const hit = element.ownerDocument.elementFromPoint(left + width / 2, top + height / 2);
  return !!hit && !element.contains(hit);
}

/** The button over the top of Home's list that lets in the posts X has read since. */
export const waitingButton = (doc: Document) => [...doc.querySelectorAll("main button")].find(button =>
  /^Show [\d,.KM]+ posts?$/.test(button.textContent?.trim() ?? "") && !button.closest("article, li"));

/** A locator for a button that is known by its words. */
export function byText(doc: Document, css: string, button: Element) {
  const text = button.textContent?.trim() ?? "";
  return { css, text, exact: true, nth: [...doc.querySelectorAll(css)].filter(other => other.textContent?.trim() === text).indexOf(button) };
}

const REACH = '[data-engagement-action="like"], [data-engagement-action="retweet"], [data-engagement-action="bookmark"], button[aria-label="More"]';

/** Whether post `id` is drawn and every button of it can be clicked, after a scroll at most. */
export function reachable(doc: Document, id: string): boolean {
  const article = articles(doc).get(id);
  return !!article && sized(article) && ![...article.querySelectorAll(REACH)].some(button => button.closest("article") === article && covered(button));
}

/** How far down the page post `id` has to be for all its buttons to be clear of X's bars. */
export function clearing(doc: Document, id: string): number | null {
  const y = offsetOf(doc, id);
  const article = articles(doc).get(id);
  const height = doc.defaultView?.innerHeight ?? 0;
  if (y === null) return null;
  // The menu is near the top of a post and the other buttons near its end.
  const free = (at: number) => at < 0 || at > height || (at > 110 && at < height - 70);
  const foot = article ? article.getBoundingClientRect().height - 30 : 0;
  return Math.max(0, y - ([200, 120, -60].find(top => free(top + 20) && free(top + foot)) ?? 200));
}

/** A locator for a button already found, valid while the page keeps the same articles. */
export function locate(doc: Document, action: string, button: Element) {
  const css = `article ${CONTROL}${action}"]${button.matches("[data-engagement-action]") ? "" : " button"}`;
  return { css, nth: [...doc.querySelectorAll(css)].indexOf(button) };
}

export const pressed = (button: Element) => {
  const own = button.getAttribute("aria-pressed");
  const wrapper = button.closest("[data-engagement-action]")?.getAttribute("aria-pressed");
  if (own != null && wrapper != null && own !== wrapper) return null;
  const value = own ?? wrapper;
  return value === "true" ? true : value === "false" ? false : null;
};

/** Replies in another order than X's own are a list of their own. Its name ends in how X calls that order. */
export function sorted(order: string | null): string {
  const name = order?.toLowerCase() ?? "";
  return name === "recency" || name === "likes" ? `:${name}` : "";
}

/** X draws the words of a tab twice, once unseen to hold the width of the bold ones. */
function words(tab: Element): string {
  const copy = tab.cloneNode(true) as Element;
  for (const unseen of copy.querySelectorAll('[aria-hidden="true"]')) unseen.remove();
  return copy.textContent?.trim() ?? "";
}

/** After a page is loaded anew, X can leave a dead copy of it before the live one. So the last match is the one to press. */
export const live = (css: string) => ({ css, nth: -1 });

/** Home's tabs by the list each one shows. X marks only its own two, so a pinned topic or list goes by the words on its tab. */
export function homeTabs(doc: Document): Map<string, Element> {
  const found = new Map<string, Element>();
  for (const tab of [...doc.querySelectorAll('[role="tab"][data-pinned-timeline]')].at(-1)?.closest('[role="tablist"]')?.querySelectorAll('[role="tab"]') ?? []) {
    const key = `home:${tab.getAttribute("data-pinned-timeline") || `pin:${words(tab)}`}`;
    if (!found.has(key)) found.set(key, tab);
  }
  return found;
}

/** The list the hidden page shows now. */
export function currentList(doc: Document): string {
  const path = doc.location.pathname;
  if (path === "/home") return [...homeTabs(doc)].find(([, tab]) => tab.getAttribute("aria-selected") === "true")?.[0] ?? "";
  if ((path === "/i/history" && !doc.location.search.includes("search=true")) || path === "/i/bookmarks") return "bookmarks";
  if (path === "/i/history/likes") return "likes";
  const post = /^\/\w+\/status\/(\d{1,20})$/.exec(path)?.[1];
  if (post) return `post:${post}${sorted(new URLSearchParams(doc.location.search).get("sort_replies"))}`;
  for (const area of areas) {
    const key = area.place?.(path, doc);
    if (key) return key;
  }
  return "";
}

const offsets = new Map<string, Map<string, number>>();

/** Remembers how far down each rendered post sits, because the website removes posts it scrolls past. */
export function noteOffsets(doc: Document) {
  const key = currentList(doc);
  const view = doc.defaultView;
  if (!key || !view) return;
  let known = offsets.get(key);
  if (!known) {
    if (offsets.size >= 12) offsets.delete(offsets.keys().next().value!);
    offsets.set(key, known = new Map());
  }
  for (const [id, article] of articles(doc)) known.set(id, Math.round(article.getBoundingClientRect().top + view.scrollY));
}

/** Whether X has drawn post `id` in the open list since its posts last moved. */
export const drawn = (doc: Document, id: string) => { noteOffsets(doc); return !!offsets.get(currentList(doc))?.has(id); };

export const forgetOffsets = (doc: Document) => { offsets.delete(currentList(doc)); };

const ROW = 420;

/** Where post `id` should be: where it was seen, or judged from its nearest known neighbour. */
export function offsetOf(doc: Document, id: string): number | null {
  noteOffsets(doc);
  const key = currentList(doc);
  const known = offsets.get(key);
  if (!known) return null;
  const exact = known.get(id);
  if (exact !== undefined) return exact;
  const order = list(key)?.order ?? [];
  const at = order.indexOf(id);
  if (at < 0) return null;
  for (let away = 1; away < order.length; away++) {
    const before = known.get(order[at - away] ?? "");
    if (before !== undefined) return before + away * ROW;
    const after = known.get(order[at + away] ?? "");
    if (after !== undefined) return Math.max(0, after - away * ROW);
  }
  return null;
}

/**
 * Whether the open list does not hold post `id`, not even among the posts X holds back: it has no place for it, or the
 * place it should have is on screen without it. X reads its list anew after a load, while the app keeps the older rows.
 */
export function absent(doc: Document, id: string): boolean {
  const drawn = articles(doc);
  if (!drawn.size || drawn.has(id) || waitingButton(doc) || !currentList(doc)) return false;
  const y = offsetOf(doc, id);
  const view = doc.defaultView;
  return y === null || !!view && y >= view.scrollY && y + ROW <= view.scrollY + view.innerHeight;
}
