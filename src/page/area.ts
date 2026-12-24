import type { Command, NetResponse, PageRuntime } from "@moksha/page";

export type Json = Record<string, any>;

/** The list a reply belongs to. `focus` is the post whose whole text is wanted. */
export interface Target {
  key: string;
  focus?: string;
}

/**
 * What one part of the applet adds to the page. Each part has its own file in `areas`, so two parts never edit the
 * same lines. Every table is keyed by a name the website uses.
 */
export interface Area {
  /** GraphQL operation → the list its reply belongs to. The rows go to `Feeds.follow(key)`. */
  lists?: Record<string, (response: NetResponse) => Target | null>;
  /** GraphQL operation → what to do with a reply that is not a list. Usually ends in `info(key, value)`. */
  values?: Record<string, (data: Json, response: NetResponse) => void>;
  /** `__typename` of a timeline item → the row to draw. Posts are read already. */
  items?: Record<string, (content: Json) => { kind: string; data: Json } | null>;
  /** Address fragments of the requests that change something. They are read with their request, for `begin`. */
  writes?: string[];
  /** The list the website shows at a path, when that list belongs to this part. */
  place?: (path: string, doc: Document) => string;
  /** What a control says now, by the first word of a target such as `follow 123`. 0 means it is not on the page. */
  views?: Record<string, (doc: Document, name: string) => number>;
  commands?: Record<string, Command<any>>;
  /** Runs after the page changed, at most every 120 ms. Keep it to a few lookups. */
  look?: (page: PageRuntime) => void;
}

/** Fields the host adds to every command. */
export interface Call {
  target: string;
  submissionId: string;
  attemptId: string;
}

export const pick = ({ target, submissionId, attemptId }: Call) => ({ target, submissionId, attemptId });

/** The website puts GET variables in the address. Only the value a list is named by is read. */
export function variable(response: NetResponse, name: string): string {
  try {
    const value = JSON.parse(new URL(response.url, "https://x.com").searchParams.get("variables") ?? "{}")[name];
    return typeof value === "string" ? value : "";
  } catch { return ""; }
}
