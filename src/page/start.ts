import { feed, readBatch, type PageRuntime } from "@moksha/page";
import { noteOffsets } from "./dom.ts";
import { viewer } from "./identity.ts";
import { startNetwork } from "./network.ts";
import { wake } from "./quiet.ts";
import { publishSelf } from "./self.ts";
import { connect } from "./store.ts";

export const feeds = {
  /** Whether someone is signed in, without saying who. */
  session: feed({ shape: "value" }),
  self: feed({ shape: "value" }),
  timeline: feed({ shape: "value", keyed: true }),
  batch: feed({ keyed: true }),
};

/** Runs once per document. X never reloads on its own moves, so this lasts for the visit. */
export function start(page: PageRuntime) {
  if (page.location.origin !== "https://x.com") return;
  connect(page);
  page.net.block({ types: ["image", "font"] });
  page.net.holdMedia(true);
  startNetwork(page);

  let phase = "";
  const look = () => {
    const current = viewer(page.document);
    const next = current ? "ready" : current === false ? "signin" : "pending";
    if (next !== phase) page.feed("session").set({ phase: phase = next });
    if (current) publishSelf(page);
    else if (current === false) wake(page.document);
    noteOffsets(page.document);
  };
  const batch = readBatch(look, 120, 400);
  page.onDocument(() => {
    look();
    observer.observe(page.document.body, { childList: true, subtree: true });
  });
  const observer = new MutationObserver(() => batch.schedule());
}
