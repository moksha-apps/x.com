import type { Command, NetResponse } from "@moksha/page";
import { first, pick, variable, type Area, type Call, type Json } from "../area.ts";
import { covered } from "../dom.ts";
import { begin, settled } from "../evidence.ts";
import { author, https, string } from "../post.ts";
import { info } from "../store.ts";
import { pinnedList } from "./feed.ts";
import { answerButton, SLOW } from "./people.ts";

// X's communities: the reader's own, the ones X offers by topic or by name, and one community with its posts and people.

const faces = (list: Json[] = []) => list.map(({ result }: Json) => https(result?.avatar?.image_url)).filter(Boolean).slice(0, 5);

/** A community as a row shows it. Its own page adds the rest. */
function brief(community: Json | undefined) {
  const id = string(community?.rest_id, 20);
  if (!community || !id) return null;
  const banner = (community.custom_banner_media_results ?? community.default_banner_media_results)?.result?.media_info;
  return {
    id, name: string(community.name, 80), members: Number(community.member_count) || 0, topic: string(community.primary_community_topic?.topic_name, 60),
    faces: faces(community.members_facepile_results), cover: https(banner?.original_img_url), adult: community.is_nsfw === true,
    ...(community.viewer_relationship?.role && { member: community.viewer_relationship.role !== "NonMember" }),
  };
}

const briefs = (items: unknown) => (Array.isArray(items) ? items.flatMap(({ result }: Json) => brief(result) ?? []) : null);

function about(data: Json) {
  const community = data.community_results_by_rest_id?.result;
  const known = brief(community);
  if (!known || !community.viewer_relationship) return;
  info(`community:${known.id}`, {
    ...known, text: string(community.description, 1_000), created: Number(community.created_at) || 0, owner: author(community.creator_results?.result),
    // X tells non-members alone whether they may join at once, have to ask, or cannot.
    member: !/^NonMember$/.test(community.viewer_relationship.role ?? "NonMember"),
    joinable: community.actions?.join_action_result?.__typename === "CommunityJoinAction",
    leavable: community.actions?.leave_action_result?.__typename === "CommunityLeaveAction",
    asks: community.actions?.join_action_result?.reason === "ViewerRequestRequired",
    open: community.join_policy === "Open", pinned: community.is_pinned === true,
    rules: (community.rules ?? []).map((rule: Json) => ({ name: string(rule.name, 120), text: string(rule.description, 600) })),
    tags: (community.trending_hashtags_slice?.items ?? []).map((item: Json) => string(item.hashtag, 80)).filter(Boolean), at: Date.now(),
  });
}

const topic = ({ topic_id, topic_name }: Json) => ({ id: string(topic_id, 20), name: string(topic_name, 60) });

const number = (id: string) => { if (!/^\d{1,20}$/.test(id)) throw new Error("No such community"); };

/** The one of X's buttons on a community's own page whose words or label are [says]. X draws them twice, and shows one. */
function button(doc: Document, id: string, says: RegExp): HTMLButtonElement | null {
  if (doc.location.pathname !== `/i/communities/${id}`) return null;
  const found = [...doc.querySelectorAll<HTMLButtonElement>("main button")]
    .filter(button => !button.closest("article") && says.test(button.getAttribute("aria-label") ?? button.textContent?.trim() ?? "") && button.getClientRects().length);
  return found.find(button => !covered(button)) ?? found[0] ?? null;
}

const JOIN = /^Join$/;
const JOINED = /^Joined /;

const at = (doc: Document, button: Element) => ({ css: "main button", nth: [...doc.querySelectorAll("main button")].indexOf(button) });

interface Change extends Call { id: string; on: boolean }

