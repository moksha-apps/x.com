import type { Command, CommandContext } from "@moksha/page";
import { byText, clearing, control, currentList, drawn, forgetOffsets, live, locate, pressed, reachable, retryButton, waitingButton } from "./dom.ts";
import { begin, settled, type Attempt } from "./evidence.ts";
import { pick, type Call } from "./area.ts";
import { areas } from "./areas/index.ts";
import { list } from "./store.ts";

interface Toggle extends Call {
  id: string;
  on: boolean;
}

/** Clicks one control of one post, and records the attempt only at the moment of the click. */
function toggle(action: string, ways: Record<"on" | "off", Pick<Attempt, "by" | "proof">>): Command<Toggle> {
  return ({ document }: CommandContext, args: Toggle) => {
    const button = control(document, args.id, action);
    if (!button) throw new Error("The post is not on the page");
    const now = pressed(button);
    if (now === null) throw new Error("The control does not say its state");
    if (now === args.on) return { satisfied: true };
    return {
      steps: [{ op: "click", target: locate(document, action, button), timeoutMs: 1_000 }],
      guard: (element: Element | null) => {
        if (element !== control(document, args.id, action) || !element || pressed(element) !== now) return false;
        begin({ ...pick(args), names: args.id, ...(args.on ? ways.on : ways.off) });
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

export const commands: Record<string, Command> = {
  setLiked: toggle("like", {
    on: { by: "/FavoriteTweet", proof: data => data?.favorite_tweet === "Done" },
    off: { by: ["/likeButtonControlUnfavoriteMutation", "/UnfavoriteTweet"], proof: data => data?.unfavorite_tweet === "Done" },
  }),
  setSaved: toggle("bookmark", {
    on: { by: ["/BookmarkAdd", "/CreateBookmark"], proof: data => data?.tweet_bookmark_put === "Done" },
    off: { by: ["/BookmarkDelete", "/DeleteBookmark"], proof: data => data?.tweet_bookmark_delete === "Done" },
  }),

  /** Repost sits behind a menu. The first step only opens it, and the second is the one that changes something. */
  setReposted: ({ document }, args: Toggle) => {
    const button = control(document, args.id, "retweet");
    if (!button) throw new Error("The post is not on the page");
    const now = pressed(button);
    if (now === null) throw new Error("The control does not say its state");
    if (now === args.on) return { satisfied: true };
    return {
      steps: [{ op: "click", target: locate(document, "retweet", button) }, { op: "click", target: { css: '[role="menu"] [role="menuitem"]', nth: 0 } }],
      guard: (element: Element | null, completed: number) => {
        const trigger = control(document, args.id, "retweet");
        if (!element || !trigger || pressed(trigger) !== now) return false;
        if (completed === 0) return element === trigger;
        if (element.closest('[role="menu"]')?.getAttribute("aria-labelledby") !== trigger.id) return false;
        begin({ ...pick(args), by: args.on ? "/CreateRetweet" : ["/retweetButtonUnretweetMutation", "/DeleteRetweet"], names: args.id, proof: data => !!(args.on ? data?.create_retweet?.retweet_results : data?.unretweet?.source_tweet_results) });
        return true;
      },
      until: answered(document, "retweet", args),
      deadlineMs: 14_000,
    };
  },

  /** Brings a post back that the website has removed from the page, or that lies under one of its bars. */
  position: ({ document }, { id }: { id: string }) => {
    if (reachable(document, id)) return { satisfied: true };
    // X holds new posts back behind a button of its own, while the app may show them already.
    const more = drawn(document, id) ? undefined : waitingButton(document);
    if (more) {
      return {
        steps: [{ op: "click", target: byText(document, "main button", more) }],
        // Every post moves down.
        guard: () => { forgetOffsets(document); return true; },
        until: () => !waitingButton(document),
        deadlineMs: 2_000,
      };
    }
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
    const retry = retryButton(document);
    return {
      steps: [{ op: "scroll", to: { by: { x: 0, y: -900 } } }, { op: "scroll", to: "end" }, ...(retry ? [{ op: "click" as const, target: byText(document, "main button", retry) }] : [])],
      until: () => (list(args.list)?.replies ?? 0) > before,
      deadlineMs: 12_000,
    };
  },

  /** Clicking the open tab makes the website read that list again from the top. */
  refresh: ({ document }, args: Call & { list: string }) => {
    if (currentList(document) !== args.list || !args.list.startsWith("home:")) throw new Error("Another list is open");
    const before = list(args.list)?.replies ?? 0;
    return {
      steps: [{ op: "scroll", to: "start" }, { op: "click", target: live('[role="tab"][data-pinned-timeline][aria-selected="true"]') }],
      until: () => (list(args.list)?.replies ?? 0) > before,
      deadlineMs: 12_000,
    };
  },

  /** The website keeps some lists behind one address, as both of Home are, so its own controls are the only way between them. */
  selectTab: ({ document }, args: Call & { list: string }) => {
    if (currentList(document) === args.list) return { satisfied: true };
    for (const area of areas) {
      const steps = area.choose?.(args.list, document);
      if (steps) return { steps, until: () => currentList(document) === args.list, deadlineMs: 4_000 };
    }
    const name = args.list.replace(/^home:/, "");
    if (!/^(for-you|following)$/.test(name)) throw new Error("Unknown tab");
    return {
      steps: [{ op: "click", target: live(`[role="tab"][data-pinned-timeline="${name}"]`) }],
      until: () => currentList(document) === args.list,
      deadlineMs: 4_000,
    };
  },
};
