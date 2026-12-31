import type { Step, Command, NetResponse, PageRuntime } from "@moksha/page";

export type Json = Record<string, any>;

/** The list a reply belongs to. `focus` is the post whose whole text is wanted. */
export interface Target {
  key: string;
  focus?: string;
  /** Where the list is, in a reply that holds more than one. */
  part?: (data: Json) => unknown;
  /** The reply starts the list again. Needed where sort positions are only the time of asking. */
  fresh?: boolean;
  /** The reply continues the list, whatever its sort positions say. */
  next?: boolean;
  /** The handle of the one person whose list this is. */
  person?: string;
  /** The website never asks for a second batch of this list, though its replies carry a cursor. */
  whole?: boolean;
}

/**
 * What one part of the applet adds to the page. Each part has its own file in `areas`, so two parts never edit the
 * same lines. Every table is keyed by a name the website uses.
 */
export interface Area {
  /** GraphQL operation → the list or lists its reply belongs to. The rows go to `Feeds.follow(key)`. */
  lists?: Record<string, (response: NetResponse) => Target | Target[] | null>;
  /** GraphQL operation → what else to do with a reply. Usually ends in `info(key, value)`. */
  values?: Record<string, (data: Json, response: NetResponse) => void>;
  /** Address fragment of a reply that is not GraphQL → what to do with it. */
  replies?: Record<string, (data: Json) => void>;
  /** `__typename` of a timeline item → the row to draw. Posts are read already. */
  items?: Record<string, (content: Json) => { kind: string; data: Json } | null>;
  /** Address fragments of the requests that change something. They are read with their request, for `begin`. */
  writes?: string[];
  /** The list the website shows at a path, when that list belongs to this part. */
  place?: (path: string, doc: Document) => string;
  /** What a control says now, by the first word of a target such as `follow 123`. 0 means it is not on the page. */
  views?: Record<string, (doc: Document, name: string) => number>;
  /** Steps that bring the website to `list`, when several of this part's lists share one address. */
  choose?: (list: string, doc: Document) => Step[] | null;
  /** Nobody can say any more what `list` holds, so standing at it already is not enough. */
  doubts?: (list: string) => boolean;
  /** The reader asks for `list` once more, also where the website shows it already. */
  again?: (list: string) => void;
  commands?: Record<string, Command<any>>;
  /** Runs after the page changed, at most every 120 ms. Keep it to a few lookups. */
  look?: (page: PageRuntime) => void;
  /** Somebody else is signed in now. Whatever this part remembers of the last person goes. */
  forget?: () => void;
}

/** Fields the host adds to every command. */
export interface Call {
  target: string;
  submissionId: string;
  attemptId: string;
}

/**
 * A target is a kind and a name, such as `more home`. Kotlin ends the target of a move that changes nothing with a mark
 * of its own run, which is no part of the name.
 */
export function aim(target: string) {
  const [, kind = "", name = ""] = /^(\S+) (.*?)(?: ~\w+)?$/s.exec(target) ?? [];
  return { kind, name };
}

export const pick = ({ target, submissionId, attemptId }: Call) => ({ target, submissionId, attemptId });

/** The website puts variables in the address, or in the request where it posts one. Only the values a list is named by are read. */
function variables(response: NetResponse): Json {
  try { return response.requestBody ? JSON.parse(response.requestBody).variables ?? {} : JSON.parse(new URL(response.url, "https://x.com").searchParams.get("variables") ?? "{}") ?? {}; } catch { return {}; }
}

export function variable(response: NetResponse, name: string): string {
  const value = variables(response)[name];
  return typeof value === "string" ? value : "";
}

/** True for the first page of a list, which the website asks for without a place to continue from. */
export const first = (response: NetResponse) => !variable(response, "cursor");
