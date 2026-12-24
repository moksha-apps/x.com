import type { NetResponse } from "@moksha/page";
import { control, currentList, pressed } from "./dom.ts";
import { list } from "./store.ts";

/** One write the person asked for, from just before the click until the website answers. */
export interface Attempt {
  target: string;
  submissionId: string;
  attemptId: string;
  post: string;
  /** The reply field that proves it, and the value the field must have. */
  proof: (data: any, post: string) => boolean;
  startedAt: number;
}

interface Entry {
  target: string;
  submissionId: string;
  attemptId: string;
  revision: string;
  accepted: boolean;
}

const ENTRIES_MAX = 60;
const entries = new Map<string, Entry>();
let active: Attempt | null = null;
let floor = 0;

export function begin(attempt: Omit<Attempt, "startedAt">) {
  active = { ...attempt, startedAt: Date.now() };
}

export const settled = (submissionId: string) => [...entries.values()].some(entry => entry.submissionId === submissionId);

function requested(body: string | undefined): string {
  try {
    const variables = JSON.parse(body ?? "").variables ?? {};
    const id = variables.tweetId ?? variables.tweet_id ?? variables.source_tweet_id ?? variables.sourceTweetId;
    return typeof id === "string" ? id : "";
  } catch { return ""; }
}

/** Records an answer only when it names the same post and was sent after the click. */
export function settle(response: NetResponse) {
  const attempt = active;
  if (!attempt || response.method !== "POST" || requested(response.requestBody) !== attempt.post) return;
  if (response.sentAt !== undefined && response.sentAt < attempt.startedAt - 50) return;
  let reply: any;
  try { reply = JSON.parse(response.body); } catch { return; }
  const refused = Array.isArray(reply?.errors) && reply.errors.length > 0;
  const accepted = response.status === 200 && !refused && attempt.proof(reply?.data, attempt.post);
  if (!accepted && !refused && response.status !== 403) return;
  active = null;
  floor = Math.max(Date.now(), floor + 1);
  entries.delete(attempt.target);
  entries.set(attempt.target, {
    target: attempt.target, submissionId: attempt.submissionId, attemptId: attempt.attemptId,
    revision: String(floor), accepted,
  });
  if (entries.size > ENTRIES_MAX) entries.delete(entries.keys().next().value!);
}

/** The host's independent read of a write: a baseline first, then this submission's own result. */
export function writeEvidence(_: Document, args: unknown) {
  const { target, submissionId, attemptId } = (args ?? {}) as Record<string, unknown>;
  if (typeof target !== "string") return null;
  const entry = entries.get(target);
  if (entry && entry.submissionId === submissionId && entry.attemptId === attemptId) return { ...entry };
  return { target, revision: entry?.revision ?? "0" };
}

/** The same for moves that change nothing on the website: another batch, another tab. */
export function viewEvidence(doc: Document, args: unknown) {
  const { target, submissionId, attemptId } = (args ?? {}) as Record<string, unknown>;
  if (typeof target !== "string") return null;
  const [kind, name] = [target.slice(0, target.indexOf(" ")), target.slice(target.indexOf(" ") + 1)];
  const revision = kind === "more" || kind === "refresh" ? list(name)?.replies ?? 0 : kind === "tab" && currentList(doc) === name ? 1 : 0;
  return { target, submissionId, attemptId, revision: String(revision), accepted: revision > 0 };
}

/**
 * What one button of one post says now, for a target like `bookmark 123`. The revision is 0 when the post is not on
 * the page, 1 when the button is off and 2 when it is on. Kotlin asks before a write, so a post that is already
 * as wanted or not there never becomes a write.
 */
export function postEvidence(doc: Document, args: unknown) {
  const { target, submissionId, attemptId } = (args ?? {}) as Record<string, unknown>;
  if (typeof target !== "string") return null;
  const [action = "", id = ""] = target.split(" ");
  if (!/^(like|bookmark|retweet)$/.test(action) || !/^\d{1,20}$/.test(id)) return null;
  const button = control(doc, id, action);
  const revision = button ? (pressed(button) ? 2 : 1) : 0;
  return { target, submissionId, attemptId, revision: String(revision), accepted: revision > 0 };
}
