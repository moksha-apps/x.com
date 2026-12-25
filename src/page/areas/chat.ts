import type { Command, PageRuntime, Step } from "@moksha/page";
import { readBatch } from "@moksha/page";
import { aim, type Area, type Call, type Json } from "../area.ts";
import { viewer } from "../identity.ts";
import { https, string } from "../post.ts";
import { images } from "../network.ts";
import { setMessages } from "../self.ts";
import { source } from "../source.ts";
import { bytes, info, RECORD_MAX } from "../store.ts";

/*
 * Chat's messages are decrypted by X's own page and are nowhere else, so this part reads only what X draws. X draws all of
 * Chat inside an open shadow root, and only the rows near the ones in view. What was drawn before stays here in memory,
 * until another conversation is opened or Chat is left.
 */

const SLOW = 8_000;
const id = (name: string) => `[data-testid="${name}"]`;
const ITEM = "[data-dm-item-key]";
const ROW = '[data-testid^="dm-conversation-item-"]';
const MENU = '[role="menuitem"], [role="menuitemradio"]';

let root: ShadowRoot | null = null;
let page: PageRuntime;
let loading = false;

/** X makes a chosen photo or GIF ready from the picture it draws, so pictures must load from then on. */
function load(on: boolean) { if (on !== loading) images(page, "chat", loading = on); }

const all = <T extends HTMLElement>(css: string, from: ParentNode | null = root) => (from ? [...from.querySelectorAll<T>(css)] : []);
const one = <T extends HTMLElement>(css: string, from: ParentNode | null = root) => from?.querySelector<T>(css) ?? null;
/** The conversation the address names, with or without its details. Empty for the rest of Chat. */
const talking = () => /^\/i\/chat\/(?!(?:requests|pin|settings|new)(?:\/|$))[^/]+/.exec(location.pathname)?.[0] ?? "";
const words = (element: Element | null | undefined, max = 300) => string(element?.textContent?.replace(/\s+/g, " ").trim(), max);
const picture = (from: Element | null | undefined) => https(from?.querySelector<HTMLImageElement>('img[src*="profile_images"]')?.src);
/** The conversation X drew [element] for. A menu or a window that X opened for a row of the inbox belongs to that row. */
const thread = (element: Element | null) => source(element, props => string((props.previewWithMetadata ?? props).conversationId?.id, 90) || null);
/** The message X drew [element] for, also when it is part of the menu or the window that X opened for it. */
const owner = (element: Element | null) => source(element, props => string(props["data-dm-message-row"], 90) || null);

interface Keyed { k: string }

/**
 * Joins the rows drawn now with those drawn before. X draws one unbroken run, so what it left out in between is gone.
 * A run that goes past the rows known on one side leaves nothing beyond it there, such as the time X puts above the oldest row it has.
 */
function join<T extends Keyed>(known: T[], run: T[], first: boolean, last: boolean): T[] {
  if (!run.length) return known;
  const drawn = new Set(run.map(row => row.k));
  const from = known.findIndex(row => drawn.has(row.k));
  if (from < 0) return run;
  const held = new Set(known.map(row => row.k));
  let to = known.length - 1;
  while (!drawn.has(known[to]!.k)) to--;
  return [...(first || !held.has(run[0]!.k) ? [] : known.slice(0, from)), ...run, ...(last || !held.has(run.at(-1)!.k) ? [] : known.slice(to + 1))];
}

/** Nothing lies below what [list] shows now. */
const ends = (list: HTMLElement | null) => !!list && list.scrollHeight - list.scrollTop - list.clientHeight < 80;
const place = (element: Element) => Number(element.getAttribute("data-index"));
const drawn = (css: string, from?: ParentNode) => all(css, from).sort((a, b) => place(a) - place(b));

// The inbox

interface Row extends Keyed { path: string; name: string; avatar: string; time: string; line: string; unread: boolean; pinned: boolean }
let rows: Row[] = [];
let kind = "";

function row(element: HTMLElement): Row[] {
  const link = one<HTMLAnchorElement>("a[href]", element);
  if (!link) return [];
  const about = element.getAttribute("aria-description") ?? link.getAttribute("aria-description") ?? "";
  // The name, the time and the last message. The link lies over them and is empty.
  const texts = lines(element);
  const time = texts.find((text, at) => at > 0 && at < 4 && /^([Nn]ow|\d+[smhdwy]|[A-Z][a-z]{2} \d{1,2}(, \d{4})?|Yesterday)$/.test(text)) ?? "";
  const rest = texts.filter((text, at) => at > 0 && text !== time);
  return [{
    k: element.dataset.testid!.slice(21), path: new URL(link.href).pathname, name: string(texts[0], 80), avatar: picture(element), time,
    line: string(rest.join(" "), 160), unread: !!one('[data-inbox-row-dot="unread"]', element) || /, Unread\b/.test(about), pinned: !!one('[aria-label="Pinned"]', element),
  }];
}

