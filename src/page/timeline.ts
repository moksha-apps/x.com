import { post, type Post } from "./post.ts";

type Json = Record<string, any>;

/** One line of a timeline, in the website's order. `key` names the occurrence, not the post. */
export interface Row {
  key: string;
  kind: "post" | "gone" | "more";
  post?: Post;
  /** The row continues the conversation above or below it, so their avatars are joined. */
  above?: boolean;
  below?: boolean;
  /** The first row of a conversation module or a post on its own. */
  group: string;
}

export interface Batch {
  rows: Row[];
  /** Sort position of the first row and of the place the next batch starts. */
  top: bigint;
  bottom: bigint;
  more: boolean;
}

const NODES_MAX = 4_000;

/** Finds the one `instructions` list in a reply without walking into the posts themselves. */
function instructions(root: unknown): Json[] | null {
  const queue: unknown[] = [root];
  let found: Json[] | null = null;
  for (let seen = 0; queue.length && seen < NODES_MAX; seen++) {
    const node = queue.shift();
    if (!node || typeof node !== "object" || Array.isArray(node)) continue;
    const list = (node as Json).instructions;
    if (Array.isArray(list)) {
      if (found) return null;
      found = list;
      continue;
    }
    queue.push(...Object.values(node));
  }
  return found;
}

const position = (value: unknown) => (typeof value === "string" && /^\d{1,20}$/.test(value) ? BigInt(value) : 0n);

function line(content: Json | undefined, key: string, group: string, focus: string): Row | null {
  if (!content) return null;
  if (content.__typename === "TimelineTimelineCursor") {
    return /ShowMore/.test(String(content.cursor_type)) ? { key, kind: "more", group } : null;
  }
  if (content.__typename !== "TimelineTweet") return null;
  const result = content.tweet_results?.result;
  const value = post(result, { full: !!focus && (result?.rest_id ?? result?.tweet?.rest_id) === focus });
  if (!value) return { key, kind: "gone", group };
  if (content.promotedMetadata) value.ad = true;
  const context = content.social_context?.text;
  if (typeof context === "string" && !value.repostedBy) value.context = context.slice(0, 120);
  return { key, kind: "post", post: value, group };
}

function entryRows(entry: Json, focus: string): Row[] {
  const key = String(entry.entry_id ?? "");
  const content = entry.content;
  if (!key || !content) return [];
  if (!Array.isArray(content.items)) {
    const row = line(content.itemContent ?? content, key, key, focus);
    return row ? [row] : [];
  }
  const rows = content.items.flatMap((item: Json) => {
    const row = line(item?.item?.itemContent ?? item?.item, String(item?.entry_id ?? ""), key, focus);
    return row && row.key ? [row] : [];
  }) as Row[];
  if (/Conversation/.test(String(content.display_type)) || /conversation/.test(key)) {
    rows.forEach((row, index) => {
      if (index > 0) row.above = true;
      if (index < rows.length - 1) row.below = true;
    });
  }
  return rows;
}

/** Reads one timeline reply, or null when it is not one this version understands. */
export function timeline(data: unknown, focus = ""): Batch | null {
  const steps = instructions(data);
  if (!steps) return null;
  const rows: Row[] = [];
  const seen = new Set<string>();
  let top = 0n;
  let bottom = 0n;
  let more = false;
  let known = false;
  const add = (entry: Json) => {
    const at = position(entry.sort_index);
    if (at > top) top = at;
    const content = entry.content;
    if (content?.__typename === "TimelineTimelineCursor" && /^(Top|Bottom)$/.test(content.cursor_type)) {
      if (content.cursor_type === "Bottom" && typeof content.value === "string") {
        more = true;
        bottom = at;
      }
      return;
    }
    for (const row of entryRows(entry, focus)) {
      if (seen.has(row.key)) continue;
      seen.add(row.key);
      rows.push(row);
    }
  };
  for (const step of steps) {
    switch (step.__typename) {
      case "TimelinePinEntry": known = true; if (step.entry) add(step.entry); break;
      case "TimelineAddEntries": known = true; (step.entries ?? []).forEach(add); break;
      case "TimelineTerminateTimeline": if (step.direction !== "Top") more = false; break;
    }
  }
  if (!known) return null;
  // A reply with a cursor and no posts is how the website ends a list.
  if (rows.length === 0) more = false;
  return { rows, top, bottom, more };
}
