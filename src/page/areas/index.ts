import type { Area } from "../area.ts";
import { chat } from "./chat.ts";
import { communities } from "./communities.ts";
import { discover } from "./discover.ts";
import { feed } from "./feed.ts";
import { follow } from "./follow.ts";
import { lists } from "./lists.ts";
import { people } from "./people.ts";
import { places } from "./places.ts";
import { repost } from "./repost.ts";
import { settings } from "./settings.ts";
import { writing } from "./writing.ts";

export const areas: Area[] = [feed, writing, people, discover, lists, communities, places, settings, chat, repost, follow];

type Table = "lists" | "values" | "replies" | "items" | "views" | "commands";

const tables = new Map<Table, unknown>();

/**
 * One table from every part. Call it where the table is used, not while a file loads: the parts import those files too.
 * A name two parts claim is a mistake, so it throws.
 */
export function all<K extends Table>(table: K): NonNullable<Area[K]> {
  const known = tables.get(table);
  if (known) return known as NonNullable<Area[K]>;
  const joined: Record<string, unknown> = {};
  for (const area of areas) for (const [name, value] of Object.entries(area[table] ?? {})) {
    if (name in joined) throw new Error(`Two parts define ${table}.${name}`);
    joined[name] = value;
  }
  tables.set(table, joined);
  return joined as NonNullable<Area[K]>;
}
