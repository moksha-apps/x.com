import type { Command } from "@moksha/page";

/** The commands that change something on X. */
const WRITES = ["setLiked", "setSaved", "sendPost"] as const;
type Write = (typeof WRITES)[number];

/**
 * The writes that may run. One belongs here only after the exact control was seen on the live website, with the number
 * of its post and its action on the control or on the element that owns it. `Effects.kt` keeps the same list. Until
 * then the app opens X at that post and the person presses X's own button.
 */
const ENABLED: ReadonlySet<Write> = new Set<Write>();

/** Every command, with each write that may not run replaced by a refusal. */
export function reading(commands: Record<string, Command<any>>): Record<string, Command<any>> {
  const refused = WRITES.filter(name => !ENABLED.has(name)).map(name => [name, () => { throw new Error("This change is made on X"); }] as const);
  return { ...commands, ...Object.fromEntries(refused) };
}
