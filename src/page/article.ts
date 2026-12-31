import type { Json } from "./area.ts";
import { author, https, number, post, string, type Span } from "./post.ts";
import { accept, info } from "./store.ts";
import type { Row } from "./timeline.ts";

const TYPES: Record<string, string> = {
  unstyled: "text", "header-one": "title", "header-two": "title", "header-three": "heading",
  "unordered-list-item": "bullet", "ordered-list-item": "number", blockquote: "quote",
};
const STYLES: Record<string, Span["kind"]> = { Bold: "bold", Italic: "italic" };

/** How many rows go to the applet at once. */
const PART = 100;

const picture = (info: Json | undefined) => {
  const image = https(info?.original_img_url);
  return image ? { image, ratio: Math.round(100 * (number(info?.original_img_width) / number(info?.original_img_height) || 1.5)) / 100 } : null;
};

/** The things that stand between the words. `other` is one this version cannot draw. */
function inset(entity: Json | undefined, pictures: Map<string, Json>): Json[] {
  const data = entity?.data ?? {};
  switch (entity?.type) {
    case "DIVIDER": return [{ type: "line" }];
    case "TWEET": return /^\d{1,20}$/.test(data.tweet_id) ? [{ type: "post", id: data.tweet_id }] : [{ type: "other" }];
    case "MARKDOWN": {
      const text = string(data.markdown, 12_000);
      const code = /^```[^\n]*\n([\s\S]*?)\n?```\s*$/.exec(text)?.[1];
      return [{ type: "code", text: code ?? text }];
    }
    case "MEDIA": return (data.media_items ?? []).map((item: Json) => {
      const shown = picture(pictures.get(item.media_id));
      return shown ? { type: "picture", text: string(data.caption, 400), ...shown } : { type: "other" };
    });
    default: return [{ type: "other" }];
  }
}

/** How many answers about one post are told together. */
const COPIES = 4;

/**
 * The posts inside an article, by the article they belong to. X asks for each on its own, and answers can come in another
 * order. So the applet gets the last few of them with their times, and chooses as it does for posts from anywhere else.
 */
const inside = new Map<string, Map<string, Json[]>>();
const telling = new Map<string, number>();
export const forgetArticles = () => { inside.clear(); telling.clear(); };

/** Posts arrive within a moment of each other, so they are told together. */
function tell(id: string) {
  clearTimeout(telling.get(id));
  telling.set(id, window.setTimeout(() => {
    telling.delete(id);
    info(`embeds:${id}`, { posts: [...inside.get(id)?.values() ?? []].flat() });
  }, 250));
}

/** Reads the parts of an article. X counts their places as JavaScript does, on the text as it is. */
export function article(id: string, result: any) {
  const content = result?.article?.article_results?.result;
  if (!/^\d{1,20}$/.test(id)) return;
  // Who may read the author now counts for all of the article, also when X left its words out.
  const by = author(result?.core?.user_results?.result);
  if (!Array.isArray(content?.content_state?.blocks)) { if (by) info(`article:${id}`, { author: by }); return; }
  const entities = new Map<string, Json>((content.content_state.entity_map ?? []).map((entry: Json) => [String(entry.key), entry.value]));
  const pictures = new Map<string, Json>((content.media_entities ?? []).map((entry: Json) => [entry.media_id, entry.media_info]));
  let count = 0;
  const parts = content.content_state.blocks.flatMap((block: Json): Json[] => {
    const text = string(block.text, 12_000);
    count = block.type === "ordered-list-item" ? count + 1 : 0;
    // A block that points at nothing is left from something its author took out.
    if (block.type === "atomic" && !block.entity_ranges?.length) return [];
    if (block.type === "atomic") return inset(entities.get(String(block.entity_ranges?.[0]?.key)), pictures);
    if (!text.trim()) return [];
    const spans: Span[] = [
      ...(block.entity_ranges ?? []).flatMap(({ key, offset, length }: Json) => {
        const to = https(entities.get(String(key))?.data?.url);
        return to ? [{ start: offset, end: offset + length, kind: "link", to }] : [];
      }),
      ...(block.data?.urls ?? []).map((url: Json) => ({ start: url.from_index, end: url.to_index, kind: "link", to: /^https?:/.test(url.text) ? url.text : `https://${url.text}` })),
      ...(block.data?.mentions ?? []).map((name: Json) => ({ start: name.from_index, end: name.to_index, kind: "mention", to: string(name.text, 20).replace(/^@/, "") })),
      ...(block.inline_style_ranges ?? []).flatMap(({ style, offset, length }: Json) => (STYLES[style] ? [{ start: offset, end: offset + length, kind: STYLES[style] }] : [])),
    ];
    return [{ type: TYPES[block.type] ?? "text", text, spans, ...(count ? { count } : {}) }];
  });
  const rows: Row[] = parts.map((data: Json, at: number) => ({ key: `block-${at}`, kind: "block", group: "", data }));

  // Read again, X does not send the posts it still has.
  const known = inside.get(id);
  inside.delete(id);
  inside.set(id, new Map(parts.flatMap((part: Json) => (part.type === "post" ? [[part.id, known?.get(part.id) ?? []]] : []))));
  tell(id);
  if (inside.size > 6) inside.delete(inside.keys().next().value!);
  const cover = picture(content.cover_media_results?.result?.media_info);
  info(`article:${id}`, {
    ...(by && { author: by }), title: string(content.title, 300), ...cover, at: 1_000 * number(content.metadata?.first_published_at_secs),
    // The time a person takes for as many words.
    minutes: Math.max(1, Math.round(string(content.plain_text, 200_000).split(/\s+/).length / 230)),
  });
  for (let at = 0; at === 0 || at < rows.length; at += PART) {
    accept(`article:${id}`, { rows: rows.slice(at, at + PART), top: 0n, bottom: 0n, low: 0n, more: at + PART < rows.length, append: at > 0, into: "" }, at === 0);
  }
}

/** Keeps a post that an article shows. */
export function embed(result: any) {
  const shown = post(result, { nested: true });
  if (!shown) return;
  for (const [id, posts] of inside) {
    const told = posts.get(shown.id);
    if (!told) continue;
    posts.set(shown.id, [...told, shown].sort((one, other) => (one.asked ?? 0) - (other.asked ?? 0)).slice(-COPIES));
    tell(id);
  }
}
