import type { Command, NetResponse, PageRuntime, Step } from "@moksha/page";
import { aim, pick, type Area, type Call, type Json } from "../area.ts";
import { begin, settled } from "../evidence.ts";
import { images } from "../network.ts";
import { author, https, number, post, string } from "../post.ts";
import { source } from "../source.ts";
import { bytes, info, RECORD_MAX } from "../store.ts";

/*
 * X's own composer stays open on the hidden website while the reader writes. A chosen photo goes into it at once,
 * because it is only lent to the page that is open then. Everything else goes in just before it is sent.
 */

/** X fetches its menus and dialogs the first time they open. */
const SLOW = 8_000;
const DIALOG = '[role="dialog"]';
/** One for each post of a thread. */
const FIELD = `${DIALOG} textarea:not([aria-label="Description"])`;
const TILE = "li[data-media-tile]";
const GIFS = `${DIALOG} input[aria-label="Search for GIFs..."]`;
const PEOPLE = `${DIALOG} input[aria-label="Search people"]`;
/** Opens the search for people to tag. Its text turns into their names, so it is known by its picture. */
const TAG = `${DIALOG} button:not([aria-label]):has(svg[data-icon="icon-person"])`;
const TAGGED = `${DIALOG} [aria-label="Tagged people"] button`;
const ALT = `${DIALOG} textarea[aria-label="Description"]`;
const WHO = 'button[aria-label^="Who can reply:"]';

const all = <T extends Element>(css: string, root: ParentNode = document) => [...root.querySelectorAll<T>(css)];
const fields = () => all<HTMLTextAreaElement>(FIELD);
const inside = (css: string) => `${DIALOG} ${css}`;
const named = (name: string) => inside(`button[aria-label="${CSS.escape(name)}"]`);
const words = (element: Element) => (element.getAttribute("aria-label") || element.textContent || "").trim();
const labelled = (name: string) => all(`${DIALOG} button`).some(button => words(button) === name);

/** Everything X draws for one post of the thread: the largest block that holds only its field. */
function slot(index: number): Element | null {
  let block: Element | null = fields()[index] ?? null;
  while (block?.parentElement?.closest(DIALOG) && all(FIELD.slice(DIALOG.length), block.parentElement).length === 1) block = block.parentElement;
  return block;
}

const tiles = (index: number) => { const block = slot(index); return block ? all<HTMLElement>(TILE, block) : []; };
/** X gives each picture a name of its own while it holds it. */
const names = (index: number) => tiles(index).map(tile => tile.dataset.mediaTile ?? "");
const held = (id: string) => all<HTMLElement>(inside(TILE)).find(tile => tile.dataset.mediaTile === id);
const SENDS = "Will send on ";
const box = (at: number) => `${DIALOG} input[aria-label="Choice ${at + 1}"]`;
const choices = () => [0, 1, 2, 3].flatMap(at => document.querySelector<HTMLInputElement>(box(at)) ?? []).map(input => input.value);
/** X always draws its button to try again, and can be pressed there only after a failure. */
const RETRY = 'button[aria-label^="Retry"]:not([inert] *)';
const state = (tile: Element) =>
  tile.querySelector(RETRY) ? "failed" : tile.querySelector("progress") ? "busy" : "ready";

const press = (css: string, more: { nth?: number; text?: string } = {}): Step => ({
  op: "click", target: { css, ...more, ...(more.text === undefined ? {} : { exact: true }) }, timeoutMs: SLOW, force: true,
});
const type = (css: string, value: string, nth?: number): Step => ({ op: "fill", target: { css, ...(nth === undefined ? {} : { nth }) }, value, timeoutMs: SLOW });
const button = (text: string): Step => ({ op: "click", target: { css: `${DIALOG} button, [role="alertdialog"] button`, text, exact: true }, timeoutMs: SLOW });
/** X's toolbar works for the post that has the cursor. */
const cursor = (index: number): Step => ({ op: "focus", target: { css: FIELD, nth: index }, timeoutMs: SLOW });

interface Move extends Call {
  do: string;
  /** Which post of the thread. */
  index: number;
  /** X's name for the picture. */
  tile: string;
  texts: string[];
  text: string;
  files: string[];
  choices: string[];
  at: number;
}

interface Way { steps: Step[]; ok: () => boolean }

