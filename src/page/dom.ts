import { areas } from "./areas/index.ts";
import { list } from "./store.ts";

/** The website's own page for a post: the one status link an article holds outside a quoted post. */
function own(article: Element): string {
  for (const link of article.querySelectorAll<HTMLAnchorElement>('a[href*="/status/"]')) {
    if (link.closest("article") !== article) continue;
    const id = /^\/\w+\/status\/(\d{1,20})$/.exec(link.getAttribute("href") ?? "")?.[1];
    if (id) return id;
  }
  return "";
}

const outer = (article: Element) => !article.parentElement?.closest("article");

export function articles(doc: Document): Map<string, Element> {
  const found = new Map<string, Element>();
  for (const article of doc.querySelectorAll("article")) {
    const id = outer(article) ? own(article) : "";
    if (id && !found.has(id)) found.set(id, article);
  }
  return found;
}

const CONTROL = '[data-engagement-action="';

/** The button for `action` in the article of post `id`, never one of a quoted post. */
export function control(doc: Document, id: string, action: string): HTMLButtonElement | null {
  const article = articles(doc).get(id);
  if (!article) return null;
  const holders = [...article.querySelectorAll(`${CONTROL}${action}"]`)].filter(node => node.closest("article") === article);
  if (holders.length !== 1) return null;
  const holder = holders[0]!;
  return holder instanceof HTMLButtonElement ? holder : holder.querySelector("button");
}

/** A locator for a button already found, valid while the page keeps the same articles. */
export function locate(doc: Document, action: string, button: Element) {
  const css = `article ${CONTROL}${action}"]${button.matches("[data-engagement-action]") ? "" : " button"}`;
  return { css, nth: [...doc.querySelectorAll(css)].indexOf(button) };
}

export const pressed = (button: Element) => {
  const value = button.getAttribute("aria-pressed") ?? button.closest("[aria-pressed]")?.getAttribute("aria-pressed");
  return value === "true" ? true : value === "false" ? false : null;
};

/** The list the hidden page shows now. */
export function currentList(doc: Document): string {
  const path = doc.location.pathname;
  if (path === "/home") {
    const tab = doc.querySelector('[role="tab"][data-pinned-timeline][aria-selected="true"]')?.getAttribute("data-pinned-timeline");
    return tab ? `home:${tab}` : "";
  }
  if ((path === "/i/history" && !doc.location.search.includes("search=true")) || path === "/i/bookmarks") return "bookmarks";
  if (path === "/i/history/likes") return "likes";
  const post = /^\/\w+\/status\/(\d{1,20})$/.exec(path)?.[1];
  if (post) return `post:${post}`;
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
