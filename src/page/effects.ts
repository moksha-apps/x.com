import type { Command } from "@moksha/page";

/** Only the guarded post toggles can change the site. A label alone cannot identify the composer submit button. */
export function reading(commands: Record<string, Command<any>>): Record<string, Command<any>> {
  return { ...commands, sendPost: () => { throw new Error("This change is made on X"); } };
}