/** The text of each block X draws in [element], in order. A part of a line is no block of its own. */
function lines(element: Element): string[] {
  const found: string[] = [];
  const visit = (node: Element) => {
    const blocks = [...node.children].filter(child => /^(DIV|A|BUTTON|SECTION|TIME)$/.test(child.tagName));
    if (!blocks.length) { const text = words(node); if (text) found.push(text); return; }
    for (const child of node.children) visit(child);
  };
  visit(element);
  return found;
}

function readInbox() {
  // X draws the requests over the inbox, inside it.
  const asked = location.pathname === "/i/chat/requests";
  const panel = one(id(asked ? "dm-message-requests" : "dm-inbox-panel"));
  if (!panel) return;
  const list = location.pathname + words(one(id("dm-inbox-dropdown-trigger")));
  if (list !== kind) { kind = list; rows = []; }
  // A conversation moves to the top with each message, so here the places count and not the rows beside each other.
  const now = drawn(ROW, panel);
  const run = now.flatMap(row);
  const rest = rows.filter(known => !run.some(({ k }) => k === known.k));
  const start = now.length ? place(now[0]!) : 0;
  const scroller = one(id("dm-conversation-scroller"), panel);
  const whole = !scroller || ends(scroller);
  rows = now.length ? [...rest.slice(0, start), ...run, ...(whole ? [] : rest.slice(start))] : [];
  if (kind === "/i/chatAll" && now.length && whole) setMessages(rows.filter(({ unread }) => unread).length);
  info("chat:inbox", {
    at: location.pathname, filter: words(one(id("dm-inbox-dropdown-trigger"))), rows: rows.slice(0, 120),
    empty: !!one(id("dm-message-requests-empty")),
    suggested: asked ? [] : all('[data-testid^="dm-cold-inbox-suggestion-"]').slice(0, 10).map(element => person(element, "dm-cold-inbox-suggestion-")),
    found: all('a[id^="dm-search-conversation-option-"]').slice(0, 30).map(element => ({ ...person(element, "dm-search-conversation-option-"), path: new URL((element as HTMLAnchorElement).href).pathname })),
    searching: one<HTMLInputElement>(id("dm-search-input"))?.value ?? "",
  });
}

function person(element: HTMLElement, prefix: string) {
  const [name = "", ...rest] = lines(element).filter(text => !/^(Chat|View profile)$/.test(text));
  return { id: (element.dataset.testid ?? element.id).slice(prefix.length), name: string(name, 80), detail: string(rest.join(" "), 120), avatar: picture(element) };
}

function readPeople() {
  const field = one<HTMLInputElement>(id("new-dm-search-input"));
  if (field) info("chat:people", { asked: field.value, people: all('[data-testid^="new-dm-user-suggestion-"]').slice(0, 40).map(element => person(element, "new-dm-user-suggestion-")) });
}

function readGifs() {
  const field = one<HTMLInputElement>(GIFS);
  if (field) info("chat:gifs", { words: field.value, gifs: all<HTMLImageElement>(GIF).slice(0, 40).flatMap(picture => {
    const source = https(picture.getAttribute("src"));
    const [wide = 1, high = 1] = picture.parentElement!.style.aspectRatio.split("/").map(Number);
    return source ? [{ source, ratio: wide / high || 1 }] : [];
  }) });
}

// One conversation

interface Link { start: number; end: number; kind: string; to: string }
interface Item extends Keyed {
  /** "head", "date", "note" or "message". */
  t: string;
  text: string;
  [more: string]: unknown;
}
let items: Item[] = [];
let path = "";
/** Which of the applet's own messages became which of X's. */
const tokens = new Map<string, string>();
let expects: (() => void) | null = null;

/** What a message says, with its links. X draws some emoji as pictures. */
function said(element: Element | null): { text: string; spans: Link[] } {
  let text = "";
  const spans: Link[] = [];
  const visit = (node: Node) => {
    if (node instanceof Text) text += node.data;
    else if (node instanceof HTMLBRElement) text += "\n";
    else if (node instanceof HTMLImageElement) text += node.alt;
    else if (node instanceof HTMLElement) {
      const start = text.length;
      node.childNodes.forEach(visit);
      if (node instanceof HTMLAnchorElement && /^https?:/.test(node.href) && text.length > start) spans.push({ start, end: text.length, kind: "link", to: string(node.href, 600) });
    }
  };
  if (element) visit(element);
  return { text: string(text, 8_000), spans };
}