/** X first shows the rules, or asks whether the reader really wants to leave. */
const setCommunityJoined: Command<Change> = ({ document }, args) => {
  number(args.id);
  const [from, to] = args.on ? [JOIN, JOINED] : [JOINED, JOIN];
  if (button(document, args.id, to)) return { satisfied: true };
  const press = button(document, args.id, from);
  if (!press) throw new Error("The button is not on the page");
  scrollTo(0, 0);
  return {
    steps: [{ op: "click", target: at(document, press) }, { op: "click", target: answerButton(args.on ? "Agree and join" : "Leave"), timeoutMs: SLOW }],
    guard: (element: Element | null, completed: number) => {
      if (!element) return false;
      if (completed === 0) return element === button(document, args.id, from);
      begin({
        ...pick(args), by: args.on ? "/communityJoinButtonJoinMutation" : "/communityJoinButtonLeaveMutation", names: sent => sent.communityId === args.id,
        proof: data => (args.on ? data?.community_join : data?.community_leave)?.__typename === "Community",
      });
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
  };
};

const setCommunityPinned: Command<Change> = ({ document }, args) => {
  number(args.id);
  const [from, to] = args.on ? [/^Pin$/, /^Unpin$/] : [/^Unpin$/, /^Pin$/];
  if (button(document, args.id, to)) return { satisfied: true };
  const press = button(document, args.id, from);
  if (!press) throw new Error("The button is not on the page");
  scrollTo(0, 0);
  return {
    steps: [{ op: "click", target: at(document, press) }],
    guard: (element: Element | null) => {
      if (!element || element !== button(document, args.id, from)) return false;
      begin({
        ...pick(args), by: args.on ? "/pinCommunityButtonPinMutation" : "/pinCommunityButtonUnpinMutation", names: sent => sent.communityId === args.id,
        proof: data => (args.on ? data?.pin_timeline?.__typename === "PinTimelineSuccessResult" : data?.unpin_timeline?.__typename === "UnpinTimelineSuccessResult"),
      });
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
  };
};

const ofCommunity = (part: string) => (response: NetResponse) => {
  const id = variable(response, "communityId");
  return id ? { key: `community:${part}${id}`, fresh: first(response) } : null;
};

const ofWords = (part: string) => (response: NetResponse) => {
  const words = variable(response, "rawQuery");
  return words ? { key: `communities:${part}:${words.trim()}`, fresh: first(response) } : null;
};

const PARTS: Record<string, string> = { "": "", latest: "latest:", media: "media:", members: "members:", moderators: "moderators:" };

export const communities: Area = {
  lists: {
    communitiesHomeRankedQuery: response => ({ key: "communities", fresh: first(response) }),
    communitiesExploreQuery: response => ({ key: `communities:topic:${variable(response, "topicId")}`, fresh: first(response) }),
    topCommunitiesPostSearchQuery: ofWords("top"),
    latestCommunitiesPostSearchQuery: ofWords("latest"),
    /** Home's tab for a pinned community asks for the same thing. */
    communityTimelineRankedQuery: response => (location.pathname === "/home" ? pinnedList(variable(response, "communityId"), response) : ofCommunity("")(response)),
    communityTimelineQuery: ofCommunity("latest:"),
    communityTimelineMediaQuery: ofCommunity("media:"),
    communityMembersQuery: ofCommunity("members:"),
    communityModeratorsQuery: ofCommunity("moderators:"),
    searchCommunityPostsQuery: response => {
      const [id, words] = [variable(response, "communityId"), variable(response, "query")];
      return id && words ? { key: `community:words:${id}:${words.trim()}`, fresh: first(response) } : null;
    },
  },
  values: {
    CommunityByRestId: about,
    communitiesCarouselQuery: data => {
      const all = briefs(data.viewer_v2?.user_results?.result?.community_memberships_slice?.items_results);
      if (all) info("communities", { all, at: Date.now() });
    },
    communitiesTabsMembershipsQuery: data => { if (data.viewer_v2?.has_community_memberships === false) info("communities", { all: [], at: Date.now() }); },
    communitiesExploreTopicsQuery: data => {
      const topics = data.fetch_user_community_topics?.community_topics;
      if (Array.isArray(topics)) info("community topics", { all: topics.map(one => ({ ...topic(one), parts: (one.subtopics ?? []).map(topic) })) });
    },
    communitiesSearchResultsQuery: (data, response) => {
      const all = briefs(data.communities_search_slice?.items_results);
      if (all) info(`communities:${variable(response, "query").trim()}`, { all, at: Date.now() });
    },
  },
  items: {
    TimelineCommunity: content => {
      const data = brief(content.community_results?.result);
      return data ? { kind: "community", data } : null;
    },
  },
  place: (path, doc) => {
    const asked = new URLSearchParams(doc.location.search);
    if (/^\/\w+\/communities$/.test(path) && !path.startsWith("/i/")) return "communities";
    if (/^\/\w+\/communities\/explore$/.test(path)) return `communities:topic:${asked.get("topic") ?? ""}`;
    const words = (asked.get("q") ?? "").trim();
    const kind = /^\/i\/communities\/(top|latest)$/.exec(path)?.[1];
    if (kind) return `communities:${kind}:${words}`;
    const [, id, part = ""] = /^\/i\/communities\/(\d{1,20})(?:\/(\w+))?$/.exec(path) ?? [];
    if (id && part === "search") return `community:words:${id}:${words}`;
    return id && part in PARTS ? `community:${PARTS[part]}${id}` : "";
  },
  views: {
    /** 1 when X offers to join at once, 2 when the reader is a member. */
    communityjoin: (doc, id) => (button(doc, id, JOINED) ? 2 : button(doc, id, JOIN) ? 1 : 0),
    communitypin: (doc, id) => (button(doc, id, /^Unpin$/) ? 2 : button(doc, id, /^Pin$/) ? 1 : 0),
  },
  writes: ["/communityJoinButtonJoinMutation", "/communityJoinButtonLeaveMutation", "/pinCommunityButtonPinMutation", "/pinCommunityButtonUnpinMutation"],
  commands: { setCommunityJoined, setCommunityPinned },
};
