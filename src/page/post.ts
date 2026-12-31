import { asked, learn } from "./holders.ts";

/** Reads one post out of X's replies into the small record the screens draw. */
type Json = Record<string, any>;

export interface Span {
  start: number;
  end: number;
  kind: "link" | "mention" | "tag" | "bold" | "italic";
  to?: string;
}

export interface Author {
  id: string;
  name: string;
  handle: string;
  avatar: string;
  verified: "" | "blue" | "business" | "government";
  square: boolean;
  badge: string;
  locked: boolean;
  /** X says that anybody can read this person's posts. False when it does not say. */
  open: boolean;
  following: boolean | null;
  /** The rest of how the reader stands to them, as far as this answer says. */
  requested?: boolean;
  back?: boolean;
  muting?: boolean;
  blocking?: boolean;
  blocked?: boolean;
  /** When X was asked for this answer. */
  asked?: number;
  /** What X did not send of the name, picture and seals. An empty one that it did send is not in here. */
  gaps?: string[];
}

export interface Media {
  type: "photo" | "video" | "gif";
  image: string;
  width: number;
  height: number;
  alt: string;
  downloadBlocked?: boolean;
  /** X says that a copy may be kept. Without a word from X this is missing, which means no. */
  downloadable?: boolean;
  video?: string;
  ms?: number;
  /** Every size X offers, the smallest first. `size` is the shorter side. */
  films?: { url: string; size: number }[];
  /** The playlist that names a video's captions. */
  stream?: string;
}

export interface Words {
  text: string;
  spans: Span[];
}

export interface Poll {
  choices: { label: string; count: number; image?: string }[];
  ends: number;
  /** Nobody can vote any more, and X has counted everything. */
  final: boolean;
  /** The choice of the reader, counted from 1, or 0 before a vote. */
  chosen: number;
}

/** A post nobody can read here. X can say that its author deleted it or limits who sees it. */
export interface Lost { gone: true; why?: "deleted" | "limited" }

export interface Post {
  id: string;
  author: Author;
  at: number;
  text: string;
  spans: Span[];
  more?: boolean;
  counts: { reply: number; repost: number; like: number; quote: number; bookmark: number; view: number };
  liked: boolean | null;
  reposted: boolean | null;
  saved: boolean | null;
  /** When X was asked for it, in ms. */
  asked?: number;
  /** X may omit these fields. Never infer permission from the post date. */
  editableUntil?: number;
  edited?: boolean;
  media: Media[];
  quote?: Post | Lost;
  /** `ratio` is how much wider than high its picture is. */
  card?: { title: string; site: string; url: string; image: string; large: boolean; ratio: number };
  poll?: Poll;
  replyTo?: string;
  replyToId?: string;
  parent?: string;
  thread?: string;
  threadExcluded?: boolean;
  repostedBy?: string;
  context?: string;
  /** What the context is about: "pin", or the number of the community the post is in. */
  contextOf?: string;
  /** The person keeps this post at the top of their profile. */
  pinned?: boolean;
  ad?: boolean;
  sensitive?: boolean;
  ai?: boolean;
  /** What other readers added to the post. */
  note?: Words & { id: string };
  article?: { title: string; image: string; preview: string; canFollow?: boolean };
  /** The text in the reader's language, and the language it was written in. */
  translation?: Words & { from: string; more?: boolean };
  /** X offers to explain this post. */
  explained?: boolean;
  noReplies?: boolean;
  /** The reader gets no more notifications about this conversation. */
  quieted?: boolean;
  /** The author keeps this post at the top of their profile, wherever it is read. `pinned` is only set there. */
  kept?: boolean;
  /** X's name for who can reply. Absent when everyone can. */
  audience?: string;
  /** Nothing that X says about the post keeps anybody from reading it. */
  anyone?: boolean;
  /** The same for a post that someone reposted. Who did that may not be for everybody. */
  free?: boolean;
}

