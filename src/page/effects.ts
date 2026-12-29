import type { Command } from "@moksha/page";

/**
 * Changes on X that this page never makes. The app opens X at that very thing instead, and the person presses X's own
 * button. The one change that is not here is a new bookmark. `Effects.kt` decides whether that is ever asked for, and
 * `bookmark.ts` whether X's button can be told apart well enough.
 */
const REFUSED = ["setLiked", "sendPost"];

/** Every command, with each of those replaced by a refusal. */
export function reading(commands: Record<string, Command<any>>): Record<string, Command<any>> {
  const refused = REFUSED.map(name => [name, () => { throw new Error("This change is made on X"); }] as const);
  return { ...commands, ...Object.fromEntries(refused) };
}
