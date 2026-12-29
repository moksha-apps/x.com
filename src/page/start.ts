import { feed, readBatch, type PageRuntime } from "@moksha/page";
import { noteOffsets } from "./dom.ts";
import { publishChoices } from "./accounts.ts";
import { locked, viewer } from "./identity.ts";
import { areas } from "./areas/index.ts";
import { images, release, startNetwork, still } from "./network.ts";
import { forgetSelf, publishSelf } from "./self.ts";
import { release as deliver, replaces } from "./owner.ts";
import { forgetArticles } from "./article.ts";
import { connect, forgetLists } from "./store.ts";

export const feeds = {
  /** Whether someone is signed in, without saying who. */
  session: feed({ shape: "value" }),
  self: feed({ shape: "value" }),
  timeline: feed({ shape: "value", keyed: true }),
  batch: feed({ keyed: true }),
  /** One record of its own, such as a profile header, under a key the reader of it chooses. It comes in parts. */
  info: feed({ keyed: true }),
};

/** Runs once per document. X never reloads on its own moves, so this lasts for the visit. */
export function start(page: PageRuntime) {
  if (page.location.origin !== "https://x.com") return;
  connect(page);
  images(page, "", false);
  release(page.document);
  still(page.document);
  page.net.holdMedia(true);
  startNetwork(page);

  let phase = "";
  const look = () => {
    const current = viewer(page.document);
    if (current && replaces(current.id)) {
      forgetSelf();
      forgetLists();
      forgetArticles();
      for (const area of areas) area.forget?.();
      // The applet has to prove the new person before anything more is told.
      page.feed("session").set({ phase: phase = "pending" });
      batch.schedule();
      return;
    }
    if (current) deliver();
    const next = locked(page.document) ? "locked" : current ? "ready" : current === false ? "signin" : "pending";
    if (next !== phase) page.feed("session").set({ phase: phase = next });
    publishChoices(page.document, current);
    if (current) publishSelf(page);
    noteOffsets(page.document);
    if (current) for (const area of areas) area.look?.(page);
  };
  const batch = readBatch(look, 120, 400);
  page.onDocument(() => {
    look();
    observer.observe(page.document.body, { childList: true, subtree: true });
  });
  const observer = new MutationObserver(() => batch.schedule());
}