function attachment(element: HTMLElement, message: string, at: number) {
  // Until X has decrypted a picture, an empty box holds its place.
  const shot = one<HTMLImageElement>('img[src^="blob:"]', element) ?? one('[aria-hidden="true"][style*="aspect-ratio"]', element);
  if (shot) {
    const [wide = 0, high = 0] = shot.style.aspectRatio.split("/").map(Number);
    return { t: "picture", id: `${message}/${at}`, alt: string(shot.getAttribute("alt"), 300), ratio: wide > 0 && high > 0 ? wide / high : 1, video: !!one("video", element) };
  }
  const link = one<HTMLAnchorElement>("a[href]", element);
  if (link && /\/status\/\d+$/.test(link.href)) {
    const by = one<HTMLAnchorElement>("a[href]", link) ?? all<HTMLAnchorElement>("a[href]", element)[1];
    return { t: "post", to: string(link.href, 300), name: words(by, 80), avatar: picture(element), text: string(said(one('[dir="auto"]', element)).text, 400), image: https(one<HTMLImageElement>('img[src*="/media/"]', element)?.src) };
  }
  if (link) return { t: "link", to: string(link.href, 600), name: string(link.getAttribute("aria-label") || words(link), 200), image: https(one<HTMLImageElement>("img", link)?.src) };
  return { t: "other", name: words(element, 120) };
}

function item(element: HTMLElement): Item {
  const k = element.getAttribute("data-dm-item-key")!;
  const message = one("[data-dm-message-row]", element);
  if (!message) {
    if (k === "ConversationHeader") return { k, t: "head", text: lines(element).filter(text => text !== "View Profile").join("\n") };
    return { k, t: k.startsWith("dateBoundary") ? "date" : "note", text: words(element) };
  }
  const quote = one(id("message-reply-quote"), message);
  const hidden = (name: string) => words(one(`[id$="-${name}"][hidden]`, message), 80);
  const body = one(`[data-testid^="message-text-"] [data-message-text]`, message);
  return {
    k, t: "message", ...said(body), token: tokens.get(k) ?? "",
    id: message.dataset.dmMessageRow, mine: !!one('[data-message-content-column="sent"]', message), from: hidden("sender"), at: hidden("time"), kind: hidden("kind"),
    avatar: picture(message.querySelector('[style*="grid-area: avatar"]')), state: message.dataset.sendStatus ?? "", line: words(one(id("message-status-line"), message), 120),
    quote: quote ? { name: words(one(id("message-quote-header"), quote), 80), text: words(one(id("message-quote-chip"), quote) ?? quote, 200) } : null,
    reactions: all("[data-reaction-slide-key]", message).slice(0, 8).map(slide => {
      const label = one("button", slide)?.getAttribute("aria-label") ?? "";
      return { emoji: slide.dataset.reactionSlideKey, count: Number(/, (\d+) reaction/.exec(label)?.[1] ?? 1), mine: /including yours/.test(label) };
    }),
    parts: all(ATTACHED, message).slice(0, 10).map((part, at) => attachment(part, k, at)),
  };
}

/** The rows X draws now, with those around them while there is room. The applet joins them with the ones it had. */
function near(run: Item[]): Item[] {
  let from = items.findIndex(known => known.k === run[0]!.k);
  let to = from + run.length;
  let room = 28_000 - bytes(run);
  // Very long messages can be too much for one record even so. The newest stay, and the rest comes when X draws it alone.
  while (room < 28_000 - RECORD_MAX && to - from > 1) room += bytes(items[from++]);
  for (let more = room > 0; more;) {
    more = false;
    for (const next of [items[from - 1], items[to]]) {
      const size = next ? bytes(next) : Infinity;
      if (size > room) continue;
      room -= size;
      more = true;
      if (next === items[from - 1]) from--; else to++;
    }
  }
  return items.slice(from, to);
}

/** Whether X drew the conversation that its address names. The address changes first, and the old conversation stays for a moment. */
function here(): boolean {
  const now = talking();
  if (!now) return false;
  const parts = [id("dm-conversation-username"), id("dm-message-scroller"), FIELD].map(css => one(css)).filter(part => part !== null);
  if (!parts.length || parts.some(part => `/i/chat/${thread(part)?.replaceAll(":", "-")}` !== now)) return false;
  if (path !== now) {
    path = now;
    since = Date.now();
    setTimeout(() => batch.schedule(), 5_050);
    load(false);
    items = [];
    shown.clear();
    expects = null;
  }
  return true;
}
let since = 0;