const english = (at: number, parts: Intl.DateTimeFormatOptions) => new Date(at).toLocaleString("en-US", parts);
const day = (at: number) => named(english(at, { weekday: "long", month: "long", day: "numeric", year: "numeric" }));
const months = (at: Date) => at.getFullYear() * 12 + at.getMonth();
/** The month X's calendar shows, as in "December 2026". */
function calendar(): Date | null {
  for (const element of all(inside("button"))) {
    const found = /^([A-Z][a-z]+) (\d{4})$/.exec(element.textContent?.trim() ?? "");
    const date = found ? new Date(`${found[1]} 1, ${found[2]}`) : null;
    if (date && !Number.isNaN(+date)) return date;
  }
  return null;
}

function turn(at: number): Step[] {
  const shown = calendar();
  if (!shown) return [];
  const by = months(new Date(at)) - months(shown);
  return Array.from({ length: Math.min(Math.abs(by), 24) }, () => press(named(by > 0 ? "Next month" : "Previous month")));
}

/** The ways to bring X's composer to what the reader made. None of them sends anything. */
const ways: Record<string, (move: Move) => Way> = {
  texts({ texts }) {
    const now = fields();
    const steps: Step[] = [];
    for (let extra = now.length; extra > texts.length; extra--) steps.push(press(named("Remove post"), { nth: all(named("Remove post")).length - 1 - (now.length - extra) }));
    texts.forEach((text, index) => {
      if (index >= now.length) steps.push(cursor(index - 1), press(named("Add another post")), { op: "wait", for: { target: { css: FIELD, nth: index }, state: "attached" }, timeoutMs: SLOW });
      if ((now[index]?.value ?? "") !== text) steps.push(type(FIELD, text, index));
    });
    return { steps, ok: () => { const held = fields(); return held.length === texts.length && texts.every((text, index) => held[index]!.value === text); } };
  },
  remove({ index }) {
    const target = slot(index)?.querySelector(`button[aria-label="Remove post"]`);
    const before = fields().length;
    if (!target) throw new Error("That post cannot be removed");
    return { steps: [press(named("Remove post"), { nth: all(named("Remove post")).indexOf(target) })], ok: () => fields().length === before - 1 };
  },
  attach({ index, files }) {
    const before = tiles(index).length;
    return {
      steps: [cursor(index), { op: "attachFiles", target: { css: `${DIALOG} input[type="file"][multiple]` }, files }],
      ok: () => tiles(index).length >= before + files.length,
    };
  },
  detach({ tile }) {
    const target = held(tile)?.querySelector('button[aria-label^="Remove"]');
    if (!target) throw new Error("The picture is gone");
    const css = inside(`${TILE} button[aria-label^="Remove"]`);
    return { steps: [press(css, { nth: all(css).indexOf(target) })], ok: () => !held(tile) };
  },
  retry({ tile }) {
    const target = held(tile)?.querySelector(RETRY);
    if (!target) throw new Error("There is nothing to try again");
    const css = inside(`${TILE} ${RETRY}`);
    return { steps: [press(css, { nth: all(css).indexOf(target) })], ok: () => { const now = held(tile); return !!now && state(now) !== "failed"; } };
  },
  /** Opens the words that describe a picture. The first time, X explains itself instead. */
  describing({ tile }) {
    const target = held(tile)?.querySelector('button[aria-label^="Edit"]');
    if (!target) throw new Error("The picture is gone");
    const css = inside(`${TILE} button[aria-label^="Edit"]`);
    return {
      steps: [press(css, { nth: all(css).indexOf(target) }), press(inside('[role="tab"][aria-label="Edit image description"]'))],
      ok: () => !!document.querySelector(ALT)?.checkVisibility() || labelled("Sure"),
    };
  },
  describe({ text }) {
    return { steps: [...(labelled("Sure") ? [button("Sure")] : []), type(ALT, text), button("Save")], ok: () => !document.querySelector(ALT) };
  },
  gifs({ index, text }) {
    const open = !!document.querySelector(GIFS);
    return { steps: [...(open ? [] : [cursor(index), press(named("Add GIF"))]), type(GIFS, text)], ok: () => document.querySelector<HTMLInputElement>(GIFS)?.value === text };
  },
  gif({ index, text }) {
    const before = tiles(index).length;
    return { steps: [press(inside(`button:has(> img[src="${CSS.escape(text)}"])`))], ok: () => tiles(index).length > before };
  },
  people({ index, text }) {
    const open = !!document.querySelector(PEOPLE);
    const nth = all(TAG).findIndex(opener => slot(index)?.contains(opener));
    if (!open && nth < 0) throw new Error("X does not offer this now");
    return { steps: [...(open ? [] : [press(TAG, { nth })]), type(PEOPLE, text)], ok: () => document.querySelector<HTMLInputElement>(PEOPLE)?.value === text };
  },
  tag({ text }) {
    const css = `${DIALOG} [role="option"]`;
    const at = all(css).findIndex(option => handle(option)?.toLowerCase() === text.toLowerCase());
    if (at < 0) throw new Error("That person is not offered");
    const before = all(TAGGED).length;
    return { steps: [press(css, { nth: at })], ok: () => all(TAGGED).length > before };
  },
  /** Takes back one of the tagged people, by the place they have in X's list. */
  untag({ index }) {
    const before = all(TAGGED).length;
    return { steps: [press(TAGGED, { nth: index })], ok: () => all(TAGGED).length < before };
  },
  /** Leaves the search for GIFs or people. */
  leave() {
    // The search lies over the composer, so its own button is the last of the two.
    const close = press(named("Close"), { nth: all(named("Close")).length - 1 });
    // X lets the search for people end with "Done" only when something was chosen.
    const chosen = all<HTMLButtonElement>(inside("button")).some(element => words(element) === "Done" && !element.disabled);
    const steps = document.querySelector(PEOPLE) && chosen ? [button("Done")] : document.querySelector(`${GIFS}, ${PEOPLE}`) ? [close] : [];
    return { steps, ok: () => !document.querySelector(`${GIFS}, ${PEOPLE}`) };
  },
  /** X offers people for a name that is being typed, so the word goes into its field for a while. */
  mention({ index, text }) {
    return { steps: [cursor(index), type(FIELD, text, index)], ok: () => fields()[index]?.value === text };
  },
  poll({ choices: wanted }) {
    const now = choices();
    if (!wanted.length) return { steps: now.length ? [press(named("Remove poll"))] : [], ok: () => !choices().length };
    const steps: Step[] = now.length ? [] : [cursor(0), press(named("Add poll"))];
    for (let extra = now.length; extra > wanted.length; extra--) steps.push(press(named(`Remove choice ${extra}`)));
    wanted.forEach((choice, at) => {
      if (at >= Math.max(2, now.length)) steps.push(press(named("Add choice")));
      if (now[at] !== choice) steps.push(type(box(at), choice));
    });
    return { steps, ok: () => choices().join("\n") === wanted.join("\n") };
  },
  /** Opens the days a poll can end on, or a post can be sent on. */
  days({ text }) {
    const css = inside("button");
    const found = all(css).find(element => (text === "poll" ? /^Ends / : /^(Schedule post|Will send on )/).test(words(element)));
    if (!found) throw new Error("X does not offer this now");
    return { steps: calendar() ? [] : [press(css, { nth: all(css).indexOf(found) })], ok: () => !!calendar() };
  },
  /** A poll ends at a quarter of an hour. */
  ends({ at }) {
    return {
      steps: [...turn(at), press(day(at)), press(`${DIALOG} [role="listbox"][aria-label="Time"] [role="option"]`, { text: english(at, { hour: "numeric", minute: "2-digit" }) }), button("Done")],
      ok: () => !calendar(),
    };
  },
  sends({ at }) {
    const time = new Date(at);
    const clock = [time.getHours(), time.getMinutes()].map(part => String(part).padStart(2, "0")).join(":");
    return {
      steps: [...turn(at), press(day(at)), type(`${DIALOG} input[aria-label="Enter a time"]`, clock), button(all(inside("button")).some(element => words(element) === "Update") ? "Update" : "Schedule")],
      ok: () => !calendar() && all(inside("button")).some(element => words(element).startsWith(SENDS)),
    };
  },
  audience({ text }) {
    const ok = () => document.querySelector(inside(WHO))?.getAttribute("aria-label") === `Who can reply: ${text}`;
    return { steps: ok() ? [] : [cursor(0), press(inside(WHO)), press('[role="menuitemradio"]', { text })], ok };
  },
};

