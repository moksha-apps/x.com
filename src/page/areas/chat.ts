import type { Command, PageRuntime, Step } from "@moksha/page";
import { readBatch } from "@moksha/page";
import { aim, type Area, type Call } from "../area.ts";
import { seen } from "../dom.ts";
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
let searching: { attempt: string; words: string } | undefined;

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
  const query = one<HTMLInputElement>(id("dm-search-input"))?.value ?? "";
  info("chat:inbox", {
    at: location.pathname, filter: words(one(id("dm-inbox-dropdown-trigger"))), rows: rows.slice(0, 120),
    empty: !!one(id("dm-message-requests-empty")),
    suggested: asked ? [] : all('[data-testid^="dm-cold-inbox-suggestion-"]').slice(0, 10).map(element => person(element, "dm-cold-inbox-suggestion-")),
    found: all('a[id^="dm-search-conversation-option-"]').slice(0, 30).map(element => ({ ...person(element, "dm-search-conversation-option-"), path: new URL((element as HTMLAnchorElement).href).pathname })),
    searching: query, attempt: searching?.words === query ? searching.attempt : "",
  });
}

function person(element: HTMLElement, prefix: string) {
  const [name = "", ...rest] = lines(element).filter(text => !/^(Chat|View profile)$/.test(text));
  return { id: (element.dataset.testid ?? element.id).slice(prefix.length), name: string(name, 80), detail: string(rest.join(" "), 120), avatar: picture(element) };
}

let lookup: { attempt: string; words: string } | undefined;

function readPeople() {
  const field = one<HTMLInputElement>(id("new-dm-search-input"));
  if (lookup && opened && field && field.value === lookup.words && location.pathname === "/i/chat" && seen(field)) {
    info("chat:people", { attempt: lookup.attempt, asked: field.value, people: all('[data-testid^="new-dm-user-suggestion-"]').slice(0, 40).map(element => person(element, "new-dm-user-suggestion-")) });
  }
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
    k, t: "message", ...said(body),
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
    bare = 0;
    setTimeout(() => batch.schedule(), 5_050);
    load(false);
    items = [];
    turnAway();
  }
  return true;
}
let since = 0;
/** Since when X shows this conversation without a single row, though it is done loading. */
let bare = 0;