function readTalk() {
  if (!here()) return;
  expects?.();
  // X draws the head above the oldest row it has, even while it still asks for older ones. With someone the reader never
  // wrote to it asks forever, so a head that stays alone is taken as it is.
  const rows = drawn(ITEM);
  const alone = rows.length === 1 && navigator.onLine && Date.now() - since > 5_000;
  const now = rows.filter(element => element.dataset.dmItemKey !== "ConversationHeader" || alone || !one(id("dm-message-list-loading-indicator")));
  const run = now.map(item);
  const bottom = ends(one(id("dm-message-scroller")));
  items = join(items, run, run[0]?.t === "head", bottom);
  const shows = run.length ? near(run) : [];
  const head = one(id("dm-conversation-back-button"))?.parentElement ?? null;
  const name = words(one(id("dm-conversation-username")), 80);
  const avatar = picture(one(id("dm-conversation-avatar")));
  // X calls everybody "Member", without a picture of their own, until it knows them.
  const stranger = name === "Member" && !/\/profile_images\/\d/.test(avatar);
  const profile = all<HTMLAnchorElement>("a[href]", head).map(link => /^https:\/\/x\.com\/(\w{1,15})$/.exec(link.href)?.[1]).find(Boolean) ?? "";
  info("chat:talk", {
    at: path, name: stranger ? "" : name, avatar: stranger ? "" : avatar, handle: profile, items: shows,
    first: shows[0]?.t === "head", last: bottom && shows.at(-1) === items.at(-1),
    // X takes its field away while there is no connection.
    writes: !!one(FIELD) || !navigator.onLine,
  });
  send();
}

/** X's switches in the details of a conversation. It leaves out those that do not fit it. */
const switches = { mute: /^Mute notifications/i, shield: /^Block screenshots/i };
const knob = (name: string) => {
  const found = all('[role="switch"]').findIndex(element => switches[name as keyof typeof switches]?.test(words(element.closest("li"))));
  return { nth: found, on: all('[role="switch"]')[found]?.getAttribute("aria-checked") === "true" };
};

function readInfo() {
  if (!location.pathname.endsWith("/info") || !one('[role="switch"]') || !here()) return;
  const settings = Object.keys(switches).flatMap(name => { const { nth, on } = knob(name); return nth < 0 ? [] : [[name, on]]; });
  info("chat:info", { at: path, ...Object.fromEntries(settings) });
}

// Pictures: X has decrypted them, and no address outside this page leads to them.

const shown = new Set<string>();
let sending = false;

function send() {
  if (sending) return;
  for (const message of all("[data-dm-message-row]")) {
    const parts = all(ATTACHED, message);
    for (const [at, part] of parts.entries()) {
      const name = `${message.dataset.dmMessageRow}/${at}`;
      const shot = one<HTMLImageElement>('img[src^="blob:"]', part);
      if (!shot || shown.has(name)) continue;
      shown.add(name);
      sending = true;
      void small(shot.src).catch(() => "").then(data => {
        if (data) info("chat:picture", { id: name, data });
        // The next one takes the same place, so this one gets time to be read.
        setTimeout(() => { sending = false; send(); }, data ? 250 : 0);
      });
      return;
    }
  }
}

/** The page holds pictures back while it is hidden, so this one is drawn from what X made of it. */
async function small(address: string): Promise<string> {
  const shot = await createImageBitmap(await (await fetch(address)).blob());
  const canvas = document.createElement("canvas");
  for (const [side, quality] of [[1080, .8], [900, .7], [640, .6]] as const) {
    const scale = Math.min(1, side / Math.max(shot.width, shot.height));
    canvas.width = Math.max(1, Math.round(shot.width * scale));
    canvas.height = Math.max(1, Math.round(shot.height * scale));
    const pen = canvas.getContext("2d");
    if (!pen) return "";
    pen.drawImage(shot, 0, 0, canvas.width, canvas.height);
    const data = canvas.toDataURL("image/jpeg", quality).split(",")[1] ?? "";
    if (data.length < RECORD_MAX) return data;
  }
  return "";
}

function forget() {
  observer.disconnect();
  root = null;
  load(false);
  rows = [];
  items = [];
  path = kind = "";
  shown.clear();
  info("chat:talk", {});
  info("chat:inbox", {});
}

/** X asks for the passcode, or for a first one, on pages of its own. */
const lock = () => info("chat:page", { lock: /^\/i\/chat\/pin\/(\w+)/.exec(location.pathname)?.[1] ?? "" });

function read() {
  if (!root?.isConnected) return;
  lock();
  readInbox();
  readPeople();
  readGifs();
  readTalk();
  readInfo();
}

const batch = readBatch(read, 60, 200);
const observer = new MutationObserver(() => batch.schedule());