export const string = (value: unknown, max = 300) => (typeof value === "string" ? value.slice(0, max) : "");
export const number = (value: unknown) => {
  const parsed = typeof value === "string" ? Number(value) : value;
  return typeof parsed === "number" && Number.isFinite(parsed) && parsed >= 0 ? parsed : 0;
};
export const flag = (value: unknown) => (typeof value === "boolean" ? value : null);
export const https = (value: unknown) => (typeof value === "string" && value.startsWith("https://") ? value.slice(0, 600) : "");
const list = (value: unknown): Json[] => (Array.isArray(value) ? value.filter(item => item && typeof item === "object") : []);

const NAMED: Record<string, string> = { "&amp;": "&", "&lt;": "<", "&gt;": ">", "&quot;": '"', "&#39;": "'" };

/** Unwraps limited-visibility results. A tombstone or removed post answers null. */
export function unwrap(result: any): Json | null {
  const tweet = result?.__typename === "TweetWithVisibilityResults" ? result.tweet : result;
  return tweet && typeof tweet.rest_id === "string" && /^\d{1,20}$/.test(tweet.rest_id) && tweet.details ? tweet : null;
}

/** Why there is no post in `result`. Only X's own word counts, and any other word leaves it open. */
export function lost(result: any): Lost {
  const words = string(result?.tombstone?.text?.text);
  const why = result?.__typename === "TweetTombstone" && /\bdeleted by (the|its) (post |tweet )?author\b/i.test(words) ? "deleted"
    : result?.__typename === "TweetTombstone" && /\blimits who can (view|see)\b/i.test(words) || result?.__typename === "TweetUnavailable" && result.reason === "Protected" ? "limited" : undefined;
  return why ? { gone: true, why } : { gone: true };
}

/** Parts of a post that only some people get to read. */
const CLOSED = /communit|exclusiv|trusted|super_follow|subscri|scopes/i;
const anyone = (result: any, by: Author) =>
  result?.__typename === "Tweet" && by.open && ![...Object.entries(result), ...Object.entries(result.legacy ?? {})].some(([name, value]) => !!value && CLOSED.test(name));

/** Follows a path into an answer. Null says that X sent nothing there on purpose, and undefined that it left it out. */
export const within = (value: any, ...path: string[]) => path.reduce((at, name) => (at === null || at === undefined ? at : at[name]), value);

/** The names of what X left out of an answer. What it sent as empty is an answer too. */
export const missed = (fields: Record<string, unknown>) => Object.keys(fields).filter(name => fields[name] === undefined);

export function author(result: any): Author | null {
  const handle = string(result?.core?.screen_name, 20);
  if (!handle || typeof result.rest_id !== "string") return null;
  const type = result.verification?.verified_type ?? result.legacy?.verified_type;
  const verified = type === "Business" ? "business" : type === "Government" ? "government"
    : (result.verification?.is_blue_verified ?? result.is_blue_verified) === true ? "blue" : "";
  learn(result.rest_id, handle);
  const stands = result.relationship_perspectives ?? {};
  const said = {
    requested: result.follow_request_sent, back: stands.followed_by, muting: stands.muting, blocking: stands.blocking, blocked: stands.blocked_by,
    asked: asked() || undefined,
  };
  // An object with no label in it is how X says that somebody has none.
  const label = result.identity_profile_labels_highlighted_label;
  const gaps = missed({
    name: result.core.name, avatar: within(result, "avatar", "image_url"),
    verified: type ?? result.verification?.is_blue_verified ?? result.is_blue_verified,
    square: result.profile_image_shape, badge: label?.label ? within(label, "label", "badge", "url") : label,
  });
  return {
    id: result.rest_id,
    name: string(result.core.name, 80) || handle,
    handle,
    avatar: https(result.avatar?.image_url),
    verified,
    square: result.profile_image_shape === "Square",
    badge: https(label?.label?.badge?.url),
    locked: result.privacy?.protected === true,
    open: result.privacy?.protected === false,
    following: flag(stands.following),
    ...Object.fromEntries(Object.entries(said).filter(([, value]) => typeof value === "boolean" || typeof value === "number")),
    ...(gaps.length ? { gaps } : {}),
  };
}

