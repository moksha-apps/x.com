import type { Command, NetResponse } from "@moksha/page";
import { aim, pick, type Area, type Call, type Json } from "../area.ts";
import { begin, settled } from "../evidence.ts";
import { seen } from "../dom.ts";
import { https, number, post, string } from "../post.ts";
import { account } from "../identity.ts";
import { source } from "../source.ts";
import { bytes, info, RECORD_MAX } from "../store.ts";

/** Several posts of a thread go out one after the other. */
const LASTS = 25_000;
const DIALOG = '[role="dialog"]';
/** One for each post of a thread. */
const FIELD = `${DIALOG} textarea:not([aria-label="Description"])`;
const TILE = "li[data-media-tile]";
const WHO = 'button[aria-label^="Who can reply:"]';

const all = <T extends Element>(css: string, root: ParentNode = document) => [...root.querySelectorAll<T>(css)];
const fields = () => all<HTMLTextAreaElement>(FIELD);
const inside = (css: string) => `${DIALOG} ${css}`;
const words = (element: Element) => (element.getAttribute("aria-label") || element.textContent || "").trim();

/** Everything X draws for one post of the thread: the largest block that holds only its field. */
function slot(index: number): Element | null {
  let block: Element | null = fields()[index] ?? null;
  while (block?.parentElement?.closest(DIALOG) && all(FIELD.slice(DIALOG.length), block.parentElement).length === 1) block = block.parentElement;
  return block;
}

const tiles = (index: number) => { const block = slot(index); return block ? all<HTMLElement>(TILE, block) : []; };
/** X gives each picture a name of its own while it holds it. */
const names = (index: number) => tiles(index).map(tile => tile.dataset.mediaTile ?? "");
const SENDS = "Will send on ";
const box = (at: number) => `${DIALOG} input[aria-label="Choice ${at + 1}"]`;
const choices = () => [0, 1, 2, 3].flatMap(at => document.querySelector<HTMLInputElement>(box(at)) ?? []).map(input => input.value);
/** X always draws its button to try again, and can be pressed there only after a failure. */
const RETRY = 'button[aria-label^="Retry"]:not([inert] *)';
const state = (tile: Element) =>
  tile.querySelector(RETRY) ? "failed" : tile.querySelector("progress") ? "busy" : "ready";

/** What a composer is about: the post that is answered or the one that is quoted, or nothing, and who wrote it. */
interface Aimed { reply: string; quote: string; handle: string }

interface Send extends Call, Aimed {
  /** The address of the composer this draft was put into. */
  path: string;
  texts: string[];
  community: string;
  /** X's names for the pictures of each post, in their order. */
  media: string[][];
  /** The choices of a poll. */
  poll: string[];
  /** Confirmed quarter hour in ms, or zero for the site default. */
  pollEnd: number;
  /** Who can reply, or nothing when X does not ask. */
  audience: string;
  /** When it is to be sent, in seconds. 0 is now. */
  at: number;
  /** The scheduled post that is being changed. */
  scheduled: string;
}

/**
 * What X has taken of the last thing that was sent. X sends a thread one post at a time, each as a reply to the one
 * before, so these are always its first posts. X leaves its composer with its answer, so this is asked for afterwards.
 */
let sent = { token: "", ids: [] as string[], posts: [] as unknown[], whole: false, refusal: 0 };
const forget = () => { prepared = null; sent = { token: "", ids: [], posts: [], whole: false, refusal: 0 }; };
const plain = (text: unknown) => String(text ?? "").replace(/\s+/g, " ").trim();

/** The exact control that sends, once one is recorded. A button is never found by its words, so without this nothing is sent. */
const SEND: string = "";

/** Recheck the same live form after a wait, even if the replacement has identical text. */
export function postGuard(args: Send) {
  const { texts, media, at } = args;
  const initial = form();
  const label = (start: string) => all(inside("button")).map(words).find(name => name.startsWith(start)) ?? "";
  return () => {
    if (!initial || initial !== form()) return false;
    const held = fields();
    if (!held.length || held.some(field => field.form !== initial || !seen(field))) return false;
    if (args.pollEnd) {
      const remaining = args.pollEnd - Date.now();
      if (!args.poll.length || remaining < 300_000 || remaining > 604_800_000) return false;
    }
    return location.pathname + location.search === args.path && about(args) && destination(args)
      && texts.length === media.length && texts.every(text => text.length <= 4_000)
      && held.length === texts.length && texts.every((text, index) => held[index]!.value === text
        && names(index).join() === media[index]!.join() && tiles(index).every(tile => state(tile) === "ready"))
      && choices().join("\n") === args.poll.join("\n")
      && (at ? Math.abs(Date.parse(label(SENDS).slice(SENDS.length).replace(" at ", " ")) / 1000 - at) < 60 : !label(SENDS))
      && (!args.audience || document.querySelector(inside(WHO))?.getAttribute("aria-label") === `Who can reply: ${args.audience}`);
  };
}