let again: ReturnType<typeof setTimeout> | undefined;

function look(from: PageRuntime) {
  page = from;
  const here = location.pathname.startsWith("/i/chat");
  if (here) lock();
  if (root && (!here || !root.isConnected)) forget();
  if (!here || root) return;
  root = [...document.querySelectorAll("main *")].find(element => element.shadowRoot)?.shadowRoot ?? null;
  // X adds it without a change that this page is told about.
  if (!root) { clearTimeout(again); again = setTimeout(() => look(from), 150); return; }
  observer.observe(root, { childList: true, subtree: true, characterData: true, attributes: true, attributeFilter: ["data-send-status", "aria-description", "aria-label", "aria-checked", "data-index", "src"] });
  read();
}

// What the reader does

interface Move extends Call { do: string; at: string; id: string; text: string; files: string[]; kinds: string[]; count: number; on: boolean }
/**
 * [of] is asked before each step whether what it touches belongs to the message or conversation that was chosen, and [fits]
 * right before the last one, which is the one that counts.
 */
interface Way { steps: Step[]; ok: () => boolean; of?: (element: Element) => boolean; fits?: () => boolean; ms?: number }

const at = (css: string, more: { nth?: number; text?: string } = {}) => ({ css, pierce: true, ...more, ...(more.text === undefined ? {} : { exact: true }) });
const press = (css: string, more: { nth?: number; text?: string } = {}): Step => ({ op: "click", target: at(css, more), gesture: "mouse", timeoutMs: SLOW, force: true });
const hold = (css: string): Step => ({ op: "longPress", target: at(css), ms: 600, timeoutMs: SLOW, force: true });
const type = (css: string, value: string): Step => ({ op: "fill", target: at(css), value, timeoutMs: SLOW });
const message = (key: string) => {
  if (!/^[\w-]{1,80}$/.test(key)) throw new Error("No such message");
  return `[data-dm-message-row="${key}"]`;
};
const FIELD = id("dm-composer-textarea");
const SEND = id("dm-composer-send-button");
const ATTACHED = '[data-dm-message-focus-target$=":attachment"]';
const REPLYING = id("dm-composer-reply-bar");
const EDITING = id("dm-composer-edit-mode");
const GIFS = `${id("dm-gif-picker")} input`;
const GIF = `${id("dm-gif-picker")} button > img`;
/** Each file X has ready to send has a button that takes it out again. */
const HELD = `${id("dm-composer-attachment-preview")} button[aria-label^="Remove"]:not(a[href] ~ button)`;
/** X takes the link to a post out of the words and holds it as a card. */
const CARDS = `${id("dm-composer-attachment-preview")} a[href] ~ button[aria-label^="Remove"]`;

/** Closes a menu that an earlier move could not finish with. */
const shut = (): Step[] => (one(MENU) ? [{ op: "press", key: "Escape", target: at(MENU) }] : []);

/** X shows a message's menu only for one the pointer is on. */
const option = (key: string, text: string): Step[] => [
  ...shut(),
  { op: "hover", target: at(`${message(key)} [data-message-content]`), timeoutMs: SLOW, force: true },
  press(id(`message-overflow-button-${key}`)), press(MENU, { text }),
];

const row0 = (key: string) => one(message(key));
const text = (key: string) => said(one(`${message(key)} [data-testid^="message-text-"] [data-message-text]`)).text;
const plain = (value: string) => value.replace(/\s+/g, " ").trim();

/** X moves its list only after a wheel, or it goes back to the newest message by itself. */
function roll(list: HTMLElement | null, by: number) {
  if (!list) return;
  list.dispatchEvent(new WheelEvent("wheel", { deltaY: by, bubbles: true, composed: true, cancelable: true }));
  list.scrollTop += by;
}

/** Moves the list by [by] again and again until [ok]. X draws the next rows a moment after each move. */
function rolling(css: string, by: () => number, ok: () => boolean): Way {
  let next = 0;
  return {
    steps: [{ op: "scroll", target: at(css), to: { by: { x: 0, y: 0 } } }],
    ok: () => {
      if (ok()) return true;
      if (Date.now() >= next) { roll(one(css), by()); next = Date.now() + 160; }
      return false;
    },
  };
}

/** X's bar above the field names this message. */
const answering = (key: string) => source(one(REPLYING), props => (props.replyingTo ? Object.values(props.replyingTo).includes(key) : null)) === true;