function readTalk() {
  if (!here()) return;
  // X draws the head above the oldest row it has, even while it still asks for older ones. With someone the reader never
  // wrote to it asks forever, so a head that stays alone is taken as it is.
  const rows = drawn(ITEM);
  const alone = rows.length === 1 && navigator.onLine && Date.now() - since > 5_000;
  const now = rows.filter(element => element.dataset.dmItemKey !== "ConversationHeader" || alone || !one(id("dm-message-list-loading-indicator")));
  // X empties its list for a moment while it moves. Only a list that stays empty says that nothing is there.
  if (rows.length || !one(id("dm-message-scroller")) || one(id("dm-message-list-loading-indicator")) || !navigator.onLine) bare = 0;
  else if (!bare) { bare = Date.now(); setTimeout(() => batch.schedule(), 5_050); }
  const empty = bare > 0 && Date.now() - bare > 5_000;
  if (empty) items = [];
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
    empty,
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
/** Goes up when another conversation or person takes over, so a picture that is still being drawn is dropped. */
let visit = 0;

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
      const own = visit;
      void small(shot.src).catch(() => "").then(data => {
        if (own !== visit) return;
        if (data) info("chat:picture", { id: name, data });
        // The next one takes the same place, so this one gets time to be read.
        setTimeout(() => { if (own === visit) { sending = false; send(); } }, data ? 250 : 0);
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

/** Whatever was being drawn belongs to another conversation. */
function turnAway() {
  visit++;
  sending = false;
  shown.clear();
}

function forget() {
  observer.disconnect();
  clearTimeout(again);
  opened = false;
  searching = undefined;
  lookup = undefined;
  root = null;
  load(false);
  rows = [];
  items = [];
  path = kind = "";
  turnAway();
  info("chat:talk", {});
  const query = one<HTMLInputElement>(id("dm-search-input"))?.value ?? "";
  info("chat:inbox", {});
}

/** X asks for the passcode, or for a first one, on pages of its own. */
const pin = () => /^\/i\/chat\/pin\/(\w+)/.exec(location.pathname)?.[1] ?? "";
const lock = () => info("chat:page", { lock: pin() });

function read() {
  if (!root?.isConnected || !viewer(document)) return;
  lock();
  readInbox();
  readPeople();

  readTalk();
  readInfo();
}

const batch = readBatch(read, 60, 200);
const observer = new MutationObserver(() => batch.schedule());

let again: ReturnType<typeof setTimeout> | undefined;
/** How often Chat was looked for at one address. After that it is looked for only now and then. */
let tries = 0;
let sought = "";
const TRIES = 40;

function look(from: PageRuntime) {
  page = from;
  const here = location.pathname.startsWith("/i/chat");
  if (here) lock();
  if (root && (!here || !root.isConnected)) forget();
  if (!here || root || !viewer(document)) return;
  if (sought !== location.pathname) { sought = location.pathname; tries = 0; }
  // X draws no conversation on the page that asks for the passcode.
  if (pin()) return;
  root = [...document.querySelectorAll("main *")].find(element => element.shadowRoot)?.shadowRoot ?? null;
  // X adds it without a change that this page is told about.
  if (!root) {
    clearTimeout(again);
    again = setTimeout(() => look(from), ++tries <= TRIES ? 100 + tries * 25 : 4_000);
    return;
  }
  tries = 0;
  observer.observe(root, { childList: true, subtree: true, characterData: true, attributes: true, attributeFilter: ["data-send-status", "aria-description", "aria-label", "aria-checked", "data-index", "src"] });
  read();
}

// What the reader does

interface Move extends Call { do: string; at: string; id: string; text: string; }
/** Every move here only reads or shows. Writing, answering and changing a conversation happen on X itself. */
interface Way { steps: Step[]; ok: () => boolean; /** Runs as the first step is taken. */ first?: () => void }

/** The window for a new message is open because the applet pressed X's button for it. One that X or the reader opened stays. */
let opened = false;

const at = (css: string, more: { nth?: number; text?: string } = {}) => ({ css, pierce: true, ...more, ...(more.text === undefined ? {} : { exact: true }) });
const press = (css: string, more: { nth?: number; text?: string } = {}): Step => ({ op: "click", target: at(css, more), gesture: "mouse", timeoutMs: SLOW, force: true });
const type = (css: string, value: string): Step => ({ op: "fill", target: at(css), value, timeoutMs: SLOW });
const message = (key: string) => {
  if (!/^[\w-]{1,80}$/.test(key)) throw new Error("No such message");
  return `[data-dm-message-row="${key}"]`;
};
const FIELD = id("dm-composer-textarea");
const ATTACHED = '[data-dm-message-focus-target$=":attachment"]';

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

const ways: Record<string, (move: Move) => Way> = {
  filter: move => ({
    steps: [press(id("dm-inbox-dropdown-trigger")), press(id(`dm-inbox-dropdown-${move.id}`))],
    ok: () => words(one(id("dm-inbox-dropdown-trigger"))) === move.text,
  }),
  find: move => ({
    steps: [type(id("dm-search-input"), move.text)],
    first: () => { searching = undefined; },
    ok: () => {
      const field = one<HTMLInputElement>(id("dm-search-input"));
      if (location.pathname !== move.at || !field || !seen(field) || field.value !== move.text) return false;
      searching = { attempt: move.id, words: move.text };
      batch.schedule();
      return true;
    },
  }),
  found: () => {
    searching = undefined;
    return { steps: one(id("dm-search-close")) ? [press(id("dm-search-close"))] : [], ok: () => !one<HTMLInputElement>(id("dm-search-input"))?.value };
  },
  more: () => {
    const held = rows.length;
    return rolling(id("dm-conversation-scroller"), () => 700, () => rows.length > held);
  },
  people: move => {
    const open = !!one(id("new-dm-search-input"));
    if (open && !opened) throw new Error("X's own window is open");
    return {
      steps: [...(open ? [] : [press(id("dm-new-chat-button"))]), type(id("new-dm-search-input"), move.text)],
      ok: () => {
        const field = one<HTMLInputElement>(id("new-dm-search-input"));
        if (!opened || location.pathname !== move.at || !field || !seen(field) || field.value !== move.text) return false;
        lookup = { attempt: move.id, words: move.text };
        batch.schedule();
        return true;
      },
      first: () => { opened = true; lookup = undefined; },
    };
  },
  /** Closes X's window for a new message, if the applet opened it. */
  nobody: () => {
    lookup = undefined;
    const open = opened && !!one(id("dm-new-chat-modal"));
    if (!open) { opened = false; return { steps: [], ok: () => true }; }
    return { steps: [press(`${id("dm-new-chat-modal")} button[aria-label="Close"]`)], ok: () => !one(id("dm-new-chat-modal")) && !(opened = false) };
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
};

/** The moves that are done, by the name each has of its own. Newest last. */
const done = new Set<string>();

function finish(token: string) {
  done.add(token);
  if (done.size > 60) done.delete(done.values().next().value!);
  return true;
}

const chatMove: Command<Move> = ({ document }, move) => {
  if (!root?.isConnected || !viewer(document)) throw new Error("Chat is not open");
  if (move.at !== location.pathname || (!!talking() && !here())) throw new Error("Another part of Chat is open");
  const token = aim(move.target).name;
  const { steps, ok, first } = ways[move.do]!(move);
  if (!steps.length && ok()) { finish(token); return { satisfied: true }; }
  const guard = (element: Element | null, completed: number) => {
    if (!element || move.at !== location.pathname || (!!talking() && !here())) return false;
    if (!completed) first?.();
    return true;
  };
  return { steps, guard, until: () => ok() && finish(token), deadlineMs: 12_000 };
};

/** The route can update before the visible chat. Copy only for a single writable field of the intended conversation. */
export function chatField(shadow: ParentNode, path: string): boolean {
  const fields = all(FIELD, shadow).filter(seen);
  const field = fields[0];
  if (fields.length !== 1 || !field || field.matches('[disabled], [readonly], [aria-disabled="true"], [aria-readonly="true"]')) return false;
  const id = thread(field);
  return !!id && `/i/chat/${id.replaceAll(":", "-")}` === path;
}

export const chat: Area = {
  look,
  forget: () => { forget(); done.clear(); },
  views: {
    chat: (_, token) => Number(done.has(token)),
    chatField: (doc, name) => {
      const [owner, target] = name.split(" ");
      const account = viewer(doc);
      return Number(!!account && account.id === owner && !!target && !!root?.isConnected &&
        target === location.pathname && target === talking() && here() && chatField(root, target));
    },
    /** The page shows what its address names, and can be used. */
    chatReady: () => Number(!!root?.isConnected && (talking() ? here() && (!!one(FIELD) || !!one(ITEM)) : !!one(id("dm-inbox-panel")) || !!one(id("dm-message-requests")))),
  },
  commands: { chat: chatMove },
};
