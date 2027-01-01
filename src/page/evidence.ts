import type { NetResponse } from "@moksha/page";
import { aim } from "./area.ts";
import { all, areas } from "./areas/index.ts";
import { absent, control, currentList, hasSize, pressed, reachable } from "./dom.ts";
import { account } from "./identity.ts";
import { list } from "./store.ts";

/** One write the person asked for, from just before the click until the website answers. */
export interface Attempt {
  target: string;
  submissionId: string;
  attemptId: string;
  /** The operation X asks for to make this change, or the whole path where it is not GraphQL. Undoing it is another one. */
  by: string | string[];
  /** What the request must name: the id of a post, or a check of its variables and its address. */
  names: string | ((variables: Record<string, any>, address: string) => boolean);
  /** The reply field that proves it, and the value the field must have. */
  proof: (data: any, id: string, reply: any) => boolean;
  /** An answer to this very request that holds errors and no result. It gives a likely reason and never settles the attempt. */
  refused?: (errors: unknown[]) => void;
  /** How long an answer is waited for, in milliseconds. A request sent later than that is somebody else's. */
  lasts?: number;
  startedAt: number;
  /** Who the page was signed in as at the click. */
  owner: ReturnType<typeof account>;
}

interface Entry {
  owner: string;
  target: string;
  submissionId: string;
  attemptId: string;
  revision: string;
}

const ENTRIES_MAX = 60;
const entries = new Map<string, Entry>();
let active: Attempt | null = null;
let floor = 0;

/** The longest wait of a command that names no other. */
const LASTS = 14_000;

export function begin(attempt: Omit<Attempt, "startedAt" | "owner">) {
  active = { ...attempt, startedAt: Date.now(), owner: account(document) };
}

/** A change of owner invalidates pending and completed answers, including a return to that account later. */
export function forgetEvidence() {
  active = null;
  entries.clear();
}

export const settled = (submissionId: string) => [...entries.values()].some(entry => entry.submissionId === submissionId);

/** The variables of a GraphQL request, or the fields of an older form request. */
function variables(body = ""): Record<string, any> {
  try { return JSON.parse(body).variables ?? {}; } catch { return Object.fromEntries(new URLSearchParams(body)); }
}

function named(attempt: Attempt, { requestBody, url }: NetResponse): boolean {
  const sent = variables(requestBody);
  if (typeof attempt.names === "function") return attempt.names(sent, url);
  const ids = [sent.tweetId, sent.tweet_id, sent.source_tweet_id, sent.sourceTweetId].filter(id => id !== undefined);
  return ids.length > 0 && ids.every(id => id === attempt.names);
}

/** Where X answers requests. The last one is for the cards in posts, such as polls. */
const ORIGINS = new Set(["https://x.com", "https://api.x.com", "https://caps.x.com"]);

/** The request went to X itself, and is the one this change makes. */
function asked(attempt: Attempt, address: string): boolean {
  const { origin, pathname } = new URL(address, "https://x.com");
  return ORIGINS.has(origin) && [attempt.by].flat().includes(pathname.replace(/^(\/i\/api)?(\/graphql\/[\w-]+(?=\/\w+$))?/, ""));
}

/** X did nothing: its answer holds no result at all. */
const nothing = (data: unknown): boolean => !data || (typeof data === "object" && Object.values(data).every(nothing));

/**
 * Records an answer only when it is to the same request, names the same thing, was sent right after the click and
 * proves the change. Every other answer leaves the attempt open: X may have done it all the same, so nobody is told
 * that it was not done.
 */
export function settle(response: NetResponse) {
  const attempt = active;
  if (!attempt || response.method !== "POST" || !asked(attempt, response.url) || !named(attempt, response)) return;
  if (!attempt.owner || response.sentAt === undefined || !Number.isFinite(response.sentAt) || response.sentAt < attempt.startedAt) return;
  if (response.sentAt > attempt.startedAt + (attempt.lasts ?? LASTS) || account(document) !== attempt.owner) { active = null; return; }
  let reply: any;
  try { reply = JSON.parse(response.body); } catch { return; }
  // A mixed response is not enough to confirm an effect.
  const refused = Array.isArray(reply?.errors) && reply.errors.length > 0 && nothing(reply.data);
  if (refused) attempt.refused?.(reply.errors);
  const proven = response.status === 200 && !(reply?.errors?.length) && attempt.proof(reply?.data, typeof attempt.names === "string" ? attempt.names : "", reply);
  if (!proven) return;
  active = null;
  floor = Math.max(Date.now(), floor + 1);
  entries.delete(attempt.target);
  entries.set(attempt.target, {
    owner: attempt.owner, target: attempt.target, submissionId: attempt.submissionId, attemptId: attempt.attemptId,
    revision: String(floor),
  });
  if (entries.size > ENTRIES_MAX) entries.delete(entries.keys().next().value!);
}

/** The host's independent read of a write: a baseline first, then this submission's own result. */
export function writeEvidence(doc: Document, args: unknown) {
  const { target, submissionId, attemptId } = (args ?? {}) as Record<string, unknown>;
  if (typeof target !== "string") return null;
  const entry = entries.get(target);
  if (entry && entry.owner !== account(doc)) return { target, revision: "0" };
  if (entry && entry.submissionId === submissionId && entry.attemptId === attemptId) {
    return { target, submissionId, attemptId, revision: entry.revision, accepted: true };
  }
  return { target, revision: entry?.revision ?? "0" };
}

/** The same for moves that change nothing on the website: another batch, another tab. */
export function viewEvidence(doc: Document, args: unknown) {
  const { target, submissionId, attemptId } = (args ?? {}) as Record<string, unknown>;
  if (typeof target !== "string") return null;
  const { kind, name } = aim(target);
  // Whether X took one write, for when the website moved its page before the host could read that.
  const revision = kind === "ended" ? Number(settled(name))
    : kind === "more" || kind === "refresh" ? list(name)?.replies ?? 0
    : kind === "tab" ? Number(currentList(doc) === name && !areas.some(area => area.doubts?.(name))) : all("views")[kind]?.(doc, name) ?? 0;
  return { target, submissionId, attemptId, revision: String(revision), accepted: revision > 0 };
}

/**
 * What one button of one post says now, for a target like `bookmark 123`. The revision is 0 when the post is not on
 * the page, its button is not drawn, lies under one of X's bars or does not say its state, 1 when the button is off, 2 when it is on and 3 when the
 * open list does not hold the post. Kotlin asks before a write, so a post that is already as wanted or not there never
 * becomes a write.
 */
export function postEvidence(doc: Document, args: unknown) {
  const { target, submissionId, attemptId } = (args ?? {}) as Record<string, unknown>;
  if (typeof target !== "string") return null;
  const [action = "", id = ""] = target.split(" ");
  if (!/^(like|bookmark|retweet)$/.test(action) || !/^\d{1,20}$/.test(id)) return null;
  const button = reachable(doc, id) ? control(doc, id, action) : null;
  const now = button && hasSize(button) ? pressed(button) : null;
  const revision = now === null ? (absent(doc, id) ? 3 : 0) : now ? 2 : 1;
  return { target, submissionId, attemptId, revision: String(revision), accepted: revision === 1 || revision === 2 };
}