const sendPost: Command<Send> = (_, args) => {
  const fits = postGuard(args);
  if (!fits()) throw new Error("X's composer holds something else");
  if (!SEND) throw new Error("The control that sends a post is not known");
  return {
    steps: [{ op: "click", target: { css: inside(SEND) }, timeoutMs: 6_000 }],
    guard: (element: Element | null) => {
      if (!element || !fits()) return false;
      beginPost(args);
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: LASTS,
  };
};

/** Observe only the request that matches this draft. A refusal explains uncertainty but never proves a send. */
export function beginPost(args: Send) {
  const { texts, reply, quote, at } = args;
  const token = aim(args.target).name;
  sent = { token, ids: [], posts: [], whole: false, refusal: 0 };
  begin({
    ...pick(args), lasts: LASTS,
    by: at === 0 ? "/CreateTweet" : args.scheduled ? "/scheduleTweetUpdateMutation" : "/scheduleTweetCreateMutation",
    names: asked => at > 0
      ? plain(asked.post_tweet_request?.status) === plain(texts[0]) && Math.abs(Number(asked.execute_at) - at) < 60 && (asked.scheduled_tweet_id ?? "") === args.scheduled
      : typeof asked.tweet_text === "string" && plain(asked.tweet_text) === plain(texts[sent.ids.length]) && (asked.reply?.in_reply_to_tweet_id ?? "") === (sent.ids.at(-1) ?? reply)
        && (!quote || sent.ids.length > 0 || String(asked.attachment_url).endsWith(`/status/${quote}`)),
    refused: errors => {
      if (sent.token !== token || sent.ids.length) return;
      sent.refusal = errors.every(error => (error as Json | null)?.code === 187) ? 2 : 1;
    },
    proof: data => {
      const id = args.scheduled && data?.scheduledtweet_put === "Done" ? args.scheduled
        : string(at > 0 ? data?.scheduledtweet_v2_insert?.rest_id : data?.create_tweet?.tweet_results?.rest_id, 20);
      if (!id) return false;
      sent.ids.push(id);
      sent.whole = sent.ids.length === (at > 0 ? 1 : texts.length);
      const made = at ? null : post(data.create_tweet.tweet_results.result);
      if (made) sent.posts.push(made);
      info("sent", { token, posts: sent.posts });
      return sent.whole;
    },
  });
}

interface Preparation extends Call, Aimed {
  owner: string;
  path: string;
  text: string;
}

/** A short-lived read of the same live field. It can confirm text entry only. */
let prepared: { token: string; matches: () => boolean } | null = null;

/** Before and after filling, match the address and both explicit IDs in the current form. */
function intended(args: Preparation) {
  const { reply, quote, handle } = args;
  if (reply && quote) return false;
  const id = reply || quote;
  if (id ? !/^[1-9]\d{0,19}$/.test(id) || !/^\w{1,15}$/.test(handle) : !!handle) return false;
  const path = "/compose/post" + (reply ? "?in_reply_to=" + reply : quote ? "?quote_tweet_id=" + quote : "");
  if (args.path !== path || location.pathname + location.search !== path || location.hash ||
      aims("inReplyToTweetId") !== reply || aims("quoteTweetId") !== quote) return false;
  if (quote) return about(args);
  if (!reply) return true;
  // Replies can omit the author preview. If present it must agree with the exact parent in the form.
  const preview = other();
  const name = shows()?.querySelector("span[dir=ltr]") ?? null;
  const shown = source(name, props => string(props.restId, 20) || null);
  return (!shown || shown === reply) && (!preview || preview.author.handle.toLowerCase() === handle.toLowerCase());
}

/** Readiness only. The transfer separately verifies the exact route, target and original elements on every step. */
function editorState(doc: Document, owner: string, value = ""): number {
  if (doc !== document || !owner || account(doc) !== owner) return 0;
  const initial = form();
  const dialog = initial?.closest(DIALOG);
  if (!initial || initial.ownerDocument !== doc || !initial.isConnected || !dialog ||
      !seen(dialog) || all(DIALOG).filter(seen).length !== 1) return 2;
  const inputs = fields();
  const field = inputs[0];
  if (!field || inputs.length !== 1 || field.form !== initial || field.closest("form") !== initial ||
      !initial.contains(field) || !seen(field) || !field.isConnected || field.ownerDocument !== doc ||
      field.readOnly || field.closest(':disabled,[aria-disabled="true"]')) return 3;
  if (field.value !== value) return 4;
  const audience = all(inside(WHO)).filter(button => button.closest(DIALOG) === dialog);
  const who = audience[0];
  if (!who || audience.length !== 1 || who.getAttribute("aria-label") !== "Who can reply: Everyone") return 5;
  if (!seen(who)) {
    // X keeps this marker in the reply form when the parent determines the audience.
    // Only an exact reply can inherit it. New posts and quotes need the visible choice.
    const parent = aims("inReplyToTweetId");
    if (!parent || !/^[1-9]\d{0,19}$/.test(parent) || aims("quoteTweetId") !== "" ||
        location.pathname !== "/compose/post" || location.search !== "?in_reply_to=" + parent || location.hash ||
        !who.isConnected || who.ownerDocument !== doc || who.closest("form") !== initial || !initial.contains(who)) return 5;
  }
  if (source(initial, p => p.communityId || p.scheduledTweetId || p.draftTweetId ? true : null) ||
      all(TILE, dialog).length || choices().length || all("button", dialog).some(button => words(button).startsWith(SENDS))) return 6;
  return 1;
}

/** Transfer one plain draft into an empty textarea for the person to review. No button is pressed. */
const preparePost: Command<Preparation> = ({ document: doc }, request) => {
  const args = { ...request };
  const { kind, name: token } = aim(args.target);
  const { owner, text } = args;
  const initial = form();
  const field = fields()[0];
  const dialog = initial?.closest(DIALOG);
  const matches = (value: string) => !!initial && !!dialog && !!field && initial === form() &&
    initial.closest(DIALOG) === dialog && fields()[0] === field && editorState(doc, owner, value) === 1 && intended(args);
  if (kind !== "prepared" || !/^[a-f\d-]{36}$/.test(token) ||
      typeof text !== "string" || !text.trim() || text.length > 4_000 || text.includes("\r") ||
      !matches("")) throw new Error("X did not show the requested empty composer");
  let used = false;
  return {
    steps: [{ op: "fill", target: { css: FIELD, strict: true }, value: text, timeoutMs: 1_500 }],
    guard: (element: Element | null, completed: number) => {
      if (used || completed !== 0 || element !== field || !matches("")) return false;
      used = true;
      const result = prepared = { token, matches: () => matches(text) };
      setTimeout(() => { if (prepared === result) prepared = null; }, 12_000);
      return true;
    },
    until: () => used && matches(text),
    deadlineMs: 6_000,
  };
};

/** The one composer a person can see. With two of them nobody can tell which one X would send. */
function form(): Element | null {
  const found = all(`${DIALOG} form`).filter(seen);
  return found.length === 1 ? found[0]! : null;
}
const shows = () => (new URLSearchParams(location.search).has("in_reply_to") ? form() : document.querySelector(`${DIALOG} article`) ?? form());

/** A reply inherits its target. Never switch to a different community selected on the site. */
function destination({ community = "", reply }: Send): boolean {
  if (community && (!reply || !/^\d{1,20}$/.test(community))) return false;
  const selected = source(form(), props => props.communityId);
  return selected === null || selected === community;
}

/**
 * What X's own data says the open composer is for. An empty number means that X names the field and leaves it empty.
 * Null means that the field was not found or holds something else, so nobody knows.
 */
function aims(name: string): string | null {
  const said = source(form(), props => {
    if (!(name in props)) return null;
    const value = props[name] ?? "";
    return { id: typeof value === "string" && /^\d{0,20}$/.test(value) ? value : null };
  });
  return said?.id ?? null;
}

/** Whether X's composer stands open just as [want] names it: what it answers and what it quotes, also when that has to be nothing. */
export function composing(want: URL): boolean {
  const said = new URLSearchParams(want.hash.slice(1));
  const asked = (name: string) => want.searchParams.get(name) ?? said.get(name) ?? "";
  // Where X keeps the number of an opened draft is not known, and the address alone does not prove that it was loaded.
  if (asked("draft_tweet_id") || asked("scheduled_tweet_id")) return false;
  return aims("inReplyToTweetId") === asked("in_reply_to") && aims("quoteTweetId") === asked("quote_tweet_id");
}

/** X's composer will answer and quote just these posts, and shows the reader's choice. Two posts can have the same author, so X's own numbers count. */
function about({ reply, quote, handle }: Aimed): boolean {
  if (aims("inReplyToTweetId") !== reply || aims("quoteTweetId") !== quote) return false;
  if (!reply && !quote) return true;
  const name = shows()?.querySelector("span[dir=ltr]") ?? null;
  return source(name, props => string(props.restId, 20) || null) === (reply || quote) && other()?.author.handle.toLowerCase() === handle.toLowerCase();
}

/** The post that is answered or quoted, as X's composer shows it. An answered one can hold a quote of its own, which is the only article then. X asks for it only when it does not have it yet. */
function other() {
  const card = shows();
  const at = card && /^@(\w{1,15})$/.exec(all("span[dir=ltr]", card)[0]?.textContent ?? "")?.[1];
  if (!at) return null;
  return {
    author: { handle: at, name: string(card.querySelector("[dir=auto]:not([lang])")?.textContent) || at, avatar: https(card.querySelector("img")?.getAttribute("src")) },
    text: string(card.querySelector<HTMLElement>("[lang]")?.innerText, 1_000),
  };
}

/** One draft or scheduled post. X's own composer opens the ones with more than words. */
function unsent(item: Json) {
  const asked = item.tweet_create_request ?? {};
  const id = string(item.rest_id, 20);
  const to = item.replied_tweet_results;
  if (!id) return [];
  const words = string(asked.status, 4_000);
  const known = /^(__typename|status|attachment_url|in_reply_to_status_id|exclude_reply_user_ids|auto_populate_reply_metadata)$/;
  return [{
    id, text: words, at: number(item.scheduling_info?.execute_at),
    state: string(item.scheduling_info?.state, 40), reply: string(to?.rest_id ?? asked.in_reply_to_status_id, 20),
    handle: string(to?.result?.core?.user_results?.result?.core?.screen_name, 20), quote: /\/status\/(\d{1,20})/.exec(string(asked.attachment_url))?.[1] ?? "",
    plain: words === string(asked.status, 4_001) && Object.entries(asked).every(([key, value]) => known.test(key) || value === null || value === false || (Array.isArray(value) && !value.length)),
  }];
}

const lists = (key: string, find: (data: Json) => unknown) => (data: Json, _: NetResponse) => {
  const found = find(data);
  if (!Array.isArray(found)) return;
  const known = found.flatMap(unsent);
  let room = RECORD_MAX - 1_000;
  const posts = known.slice(0, 100).filter(post => (room -= bytes(post)) > 0);
  info(key, { posts, more: posts.length < known.length });
};

/** The composer, drafts and scheduled posts. */
export const writing: Area = {
  values: {
    draftPostsQuery: lists("unsent", data => data.viewer_v2?.draft_list?.response_data),
    scheduledPostsQuery: lists("scheduled", data => data.viewer_v2?.scheduled_tweet_list),
  },
  writes: ["/CreateTweet", "/scheduleTweetCreateMutation", "/scheduleTweetUpdateMutation", "/deleteScheduledTweetMutation", "/saveDraftTweetCreateMutation", "/saveDraftTweetUpdateMutation", "/deleteDraftTweetsMutation"],
  views: {
    editorState: (doc, owner) => editorState(doc, owner),
    prepared: (_, token) => Number(prepared?.token === token && prepared.matches()),
    /** 1 for rejection, 2 for a duplicate, 0 when no single refusal is proven. */
    postRefusal: (_, token) => sent.token === token ? sent.refusal : 0,
    /** How many posts of a thread X has taken, and one more when that was all of it. */
    sent: (_, token) => (sent.token === token ? sent.ids.length + Number(sent.whole) : 0),
  },
  forget,
  commands: { preparePost, sendPost },
};
