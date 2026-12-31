import { definePageModule, value } from "@moksha/page";
import { all } from "./areas/index.ts";
import { commands } from "./commands.ts";
import { reading } from "./effects.ts";
import { postEvidence, viewEvidence, writeEvidence } from "./evidence.ts";
import { account } from "./identity.ts";
import { feeds, start } from "./start.ts";

export default definePageModule({
  start,
  readers: {
    ...feeds,
    account: value(account),
    writeEvidence: value(writeEvidence),
    postEvidence: value(postEvidence),
    viewEvidence: value(viewEvidence),
  },
  commands: reading({ ...commands, ...all("commands") }),
  // Every command names the account it was asked for, so none can run for another.
  allowCommand: (doc, _, args) => {
    const owner = (args as { owner?: unknown } | null)?.owner;
    return typeof owner === "string" && owner.length > 0 && account(doc) === owner;
  },
});
