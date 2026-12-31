import type { Command } from "@moksha/page";

/**
 * Changes on X that this page never makes. The app opens X at that very thing instead, and the person presses X's own
 * button. X's bookmark button does not say which post it is for, so a bookmark is among them. `Effects.kt` holds the
 * other half of this, and asks for none of them.
 */
const REFUSED = ["setLiked", "setSaved", "sendPost"];

/** Every command, with each of those replaced by a refusal. */
export function reading(commands: Record<string, Command<any>>): Record<string, Command<any>> {
  const refused = REFUSED.map(name => [name, () => { throw new Error("This change is made on X"); }] as const);
  return { ...commands, ...Object.fromEntries(refused) };
}
