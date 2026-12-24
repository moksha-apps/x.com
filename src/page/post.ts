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
  following: boolean | null;
}

export interface Media {
  type: "photo" | "video" | "gif";
  image: string;
  width: number;
  height: number;
  alt: string;
  video?: string;
  ms?: number;
  /** Every size X offers, the smallest first. `size` is the shorter side. */
  films?: { url: string; size: number }[];
}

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
  media: Media[];
  quote?: Post | { gone: true };
  card?: { title: string; site: string; url: string; image: string; large: boolean };
  replyTo?: string;
  parent?: string;
  thread?: string;
  repostedBy?: string;
  context?: string;
  /** The person keeps this post at the top of their profile. */
  pinned?: boolean;
  ad?: boolean;
  sensitive?: boolean;
  ai?: boolean;
  note?: string;
  article?: { title: string; image: string; preview: string };
  noReplies?: boolean;
  /** The reader gets no more notifications about this conversation. */
  quieted?: boolean;
  /** The author keeps this post at the top of their profile, wherever it is read. `pinned` is only set there. */
  kept?: boolean;
  /** X's name for who can reply. Absent when everyone can. */
  audience?: string;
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

export function author(result: any): Author | null {
  const handle = string(result?.core?.screen_name, 20);
  if (!handle || typeof result.rest_id !== "string") return null;
  const type = result.verification?.verified_type;
  const verified = type === "Business" ? "business" : type === "Government" ? "government"
    : result.verification?.is_blue_verified === true ? "blue" : "";
  return {
    id: result.rest_id,
    name: string(result.core.name, 80) || handle,
    handle,
    avatar: https(result.avatar?.image_url),
    verified,
    square: result.profile_image_shape === "Square",
    badge: https(result.identity_profile_labels_highlighted_label?.label?.badge?.url),
    locked: result.privacy?.protected === true,
    following: flag(result.relationship_perspectives?.following),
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
function compose(raw: string, from: number, to: number, cuts: Cut[]): { text: string; spans: Span[] } {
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
export function bio(result: Json): { text: string; spans: Span[] } {
  const raw = string(result.profile_bio?.description, 1_000);
  const set = result.profile_bio?.entities?.description ?? {};
  return compose(raw, 0, Array.from(raw).length,
    cutsOf(raw, list(set.urls), list(set.user_mentions), [...list(set.hashtags), ...list(set.symbols)], () => false));
}

const TEXT_MAX = 700;

function media(tweet: Json): Media[] {
  return list(tweet.media_entities2).slice(0, 4).flatMap(item => {
    const image = https(item.media_url_https);
    if (!image || !image.startsWith("https://pbs.twimg.com/")) return [];
    const base: Media = {
      type: item.type === "photo" ? "photo" : item.type === "animated_gif" ? "gif" : "video",
      image,
      width: number(item.original_info?.width) || 16,
      height: number(item.original_info?.height) || 9,
      alt: string(item.ext_alt_text, 1000),
    };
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
    return [{ ...base, ...(chosen ? { video: https(chosen.url), films } : {}), ms: number(item.video_info?.duration_millis) }];
  });
}

function card(tweet: Json): Post["card"] {
  const legacy = tweet.card?.legacy;
  if (!legacy || !Array.isArray(legacy.binding_values)) return undefined;
  const values = new Map<string, Json>(list(legacy.binding_values).map(entry => [string(entry.key), entry.value ?? {}]));
  const title = string(values.get("title")?.string_value, 140);
  const target = list(tweet.url_entities).at(-1);
  const url = https(target?.expanded_url) || https(legacy.url);
  if (!title || !url) return undefined;
  const large = legacy.name !== "summary";
  const image = ["photo_image_full_size_large", "summary_photo_image_large", "player_image_large", "thumbnail_image_large", "thumbnail_image"]
    .map(key => https(values.get(key)?.image_value?.url)).find(Boolean) ?? "";
  return { title, site: string(values.get("vanity_url")?.string_value ?? values.get("domain")?.string_value, 60), url, image, large: large && !!image };
}

/** `full` keeps the whole of a long post, for its own page. */
export function post(result: any, options: { full?: boolean; nested?: boolean } = {}): Post | null {
  const outer = unwrap(result);
  if (!outer) return null;
  const inner = options.nested ? null : unwrap(outer.legacy?.retweeted_status_results?.result);
  const tweet = inner ?? outer;
  const by = author(tweet.core?.user_results?.result);
  if (!by) return null;

  const details = tweet.details;
  const note = tweet.note_tweet?.note_tweet_results?.result;
  const long = typeof note?.text === "string" && note.text.length > 0;
  const quoted = tweet.quoted_tweet_results?.result;
  const quotedId = string(tweet.legacy?.quoted_status_permalink?.expanded) || string(unwrap(quoted)?.rest_id);
  const hidden = (url: Json) => !!quotedId && /\/status\/(\d+)/.exec(string(url.expanded_url, 600))?.[1] === /(\d+)\/?$/.exec(quotedId)?.[1];
  let composed: { text: string; spans: Span[] };
  if (long && options.full) {
    const text = note.text.slice(0, 12_000);
    const set = note.entity_set ?? {};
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
  if (cut) composed = { text: composed.text.slice(0, max).trimEnd() + "…", spans: composed.spans.filter(span => span.end <= max) };

  const counts = tweet.counts ?? {};
  const attached = media(tweet);
  const value: Post = {
    id: tweet.rest_id,
    author: by,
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
  if (inner) value.repostedBy = author(outer.core?.user_results?.result)?.name ?? "";
  const parent = string(tweet.reply_to_results?.rest_id, 20);
  if (parent) value.parent = parent;
  const replyTo = string(tweet.reply_to_user_results?.result?.core?.screen_name, 20);
  if (replyTo) value.replyTo = replyTo;
  const conversation = string(tweet.legacy?.conversation_id_str, 20);
  if (conversation) value.thread = conversation;
  if (tweet.legacy?.possibly_sensitive === true) value.sensitive = true;
  if (tweet.content_disclosure?.ai_generated_disclosure?.has_ai_generated_media === true) value.ai = true;
  const community = string(tweet.birdwatch_pivot?.note?.summary?.text ?? tweet.birdwatch_pivot?.subtitle?.text, 500);
  if (community) value.note = community;
  if (list(outer === tweet ? result?.limited_action_results?.limited_actions : []).some(action => action.limited_action_type === "Reply")) value.noReplies = true;
  if (tweet.conversation_muted === true) value.quieted = true;
  const kept = tweet.core?.user_results?.result?.pinned_items?.tweet_ids_str;
  if (Array.isArray(kept) && kept.includes(tweet.rest_id)) value.kept = true;
  const audience = string(details.conversation_control?.policy, 40);
  if (audience) value.audience = audience;
  if (!options.nested && quoted) value.quote = post(quoted, { nested: true }) ?? { gone: true };
  else if (!options.nested && quotedId) value.quote = { gone: true };
  const article = tweet.article?.article_results?.result;
  if (article && string(article.title)) {
    value.article = {
      title: string(article.title, 160), preview: string(article.preview_text, 200),
      image: https(article.cover_media?.media_info?.original_img_url),
    };
  }
  if (!attached.length && !value.article) {
    const preview = card(tweet);
    if (preview) value.card = preview;
  }
  return value;
}
