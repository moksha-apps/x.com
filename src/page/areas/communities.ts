import type { NetResponse } from "@moksha/page";
import { first, variable, type Area, type Json } from "../area.ts";
import { author, https, string } from "../post.ts";
import { info } from "../store.ts";
import { named, pinnedList } from "./feed.ts";

// X's communities: the reader's own, the ones X offers by topic or by name, and one community with its posts and people.

const faces = (list: Json[] = []) => list.map(({ result }: Json) => https(result?.avatar?.image_url)).filter(Boolean).slice(0, 5);

/** A community as a row shows it. Its own page adds the rest. */
function brief(community: Json | undefined) {
  const id = string(community?.rest_id, 20);
  if (!community || !id) return null;
  named(id, string(community.name, 80));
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
    communityTimelineRankedQuery: response => (location.pathname === "/home" ? pinnedList(variable(response, "communityId"), response, "community") : ofCommunity("")(response)),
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
};