interface Cut {
  start: number;
  end: number;
  text: string;
  kind?: Span["kind"];
  to?: string;
}

/**
 * X counts offsets in code points of the escaped text. Replaces short links with what they show,
 * drops the link that only stands for attached media or the quoted post, and answers offsets into
 * the finished string.
 */
function compose(raw: string, from: number, to: number, cuts: Cut[]): Words {
  const points = Array.from(raw);
  const spans: Span[] = [];
  let text = "";
  const take = (start: number, end: number) => {
    text += points.slice(start, end).join("").replace(/&(?:amp|lt|gt|quot|#39);/g, name => NAMED[name] ?? name);
  };
  let at = from;
  for (const cut of [...cuts].sort((a, b) => a.start - b.start)) {
    if (cut.start < at || cut.end > to || cut.end <= cut.start) continue;
    take(at, cut.start);
    const start = text.length;
    text += cut.text;
    if (cut.kind && text.length > start) {
      spans.push({ start, end: text.length, kind: cut.kind, ...(cut.to ? { to: cut.to } : {}) });
    }
    at = cut.end;
  }
  take(at, to);
  const trimmed = text.trimEnd();
  return { text: trimmed, spans: spans.filter(span => span.end <= trimmed.length) };
}

function cutsOf(raw: string, urls: Json[], mentions: Json[], tags: Json[], hidden: (url: Json) => boolean): Cut[] {
  const points = Array.from(raw);
  const cuts: Cut[] = [];
  const add = (entity: Json, make: (shown: string) => Omit<Cut, "start" | "end"> | null, first: string) => {
    const [start, end] = Array.isArray(entity.indices) ? entity.indices : [];
    if (!Number.isInteger(start) || !Number.isInteger(end)) return;
    const shown = points.slice(start, end).join("");
    // An offset that does not land on what it names would colour the wrong words.
    if (!shown.toLowerCase().startsWith(first)) return;
    const cut = make(shown);
    if (cut) cuts.push({ start, end, ...cut });
  };
  for (const url of urls) {
    add(url, () => hidden(url) ? { text: "" } : https(url.expanded_url) || string(url.expanded_url).startsWith("http://")
      ? { text: string(url.display_url, 80) || string(url.expanded_url, 80), kind: "link", to: string(url.expanded_url, 600) } : null, "http");
  }
  for (const mention of mentions) {
    add(mention, shown => ({ text: shown, kind: "mention", to: string(mention.screen_name, 20) }), "@");
  }
  for (const tag of tags) add(tag, shown => ({ text: shown, kind: "tag", to: shown }), "");
  return cuts;
}

/** A person's own words about themselves, with the same links a post has. */
export function bio(result: Json): Words {
  const raw = string(result.profile_bio?.description, 1_000);
  const set = result.profile_bio?.entities?.description ?? {};
  return compose(raw, 0, Array.from(raw).length,
    cutsOf(raw, list(set.urls), list(set.user_mentions), [...list(set.hashtags), ...list(set.symbols)], () => false));
}

const TEXT_MAX = 700;

/** A shorter text, with the links that are still in it. */
const shorten = ({ text, spans }: Words, max: number): Words =>
  text.length <= max ? { text, spans } : { text: text.slice(0, max).trimEnd() + "…", spans: spans.filter(span => span.end <= max) };

/** X's own translation comes with the post. Nothing has to be asked for. */
function translation(tweet: Json, full: boolean): Post["translation"] {
  const data = tweet.grok_translated_post_with_availability?.data;
  const whole = string(data?.translation, 12_000);
  if (!whole) return undefined;
  const raw = (!full && string(data.preview_translation, 2_000)) || whole;
  // The places of links are those in the whole text.
  const set = whole.startsWith(raw.replace(/(…|\.\.\.)$/, "")) ? data.entities ?? {} : {};
  const words = compose(raw, 0, Array.from(raw).length, cutsOf(raw, list(set.urls), list(set.user_mentions), [...list(set.hashtags), ...list(set.symbols)], () => false));
  const max = full ? 12_000 : TEXT_MAX;
  return { ...shorten(words, max), from: string(data.source_language, 12), more: raw.length < whole.length || words.text.length > max };
}

/** X shows the links of a note already shortened, and says where they lead. */
function note(tweet: Json): Post["note"] {
  const value = tweet.birdwatch_pivot?.subtitle;
  const text = string(value?.text, 2_000);
  if (!text) return undefined;
  const points = Array.from(text);
  const cuts = list(value.entities).flatMap(({ from_index: start, to_index: end, ref }): Cut[] =>
    https(ref?.url) && Number.isInteger(start) && Number.isInteger(end) ? [{ start, end, text: points.slice(start, end).join(""), kind: "link", to: https(ref.url) }] : []);
  return { ...compose(text, 0, points.length, cuts), id: /\/(\d+)$/.exec(string(tweet.birdwatch_pivot.destination_url))?.[1] ?? "" };
}

function media(items: Json[]): Media[] {
  return items.slice(0, 4).flatMap(item => {
    const image = https(item.media_url_https);
    if (!image || !image.startsWith("https://pbs.twimg.com/")) return [];
    const base: Media = {
      type: item.type === "photo" ? "photo" : item.type === "animated_gif" ? "gif" : "video",
      image,
      width: number(item.original_info?.width) || 16,
      height: number(item.original_info?.height) || 9,
      alt: string(item.ext_alt_text, 1000),
    };
    if (item.allow_download_status?.allow_download === false || item.is_downloadable === false) base.downloadBlocked = true;
    else if (item.allow_download_status?.allow_download === true || item.is_downloadable === true) base.downloadable = true;
    if (base.type === "photo") return [base];
    const variants = list(item.video_info?.variants)
      .filter(variant => variant.content_type === "video/mp4" && https(variant.url).startsWith("https://video.twimg.com/"))
      .sort((a, b) => number(a.bitrate) - number(b.bitrate));
    // A phone-sized row needs no more than about 1 Mbps; the next one up covers posts with one variant.
    const chosen = variants.filter(variant => number(variant.bitrate) <= 1_300_000).at(-1) ?? variants[0];
    const films = variants.flatMap(variant => {
      const side = /\/(\d+)x(\d+)\//.exec(variant.url);
      return side ? [{ url: https(variant.url), size: Math.min(Number(side[1]), Number(side[2])) }] : [];
    });
    const stream = list(item.video_info?.variants).map(variant => variant.content_type === "application/x-mpegURL" ? https(variant.url) : "")
      .find(url => url.startsWith("https://video.twimg.com/"));
    return [{ ...base, ...(chosen ? { video: https(chosen.url), films } : {}), ...(stream ? { stream } : {}), ms: number(item.video_info?.duration_millis) }];
  });
}

/** What X hangs on a post: a poll, or a link with its title and picture. */
function attachment(tweet: Json): Pick<Post, "card" | "poll"> & { media?: Media[] } {
  const legacy = tweet.card?.legacy;
  const values = new Map<string, Json>(list(legacy?.binding_values).map(entry => [string(entry.key), entry.value ?? {}]));
  const say = (key: string, max?: number) => string(values.get(key)?.string_value, max);
  const picture = (key: string) => values.get(key)?.image_value ?? {};
  if (/(^|:)poll/.test(string(legacy?.name))) {
    const choices = [1, 2, 3, 4].flatMap(at => {
      const label = say(`choice${at}_label`, 60);
      const image = https(picture(`choice${at}_image_large`).url) || https(picture(`choice${at}_image`).url);
      return label || image ? [{ label, count: number(say(`choice${at}_count`)), ...(image ? { image } : {}) }] : [];
    });
    const poll = { choices, ends: Date.parse(say("end_datetime_utc")) || 0, final: values.get("counts_are_final")?.boolean_value === true, chosen: number(say("selected_choice")) };
    return choices.length > 1 ? { poll } : {};
  }
  if (say("unified_card", 20_000)) return unified(say("unified_card", 20_000));
  // A Space comes with its number alone.
  if (/(^|:)audiospace$/.test(string(legacy?.name)) && /^[A-Za-z0-9]{8,20}$/.test(say("id")))
    return { card: { title: "Listen to this Space", site: "x.com", url: `https://x.com/i/spaces/${say("id")}`, image: "", large: false, ratio: 1 } };
  const title = say("title", 140);
  const url = https(list(tweet.url_entities).at(-1)?.expanded_url) || https(legacy?.url);
  if (!title || !url) return {};
  const found = ["photo_image_full_size_large", "summary_photo_image_large", "player_image_large", "thumbnail_image_large", "thumbnail_image"].map(picture).find(value => https(value.url));
  const image = https(found?.url);
  return { card: { title, site: say("vanity_url", 60) || say("domain", 60), url, image, large: legacy.name !== "summary" && !!image, ratio: ratio(found) } };
}

const ratio = (size?: Json) => Math.round(100 * (number(size?.width) / number(size?.height) || 1.91)) / 100;

/** The newer card, mostly of ads. X describes its parts in a text of its own. */
function unified(text: string): ReturnType<typeof attachment> {
  let value: Json;
  try { value = JSON.parse(text); } catch { return {}; }
  const parts = Object.values(value.component_objects ?? {}).map((part: any) => part?.data ?? {});
  const said = parts.find(part => part.title?.content);
  const shown = parts.map(part => value.media_entities?.[part.id ?? part.media_list?.[0]?.id]).find(Boolean);
  const target = value.destination_objects?.[parts.find(part => part.destination)?.destination]?.data?.url_data;
  const film = shown && shown.type !== "photo" ? media([shown]) : [];
  const image = film.length ? "" : https(shown?.media_url_https);
  const url = https(target?.url);
  // An ad without words has an unseen character for a title.
  const title = string(said?.title.content, 140).replace(/[\u200b\s]+/g, " ").trim();
  const site = string(said?.subtitle?.content, 60).replace(/[\u200b\s]+/g, " ").trim() || string(target?.vanity, 60);
  return { ...(film.length ? { media: film } : {}), ...(url && (title || site || image) ? { card: { title, site, url, image, large: !!image, ratio: ratio(shown?.original_info) } } : {}) };
}

const validId = (id: unknown): id is string => typeof id === "string" && /^[1-9]\d{0,19}$/.test(id);

/** Every copy of each post and quote in the answer being read, by its ID. Null for a post that is read alone. */
let copies: Map<string, Post[]> | null = null;

/**
 * Reads one answer and then decides what holds for each post in it. X can send a post more than once and say more against
 * it in one place, and only one of the copies may stay in the list. So it is for anybody only when every copy says so, a
 * file may be kept only when every copy allows it, and what one copy keeps back holds for all. It makes no difference which
 * came first. [gone] names the posts that X sent a notice in place of, which are for nobody.
 */
export function together<T>(read: (gone: (id: string) => void) => T): T {
  const before = copies;
  const all = copies = new Map<string, Post[]>();
  const away = new Set<string>();
  try {
    const answer = read(id => away.add(id));
    // A notice in place of a quote names no post, but another copy of the post around it can.
    for (const same of all.values()) if (same.some(copy => copy.quote && "gone" in copy.quote)) {
      for (const { quote } of same) if (quote && "id" in quote) away.add(quote.id);
    }
    for (const [id, same] of all) agree(same, away.has(id));
    return answer;
  } finally { copies = before; }
}

function agree(all: Post[], gone: boolean) {
  const some = (test: (copy: Post) => unknown) => all.some(test);
  const [closed, sensitive, silent] = [gone || some(copy => !copy.anyone && !copy.free), some(copy => copy.sensitive), some(copy => copy.noReplies)];
  const [locked, blocking, blocked] = [some(copy => copy.author.locked), some(copy => copy.author.blocking), some(copy => copy.author.blocked)];
  /** How many copies allow each file, and none that refuses or says nothing. */
  const allowed = new Map<string, number>();
  if (!gone) for (const copy of all) {
    const refused = new Set(copy.media.filter(each => !each.downloadable).map(each => each.image));
    for (const image of new Set(copy.media.map(each => each.image))) if (!refused.has(image)) allowed.set(image, (allowed.get(image) ?? 0) + 1);
  }
  for (const copy of all) {
    if (closed) { delete copy.anyone; delete copy.free; }
    if (sensitive) copy.sensitive = true;
    if (silent) copy.noReplies = true;
    if (locked) Object.assign(copy.author, { locked, open: false });
    if (blocking) copy.author.blocking = true;
    if (blocked) copy.author.blocked = true;
    for (const each of copy.media) if (allowed.get(each.image) !== all.length) { delete each.downloadable; each.downloadBlocked = true; }
  }
}

/** `full` keeps the whole of a long post, for its own page. `met` is given whoever the answer tells of and the post does not. */
export function post(result: any, options: { full?: boolean; nested?: boolean; met?: Author[] } = {}): Post | null {
  const outer = unwrap(result);
  if (!outer) return null;
  const inner = options.nested ? null : unwrap(outer.legacy?.retweeted_status_results?.result);
  const tweet = inner ?? outer;
  const reposter = inner && author(outer.core?.user_results?.result);
  if (reposter) options.met?.push(reposter);
  const by = author(tweet.core?.user_results?.result);
  if (!by) return null;

  const details = tweet.details;
  const longer = tweet.note_tweet?.note_tweet_results?.result;
  const long = typeof longer?.text === "string" && longer.text.length > 0;
  const quoted = tweet.quoted_tweet_results?.result;
  const quotedId = string(tweet.legacy?.quoted_status_permalink?.expanded) || string(unwrap(quoted)?.rest_id);
  const article = tweet.article?.article_results?.result;
  const hidden = (url: Json) => !!article?.title && /^https?:\/\/(x|twitter)\.com\/i\/article\//.test(string(url.expanded_url)) || !!quotedId && /\/status\/(\d+)/.exec(string(url.expanded_url, 600))?.[1] === /(\d+)\/?$/.exec(quotedId)?.[1];
  let composed: Words;
  if (long && options.full) {
    const text = longer.text.slice(0, 12_000);
    const set = longer.entity_set ?? {};
    composed = compose(text, 0, Array.from(text).length, cutsOf(text, list(set.urls), list(set.user_mentions), [...list(set.hashtags), ...list(set.symbols)], hidden));
  } else {
    const raw = string(details.full_text, 4_000);
    const size = Array.from(raw).length;
    const range = Array.isArray(details.display_text_range) ? details.display_text_range : [];
    const from = Number.isInteger(range[0]) && range[0] >= 0 && range[0] <= size ? range[0] : 0;
    const to = Number.isInteger(range[1]) && range[1] >= from && range[1] <= size ? range[1] : size;
    composed = compose(raw, from, to, cutsOf(raw, list(tweet.url_entities), list(tweet.mention_entities),
      [...list(details.hashtag_entities), ...list(details.cashtag_entities)], hidden));
  }
  const max = options.nested ? 280 : options.full ? 12_000 : TEXT_MAX;
  const cut = composed.text.length > max;
  composed = shorten(composed, max);

  const counts = tweet.counts ?? {};
  const own = media(list(tweet.media_entities2));
  const extra = own.length || article?.title ? {} : attachment(tweet);
  const attached = extra.media ?? own;
  const value: Post = {
    id: tweet.rest_id,
    author: by,
    asked: asked() || undefined,
    at: number(details.created_at_ms),
    text: composed.text,
    spans: composed.spans.slice(0, 40),
    counts: {
      reply: number(counts.reply_count), repost: number(counts.retweet_count), like: number(counts.favorite_count),
      quote: number(counts.quote_count), bookmark: number(counts.bookmark_count), view: number(tweet.views?.count),
    },
    liked: flag(tweet.perspective?.favorited),
    reposted: flag(tweet.perspective?.retweeted),
    saved: flag(tweet.perspective?.bookmarked),
    media: attached,
  };
  // The link to attached media, a quote or a long post's own page says nothing the row does not show.
  if (attached.length || value.quote || quotedId || long) value.text = value.text.replace(/\s*https:\/\/t\.co\/\w+$/, "");
  if (cut || (long && !options.full)) value.more = true;
  if (inner) value.repostedBy = reposter?.name ?? "";
  const parent = tweet.reply_to_results?.rest_id ?? tweet.legacy?.in_reply_to_status_id_str;
  const legacyParent = tweet.legacy?.in_reply_to_status_id_str;
  const conversation = tweet.legacy?.conversation_id_str;
  if (validId(parent)) value.parent = parent;
  if (validId(conversation)) value.thread = conversation;
  if ((parent != null && !validId(parent)) || (legacyParent != null && legacyParent !== parent) ||
      (conversation != null && !validId(conversation)) || tweet.legacy?.is_quote_status === true ||
      tweet.legacy?.quoted_status_id_str || outer.legacy?.retweeted_status_results) value.threadExcluded = true;
  const answers = tweet.reply_to_user_results?.result;
  const replyTo = string(answers?.core?.screen_name, 20);
  if (replyTo) value.replyTo = replyTo;
  if (replyTo && validId(answers.rest_id)) value.replyToId = answers.rest_id;
  if (tweet.legacy?.possibly_sensitive === true) value.sensitive = true;
  if (tweet.content_disclosure?.ai_generated_disclosure?.has_ai_generated_media === true) value.ai = true;
  const added = options.nested ? undefined : note(tweet);
  if (added) value.note = added;
  const translated = options.nested ? undefined : translation(tweet, !!options.full);
  if (translated) value.translation = translated;
  if (tweet.grok_analysis_button === true) value.explained = true;
  if (list(outer === tweet ? result?.limited_action_results?.limited_actions : []).some(action => action.limited_action_type === "Reply")) value.noReplies = true;
  if (tweet.conversation_muted === true) value.quieted = true;
  const edits = tweet.edit_control;
  if (edits) {
    const revisions = edits.edit_tweet_ids;
    if (Array.isArray(revisions) && revisions.length > 1 && revisions.length <= 100 &&
        revisions.includes(tweet.rest_id) && revisions.some(id => id !== tweet.rest_id) &&
        revisions.every(id => typeof id === "string" && /^\d{1,20}$/.test(id))) {
      value.edited = true;
    }
    if (edits.is_edit_eligible === true && number(edits.edits_remaining) > 0) {
      const end = number(edits.editable_until_msecs);
      if (end > 0 && Number.isSafeInteger(end)) value.editableUntil = end;
    }
  }
  const kept = tweet.core?.user_results?.result?.pinned_items?.tweet_ids_str;
  if (Array.isArray(kept) && kept.includes(tweet.rest_id)) value.kept = true;
  const audience = string(details.conversation_control?.policy, 40);
  if (audience) value.audience = audience;
  if (anyone(inner ? outer.legacy.retweeted_status_results.result : result, by)) {
    if (inner) value.free = true;
    else value.anyone = true;
  }
  if (!options.nested && quoted) value.quote = post(quoted, { nested: true }) ?? lost(quoted);
  else if (!options.nested && quotedId) value.quote = { gone: true };
  if (article && string(article.title)) {
    const user = tweet.core.user_results.result;
    const relation = user.relationship_perspectives;
    const canFollow = by.following === false && relation?.blocking === false && relation.blocked_by === false
      && user.follow_request_sent === false && (by.open || by.locked);
    value.article = {
      canFollow: canFollow || undefined,
      title: string(article.title, 160), preview: string(article.preview_text, 200),
      image: https(article.cover_media_results?.result?.media_info?.original_img_url),
    };
  }
  if (extra.card) value.card = extra.card;
  if (extra.poll && !options.nested) value.poll = extra.poll;
  const same = copies?.get(value.id);
  if (same) same.push(value); else copies?.set(value.id, [value]);
  return value;
}