/** The moves that are done, by the name each has of its own. Newest last. */
const done = new Set<string>();

function finish(name: string) {
  done.add(name);
  if (done.size > 60) done.delete(done.values().next().value!);
  return true;
}

const compose: Command<Move> = (_, move) => {
  if (!fields().length) throw new Error("The composer is not open");
  const { name } = aim(move.target);
  const { steps, ok } = ways[move.do]!(move);
  if (!steps.length && ok()) { finish(name); return { satisfied: true }; }
  return { steps, until: () => ok() && finish(name), deadlineMs: 14_000 };
};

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
const plain = (text: unknown) => String(text ?? "").replace(/\s+/g, " ").trim();

const sendPost: Command<Send> = (_, args) => {
  const { texts, media, reply, quote, at } = args;
  const token = aim(args.target).name;
  const label = (start: string) => all(inside("button")).map(words).find(name => name.startsWith(start)) ?? "";
  const fits = () => {
    const held = fields();
    if (args.pollEnd) {
      const remaining = args.pollEnd - Date.now();
      if (!args.poll.length || remaining < 300_000 || remaining > 604_800_000) return false;
    }
    return location.pathname + location.search === args.path && about(args) && destination(args)
      && texts.every(text => text.length <= 4_000)
      && held.length === texts.length && texts.every((text, index) => held[index]!.value === text
        && names(index).join() === media[index]!.join() && tiles(index).every(tile => state(tile) === "ready"))
      && choices().join("\n") === args.poll.join("\n")
      && (at ? Math.abs(Date.parse(label(SENDS).slice(SENDS.length).replace(" at ", " ")) / 1000 - at) < 60 : !label(SENDS))
      && (!args.audience || document.querySelector(inside(WHO))?.getAttribute("aria-label") === `Who can reply: ${args.audience}`);
  };
  if (!fits()) throw new Error("X's composer holds something else");
  const send = ["Post", "Post all", "Reply", "Schedule"].find(labelled);
  if (!send) throw new Error("X does not offer to send this");
  return {
    steps: [{ op: "click", target: { css: inside("button"), text: send, exact: true }, timeoutMs: 6_000 }],
    guard: (element: Element | null) => {
      if (!element || !fits()) return false;
      sent = { token, ids: [], posts: [], whole: false, refusal: 0 };
      begin({
        ...pick(args),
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
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 25_000,
  };
};

/** The last draft X kept. X leaves its composer with this answer too. */
let kept = "";

/** Closes X's composer and keeps what is in it among X's own drafts. */
const saveDraft: Command<Call & Aimed & { path: string; text: string; media: string[] }> = (_, args) => {
  const fits = () => location.pathname + location.search === args.path && about(args)
    && fields().length === 1 && plain(fields()[0]!.value) === plain(args.text) && names(0).join() === args.media.join();
  if (!fits()) throw new Error("X's composer holds something else");
  return {
    steps: [press(named("Close")), button("Save")],
    guard: (element: Element | null, completed: number) => {
      // X keeps the composer below its question.
      if (!element || !fits()) return false;
      if (completed === 1) begin({
        ...pick(args), by: ["/saveDraftTweetCreateMutation", "/saveDraftTweetUpdateMutation"],
        names: asked => plain(asked.post_tweet_request?.status) === plain(args.text),
        proof: data => {
          const taken = !!data?.drafttweet_v2_insert?.rest_id || data?.drafttweet_put === "Done";
          if (taken) kept = aim(args.target).name;
          return taken;
        },
      });
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
  };
};

const number20 = /^\d{1,20}$/;
/** The box beside one draft or scheduled post, once X's list is being edited. */
const tick = (id: string) => `${DIALOG} [role="checkbox"][aria-labelledby*="-${id}-"]`;

const deleteUnsent: Command<Call & { ids: string[]; scheduled: boolean }> = (_, args) => {
  const { ids, scheduled } = args;
  if (!ids.length || !ids.every(id => number20.test(id))) throw new Error("No such draft");
  const left = new Set(ids);
  return {
    steps: [button("Edit"), ...ids.map(id => press(tick(id))), button("Delete"),
      { op: "wait", for: { target: { css: `${DIALOG}, [role="alertdialog"]`, text: "Discard unsent posts" }, state: "attached" }, timeoutMs: SLOW },
      { op: "click", target: { css: '[role="alertdialog"] button, [role="dialog"] button', text: "Delete", exact: true, nth: -1 }, timeoutMs: SLOW }],
    guard: (element: Element | null, completed: number) => {
      if (!element) return false;
      if (completed < ids.length + 3) return true;
      begin({
        ...pick(args), by: scheduled ? "/deleteScheduledTweetMutation" : "/deleteDraftTweetsMutation",
        names: asked => (scheduled ? ids.includes(asked.scheduled_tweet_id) && (left.delete(asked.scheduled_tweet_id), true)
          : asked.draft_tweet_ids?.length === ids.length && ids.every(id => asked.draft_tweet_ids.includes(id))),
        proof: data => (scheduled ? data?.scheduledtweet_delete === "Done" && !left.size : data?.draft_tweets_batch_delete === "Done"),
      });
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 20_000,
  };
};

const handle = (option: Element) => /@(\w{1,15})/.exec(option.textContent ?? "")?.[1];

/** People X offers in one of its lists, without those it says cannot be chosen. Only the list itself has them. */
const offered = (options: Element[]) => options.flatMap(option => {
  const at = handle(option);
  if (!at || option.getAttribute("aria-disabled") === "true") return [];
  const name = all("span, div", option).filter(part => !part.children.length).map(part => part.textContent?.trim() ?? "").find(text => text && !text.startsWith("@"));
  return [{ id: at, handle: at, name: name || at, avatar: https(option.querySelector("img")?.getAttribute("src")) }];
}).slice(0, 10);

const form = () => document.querySelector(`${DIALOG} form`);
const shows = () => (new URLSearchParams(location.search).has("in_reply_to") ? form() : document.querySelector(`${DIALOG} article`) ?? form());

/** A reply inherits its target. Never switch to a different community selected on the site. */
function destination({ community = "", reply }: Send): boolean {
  if (community && (!reply || !/^\d{1,20}$/.test(community))) return false;
  const selected = source(form(), props => props.communityId);
  return selected === null || selected === community;
}

/** X's composer will answer and quote just these posts, and shows the reader's choice. Two posts can have the same author, so X's own numbers count. */
function about({ reply, quote, handle }: Aimed): boolean {
  const aims = (name: string) => source(form(), props => string(props[name], 20) || null) ?? "";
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

let open = false;

/** What only X's composer itself can say: how its pictures are doing, and what its searches found. */
function look(page: PageRuntime) {
  const now = location.pathname === "/compose/post" && fields().length > 0;
  if (now !== open) images(page, "composer", open = now);
  if (!now) return info("composer", { open: false });
  info("composer", {
    open: true, at: location.pathname + location.search, drafts: labelled("Drafts"), scheduled: all(inside("button")).some(element => words(element).startsWith(SENDS)),
    other: other(), texts: fields().map(field => field.value.slice(0, 4_000)),
    media: fields().map((_, index) => tiles(index).map(tile => ({ id: tile.dataset.mediaTile ?? "", state: state(tile), photo: !!tile.querySelector('img[alt^="Preview of"]') }))),
  });
  const search = document.querySelector<HTMLInputElement>(GIFS);
  if (search) info("gifs", { words: search.value, gifs: all<HTMLImageElement>(`${DIALOG} button > img[alt="GIF"]`).slice(0, 60).flatMap(picture => {
    const [, width = "1", height = "1"] = /([\d.]+)\s*\/\s*([\d.]+)/.exec(picture.parentElement!.style.aspectRatio) ?? [];
    const source = https(picture.getAttribute("src"));
    return source ? [{ source, ratio: Number(width) / Number(height) }] : [];
  }) });
  const people = document.querySelector<HTMLInputElement>(PEOPLE);
  if (people) return info("tagging", { words: people.value, people: offered(all(`${DIALOG} [role="option"]`)) });
  const list = document.querySelector('[role="listbox"][aria-label="People"]');
  const asked = fields().find(field => /^@\w{1,15}$/.test(field.value))?.value;
  if (list && asked) info(`mention:${asked}`, { people: offered(all('[role="option"]', list)) });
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
    compose: (_, name) => Number(done.has(name)),
    kept: (_, token) => Number(kept === token),
    /** 1 for rejection, 2 for a duplicate, 0 when no single refusal is proven. */
    postRefusal: (_, token) => sent.token === token ? sent.refusal : 0,
    /** How many posts of a thread X has taken, and one more when that was all of it. */
    sent: (_, token) => (sent.token === token ? sent.ids.length + Number(sent.whole) : 0),
  },
  commands: { compose, sendPost, saveDraft, deleteUnsent },
  look,
};
