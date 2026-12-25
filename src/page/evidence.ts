import type { NetResponse } from "@moksha/page";
import { aim } from "./area.ts";
import { all } from "./areas/index.ts";
import { control, currentList, pressed, reachable } from "./dom.ts";
import { list } from "./store.ts";

/** One write the person asked for, from just before the click until the website answers. */
export interface Attempt {
  target: string;
  submissionId: string;
  attemptId: string;
  /** Address fragments of the one request X sends for this change. Undoing it is another request. */
  by: string | string[];
  /** What the request must name: the id of a post, or a check of its variables. */
  names: string | ((variables: Record<string, any>) => boolean);
  /** The reply field that proves it, and the value the field must have. */
  proof: (data: any, id: string, reply: any) => boolean;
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

/** The variables of a GraphQL request, or the fields of an older form request. */
function variables(body = ""): Record<string, any> {
  try { return JSON.parse(body).variables ?? {}; } catch { return Object.fromEntries(new URLSearchParams(body)); }
}

function named(attempt: Attempt, body: string | undefined): boolean {
  const sent = variables(body);
  if (typeof attempt.names === "function") return attempt.names(sent);
  return attempt.names === (sent.tweetId ?? sent.tweet_id ?? sent.source_tweet_id ?? sent.sourceTweetId);
}

/** The request went to X itself, and is the one this change makes. */
function asked(attempt: Attempt, address: string): boolean {
  const { protocol, hostname, pathname } = new URL(address, "https://x.com");
  return protocol === "https:" && /^(\w+\.)?x\.com$/.test(hostname) && [attempt.by].flat().some(part => pathname.includes(part));
}

/** Records an answer only when it is to the same request, names the same thing and was sent after the click. */
export function settle(response: NetResponse) {
  const attempt = active;
  if (!attempt || response.method !== "POST" || !asked(attempt, response.url) || !named(attempt, response.requestBody)) return;
  if (response.sentAt !== undefined && response.sentAt < attempt.startedAt - 50) return;
  let reply: any;
  try { reply = JSON.parse(response.body); } catch { return; }
  const refused = Array.isArray(reply?.errors) && reply.errors.length > 0;
  const accepted = response.status === 200 && !refused && attempt.proof(reply?.data, typeof attempt.names === "string" ? attempt.names : "", reply);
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
  const { kind, name } = aim(target);
  const revision = kind === "more" || kind === "refresh" ? list(name)?.replies ?? 0
    : kind === "tab" ? Number(currentList(doc) === name) : all("views")[kind]?.(doc, name) ?? 0;
  return { target, submissionId, attemptId, revision: String(revision), accepted: revision > 0 };
}

/**
 * What one button of one post says now, for a target like `bookmark 123`. The revision is 0 when the post is not on
 * the page, lies under one of X's bars or does not say its state, 1 when the button is off and 2 when it is on. Kotlin asks before a write, so
 * a post that is already as wanted or not there never becomes a write.
 */
export function postEvidence(doc: Document, args: unknown) {
  const { target, submissionId, attemptId } = (args ?? {}) as Record<string, unknown>;
  if (typeof target !== "string") return null;
  const [action = "", id = ""] = target.split(" ");
  if (!/^(like|bookmark|retweet)$/.test(action) || !/^\d{1,20}$/.test(id)) return null;
  const button = reachable(doc, id) ? control(doc, id, action) : null;
  const now = button && pressed(button);
  const revision = now === null ? 0 : now ? 2 : 1;
  return { target, submissionId, attemptId, revision: String(revision), accepted: revision > 0 };
}