/** What X keeps under [name] inside [from], a few steps deep. The names on the way there change with every version of X. */
function within(from: unknown[], name: string): Json | null {
  const seen = new Set<unknown>();
  let level = from;
  for (let depth = 0; depth < 7; depth++) {
    const next: unknown[] = [];
    for (const value of level) {
      if (!value || typeof value !== "object" || value instanceof Node || seen.has(value) || seen.size > 4_000) continue;
      seen.add(value);
      const found = (value as Json)[name];
      if (found && typeof found === "object") return found;
      next.push(...Object.values(value));
    }
    level = next;
  }
  return null;
}

/** X's bar above the field is for changing this very message. */
const editing = (key: string) => source(one(EDITING), props => {
  const data = within([props.children].flat().map(child => child?.props?.owner), "editData");
  return data && Object.values(data).includes(key);
}) === true;

const end = (link: string) => link.split(/[?#]/)[0]!.replace(/\/$/, "").split("/").pop();
/** These words without the links that X holds as cards. */
function unlinked(words: string) {
  const cards = all(CARDS).map(button => end(one<HTMLAnchorElement>("a[href]", button.parentElement!)!.href));
  return plain(words.split(/(\s+)/).filter(word => !/^https?:/.test(word) || !cards.includes(end(word))).join(""));
}

/** Presses X's button for sending, if the field still holds just these words and files. */
const sends = (move: Move, before: Step[], fits: () => boolean, ok: () => boolean): Way => ({
  // The field and its button belong to no message.
  of: element => [move.id, null].includes(owner(element)),
  steps: [...before, ...(move.text || one<HTMLTextAreaElement>(FIELD)?.value ? [type(FIELD, move.text)] : []), press(SEND)],
  fits: () => unlinked(one<HTMLTextAreaElement>(FIELD)?.value ?? "") === unlinked(move.text) && all(HELD).length === move.count && fits(),
  ok, ms: move.count ? 60_000 : 25_000,
});

/** Words without their links. X turns some of them into cards and writes others in its own way. */
const bare = (words: string) => plain(words.replace(/\S+:\/\/\S+|\b[\w-]+(\.[\w-]+)+(\/\S*)?/g, ""));

/** Where a link leads, without what X leaves out or writes in its own way. */
function leads(link: string): string {
  try {
    const { hostname, pathname, search } = new URL(/^\w+:\/\//.test(link) ? link : `https://${link}`);
    const status = /\/status\/(\d+)/.exec(pathname)?.[1];
    return status ?? hostname.replace(/^(www|mobile)\./, "").replace(/^twitter\.com$/, "x.com") + pathname.replace(/\/$/, "") + search;
  } catch { return link; }
}

/** The message leads just where these words do. X makes no link of some words that look like one, and those stay in the text. */
function linked(message: HTMLElement, asked: string) {
  const { text, spans } = said(one('[data-testid^="message-text-"] [data-message-text]', message));
  const parts = all(ATTACHED, message).map((part, at) => attachment(part, "", at)).flatMap(part => (part.t === "link" || part.t === "post" ? [part.to ?? ""] : []));
  const held = [...spans.filter(({ start }) => !/[@#$]/.test(text[start]!)).map(({ to }) => to), ...parts].map(leads);
  const wanted = asked.split(/\s+/).map(word => word.replace(/[.,!?;:)]+$/, "")).filter(word => word !== bare(word));
  return held.every(link => wanted.some(word => leads(word) === link)) && wanted.every(word => held.includes(leads(word)) || text.includes(word));
}

/** The files of a message are of these kinds. X draws a GIF in more than one way. */
function holds(message: HTMLElement, kinds: string[]) {
  const files = all(ATTACHED, message).map((part, at) => attachment(part, "", at)).filter(part => part.t === "picture");
  return files.length === kinds.length && files.every((file, at) => kinds[at] === "gif" || file.video === (kinds[at] === "video"));
}

/** Whether this message of the reader can be what [move] sent: the same words, links and kinds of files, and the same message answered. */
function same(message: HTMLElement, move: Move) {
  const answers = source(one(id("message-reply-quote"), message), props => string(props.replyPreview?.id, 90) || null);
  return !!one('[data-message-content-column="sent"]', message)
    && (move.do === "reply" ? answers === move.id : !one(id("message-reply-quote"), message))
    && bare(text(message.dataset.dmMessageRow!)) === bare(move.text) && linked(message, move.text) && holds(message, move.kinds);
}

/** The new message is the only one that was not there before and can be what was sent. Between two of them nobody can tell. */
function fresh(move: Move, before: Step[], fits: () => boolean): Way {
  const known = new Set([...items.map(({ k }) => k), ...all("[data-dm-message-row]").map(element => element.dataset.dmMessageRow!)]);
  const token = aim(move.target).name;
  let made = "";
  expects = () => {
    if (made || !pressed.has(token)) return;
    const fit = all("[data-dm-message-row]").filter(element => !known.has(element.dataset.dmMessageRow!) && !tokens.has(element.dataset.dmMessageRow!) && same(element, move));
    made = fit.length === 1 ? fit[0]!.dataset.dmMessageRow! : "";
    if (made) tokens.set(made, token);
  };
  return sends(move, before, fits, () => { expects?.(); return !!made && row0(made)?.dataset.sendStatus === "sent"; });
}

/** Takes out the files X still holds. The next one moves up each time. */
const empty = (css = HELD): Step[] => all(css).map(() => press(css, { nth: 0 }));
const leave = (move: Move): Step[] => [...empty(CARDS), ...(move.count ? [] : empty()), ...(one(REPLYING) ? [press('button[aria-label="Cancel reply"]')] : []), ...(one(EDITING) ? [press(id("dm-composer-discard-edit-button"))] : [])];

const ways: Record<string, (move: Move) => Way> = {
  filter: move => ({
    steps: [press(id("dm-inbox-dropdown-trigger")), press(id(`dm-inbox-dropdown-${move.id}`))],
    ok: () => words(one(id("dm-inbox-dropdown-trigger"))) === move.text,
  }),
  read: () => ({ steps: [press(id("dm-inbox-dropdown-trigger")), press(id("dm-inbox-dropdown-mark-all-read"))], ok: () => !one('[data-inbox-row-dot="unread"]') }),
  find: move => ({ steps: [type(id("dm-search-input"), move.text)], ok: () => one<HTMLInputElement>(id("dm-search-input"))?.value === move.text }),
  found: () => ({ steps: one(id("dm-search-close")) ? [press(id("dm-search-close"))] : [], ok: () => !one<HTMLInputElement>(id("dm-search-input"))?.value }),
  more: () => {
    const held = rows.length;
    return rolling(id("dm-conversation-scroller"), () => 700, () => rows.length > held);
  },
  /** One entry of the menu X opens for a conversation in the inbox. */
  row: move => {
    if (!/^[\w:-]{1,80}$/.test(move.id)) throw new Error("No such conversation");
    const css = id(`dm-conversation-item-${move.id}`);
    const steps = [...shut(), hold(`${css} a[href]`), press(MENU, { text: move.text })];
    const of = (element: Element) => thread(element) === move.id;
    if (move.text === "Delete conversation") return { of, steps: [...steps, press('[role="dialog"] button', { text: "Confirm" })], ok: () => !!one(id("dm-inbox-panel")) && !one(css) };
    const dot = () => !!one(`${css} [data-inbox-row-dot="unread"]`);
    return { of, steps, ok: () => (/^Mark as/.test(move.text) ? dot() === move.on : !one(MENU)) };
  },
  people: move => ({
    steps: [...(one(id("new-dm-search-input")) ? [] : [press(id("dm-new-chat-button"))]), type(id("new-dm-search-input"), move.text)],
    ok: () => one<HTMLInputElement>(id("new-dm-search-input"))?.value === move.text,
  }),
  /** Closes X's window for a new message. */
  nobody: () => {
    const open = one(id("dm-new-chat-modal"));
    return { steps: open ? [press(`${id("dm-new-chat-modal")} button[aria-label="Close"]`)] : [], ok: () => !one(id("dm-new-chat-modal")) };
  },
  set: move => {
    const { nth, on } = knob(move.id);
    if (nth < 0) throw new Error("No such setting");
    return { steps: on === move.on ? [] : [press('[role="switch"]', { nth })], ok: () => knob(move.id).on === move.on };
  },
  older: () => {
    const first = items[0]?.k;
    return rolling(id("dm-message-scroller"), () => -900, () => items[0]?.k !== first || items[0]?.t === "head");
  },
  latest: () => rolling(id("dm-message-scroller"), () => 4_000, () => ends(one(id("dm-message-scroller")))),
  /** Draws one message again that lies further away. */
  bring: move => {
    const css = message(move.id);
    const want = items.findIndex(known => known.k === move.id);
    if (want < 0) throw new Error("No such message");
    return rolling(id("dm-message-scroller"), () => {
      const now = items.findIndex(known => known.k === drawn(ITEM)[0]?.dataset.dmItemKey);
      return want < now ? -600 : 600;
    }, () => {
      const drawn = !!one(css);
      // Its picture may have been missed.
      if (drawn) { for (const key of shown) if (key.startsWith(`${move.id}/`)) shown.delete(key); send(); }
      return drawn;
    });
  },
  send: move => fresh(move, leave(move), () => !one(REPLYING) && !one(EDITING)),
  reply: move => fresh(move, [...leave(move), ...option(move.id, "Reply")], () => answering(move.id)),
  // X puts the old words into the field itself, so the new ones wait for that.
  edit: move => sends(move, [...leave(move), ...option(move.id, "Edit"), { op: "wait", for: { target: at(EDITING), state: "attached" }, timeoutMs: SLOW }], () => editing(move.id),
    () => !one(EDITING) && plain(text(move.id)) === plain(move.text) && row0(move.id)?.dataset.sendStatus === "sent"),
  react: move => {
    const mine = () => all(`${message(move.id)} [data-reaction-slide-key]`).some(slide => slide.dataset.reactionSlideKey === move.text && /including yours/.test(one("button", slide)?.getAttribute("aria-label") ?? ""));
    const steps: Step[] = move.on
      ? [{ op: "hover", target: at(`${message(move.id)} [data-message-content]`), timeoutMs: SLOW, force: true }, press(id(`message-reaction-button-${move.id}`)), press('[role="dialog"] button', { text: move.text })]
      : [press(`${message(move.id)} [data-reaction-slide-key="${CSS.escape(move.text)}"] button`)];
    return { of: element => owner(element) === move.id, steps: mine() === move.on ? [] : steps, ok: () => mine() === move.on };
  },
  delete: move => ({ of: element => owner(element) === move.id, steps: [...option(move.id, "Delete for me"), press(MENU, { text: "Just me" })], ok: () => !!one(id("dm-message-scroller")) && !row0(move.id) }),
  /** X may still hold something the reader has left behind, which goes before the first one comes. */
  attach: move => {
    load(true);
    return { steps: [...(move.count ? [] : empty()), { op: "attachFiles", target: at(id("dm-composer-file-input")), files: move.files }], ok: () => all(HELD).length === move.count + move.files.length, ms: 45_000 };
  },
  detach: move => {
    const held = all(HELD).length;
    return { steps: [press(HELD, { nth: Number(move.id) })], ok: () => all(HELD).length < held };
  },
  gifs: move => {
    load(true);
    return { steps: [...(one(GIFS) ? [] : [press(id("dm-composer-attachment-button")), press(MENU, { text: "GIF" })]), type(GIFS, move.text)],
    ok: () => one<HTMLInputElement>(GIFS)?.value === move.text };
  },
  gif: move => ({
    steps: [...(move.count ? [] : empty()), press(`${id("dm-gif-picker")} button:has(> img[src="${CSS.escape(move.text)}"])`)],
    ok: () => all(HELD).length === move.count + 1, ms: 45_000,
  }),
  /** Closes the search for GIFs. */
  nogifs: () => ({ steps: one(GIFS) ? [{ op: "press", key: "Escape", target: at(GIFS) }] : [], ok: () => !one(GIFS) }),
};

/** The moves that are done, by the name each has of its own. Newest last. */
const done = new Set<string>();

function finish(token: string) {
  done.add(token);
  if (done.size > 60) done.delete(done.values().next().value!);
  return true;
}

/** Moves that began here, and those whose last step was reached. One that began and was not pressed changed nothing. */
const begun = new Set<string>();
const pressed = new Set<string>();

const chatMove: Command<Move> = ({ document }, move) => {
  if (!root?.isConnected || !viewer(document)) throw new Error("Chat is not open");
  if (move.at !== location.pathname || (!!talking() && !here())) throw new Error("Another part of Chat is open");
  const token = aim(move.target).name;
  begun.add(token);
  const { steps, ok, of, fits, ms } = ways[move.do]!(move);
  if (!steps.length && ok()) { finish(token); return { satisfied: true }; }
  const guard = (element: Element | null, completed: number) => {
    if (move.at !== location.pathname || (!!talking() && !here()) || !element) return false;
    // Escape closes a menu that is left from another one.
    if (of && steps[completed]!.op !== "press" && !of(element)) return false;
    if (completed < steps.length - 1) return true;
    if (fits && !fits()) return false;
    pressed.add(token);
    return true;
  };
  return { steps, guard, until: () => ok() && finish(token), deadlineMs: ms ?? 12_000 };
};

export const chat: Area = {
  look,
  views: {
    chat: (_, token) => Number(done.has(token)),
    /** This move surely did nothing, so it may be made again. */
    chatIdle: (_, token) => Number(begun.has(token) && !pressed.has(token)),
    /** The page shows what its address names, and can be used. */
    chatReady: () => Number(!!root?.isConnected && (talking() ? here() && (!!one(FIELD) || !!one(ITEM)) : !!one(id("dm-inbox-panel")) || !!one(id("dm-message-requests")))),
  },
  commands: { chat: chatMove },
};
