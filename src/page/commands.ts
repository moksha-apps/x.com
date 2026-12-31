import type { Command, CommandContext } from "@moksha/page";
import { clearing, control, currentList, homeTabs, live, locate, pressed, reachable } from "./dom.ts";
import { begin, settled, type Attempt } from "./evidence.ts";
import { pick, type Call } from "./area.ts";
import { areas } from "./areas/index.ts";
import { list } from "./store.ts";
import { account } from "./identity.ts";

interface Toggle extends Call {
  owner: string;
  id: string;
  on: boolean;
}

/** Clicks one control of one post, and records the attempt only at the moment of the click. */
function toggle(action: string, ways: Record<"on" | "off", Pick<Attempt, "by" | "proof">>): Command<Toggle> {
  return ({ document }: CommandContext, args: Toggle) => {
    const { id, on, owner } = args;
    const valid = () => typeof on === "boolean" && typeof id === "string" && args.id === id && args.on === on &&
      args.target === `${action} ${id}` && typeof owner === "string" && args.owner === owner && account(document) === owner;
    if (!valid()) throw new Error("The account or post changed");
    const button = control(document, args.id, action);
    if (!button) throw new Error("The post is not on the page");
    const now = pressed(button);
    if (now === null) throw new Error("The control does not say its state");
    if (now === args.on) return { satisfied: true };
    const direction = args.on ? ways.on : ways.off;
    let used = false;
    return {
      steps: [{ op: "click", target: locate(document, action, button), timeoutMs: 1_000 }],
      guard: (element: Element | null) => {
        if (used || element !== button || !valid() || button !== control(document, args.id, action) || pressed(button) !== now) return false;
        used = true;
        begin({ ...pick(args), names: args.id, ...direction });
        return true;
      },
      until: answered(document, action, args),
      deadlineMs: 14_000,
    };
  };
}

/**
 * X changes a button at once and puts it back when its request fails. A button that has stayed back for a moment means
 * no answer is coming. It proves nothing about the write, so the evidence still has the last word.
 */
function answered(doc: Document, action: string, args: Toggle) {
  let turned = false;
  let backAt = 0;
  return () => {
    if (settled(args.submissionId)) return true;
    const button = control(doc, args.id, action);
    if (!button) return false;
    if (pressed(button) === args.on) { turned = true; backAt = 0; return false; }
    if (!turned) return false;
    backAt ||= Date.now();
    return Date.now() - backAt > 700;
  };
}

/** The two tabs of Home that X marks with a name. */
const OWN = /^home:(for-you|following)$/;

export const commands: Record<string, Command> = {
  setLiked: toggle("like", {
    on: { by: "/FavoriteTweet", proof: data => data?.favorite_tweet === "Done" },
    off: { by: ["/likeButtonControlUnfavoriteMutation", "/UnfavoriteTweet"], proof: data => data?.unfavorite_tweet === "Done" },
  }),

  setSaved: toggle("bookmark", {
    on: { by: ["/BookmarkAdd", "/CreateBookmark"], proof: data => data?.tweet_bookmark_put === "Done" },
    off: { by: ["/BookmarkDelete", "/DeleteBookmark"], proof: data => data?.tweet_bookmark_delete === "Done" },
  }),

  /** Brings a post back that the website has removed from the page, or that lies under one of its bars. */
  position: ({ document }, { id }: { id: string }) => {
    if (reachable(document, id)) return { satisfied: true };
    const y = clearing(document, id);
    if (y === null) throw new Error("The post was never on this page");
    return {
      steps: [{ op: "scroll", to: { x: 0, y } }],
      until: () => reachable(document, id),
      deadlineMs: 1_200,
    };
  },

  /** Lets the website ask for its own next batch, by reaching the end of its list. */
  loadMore: ({ document }, args: Call & { list: string }) => {
    if (currentList(document) !== args.list) throw new Error("Another list is open");
    const before = list(args.list)?.replies ?? 0;
    return {
      steps: [{ op: "scroll", to: { by: { x: 0, y: -900 } } }, { op: "scroll", to: "end" }],
      until: () => (list(args.list)?.replies ?? 0) > before,
      deadlineMs: 12_000,
    };
  },

  /** Clicking the open tab makes the website read that list again from the top. */
  refresh: ({ document }, args: Call & { list: string }) => {
    if (currentList(document) !== args.list || !args.list.startsWith("home:")) throw new Error("Another list is open");
    // X marks its own two tabs with their names. A pinned topic or list has no such mark, so it is read again with its page.
    const name = OWN.exec(args.list)?.[1];
    if (!name) throw new Error("This tab has no mark of its own");
    const tab = homeTabs(document).get(args.list);
    if (!tab) throw new Error("The tab is not on the page");
    const before = list(args.list)?.replies ?? 0;
    return {
      steps: [{ op: "scroll", to: "start" }, { op: "click", target: live(`[role="tab"][data-pinned-timeline="${name}"][aria-selected="true"]`) }],
      guard: (element: Element | null, completed: number) => completed === 0 || (!!element && element === homeTabs(document).get(args.list)),
      until: () => (list(args.list)?.replies ?? 0) > before,
      deadlineMs: 12_000,
    };
  },

  /** The website keeps some lists behind one address, as both of Home are, so its own controls are the only way between them. */
  selectTab: ({ document }, args: Call & { list: string }) => {
    if (currentList(document) === args.list) {
      for (const area of areas) area.again?.(args.list);
      return { satisfied: true };
    }
    for (const area of areas) {
      const steps = area.choose?.(args.list, document);
      if (steps) return { steps, until: () => currentList(document) === args.list, deadlineMs: 4_000 };
    }
    const name = OWN.exec(args.list)?.[1];
    if (!name) throw new Error("Unknown tab");
    return {
      steps: [{ op: "click", target: live(`[role="tab"][data-pinned-timeline="${name}"]`) }],
      until: () => currentList(document) === args.list,
      deadlineMs: 4_000,
    };
  },
};
