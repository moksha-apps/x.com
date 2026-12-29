import { first, variable, type Area, type Json } from "../area.ts";
import { viewer } from "../identity.ts";
import { author, https, string } from "../post.ts";
import { info } from "../store.ts";
import { named } from "./feed.ts";

const cover = (about: Json) =>
  https((about.custom_banner ?? about.custom_banner_media_results?.result?.media_info ?? about.default_banner_media?.media_info ?? about.default_banner_media)?.original_img_url);

function about(data: Json) {
  const list = data.list_by_rest_id_v2;
  const id = string(list?.rest_id, 20);
  if (id) named(id, string(list.name, 80));
  if (id) info(`list:${id}`, {
    id, name: string(list.name, 80), text: string(list.description, 400), members: Number(list.member_count) || 0, followers: Number(list.subscriber_count) || 0,
    following: list.following === true, private: list.mode === "Private", shareable: list.mode === "Public", cover: cover(list), owner: author(list.owner_results?.result), at: Date.now(),
  });
}

/** The reader's own Lists and whether one person is on each, in the order X's dialog has them. */
function memberships(data: Json) {
  const user = data.user_result_by_rest_id?.result;
  const items = user?.ownerships_slice?.items;
  if (!Array.isArray(items)) return null;
  return items.flatMap(({ list }: Json) => (list?.rest_id ? [{ id: string(list.rest_id, 20), name: string(list.name, 80), member: list.is_member === true,
    private: (list.mode ?? list.accessibility) === "Private", count: Number(list.member_count) || 0, cover: cover(list) }] : []));
}

/** What X's dialog was drawn from, by the person it is about. */
const offered = new Map<string, NonNullable<ReturnType<typeof memberships>>>();

const ofPerson = (part: string) => (response: Parameters<typeof first>[0]) => {
  const handle = variable(response, "screenName");
  return handle ? { key: `lists:${part}${handle.toLowerCase()}`, fresh: first(response) } : null;
};
const ofList = (part: string) => (response: Parameters<typeof first>[0]) => {
  const id = variable(response, "listId");
  return id ? { key: `${part}:${id}`, fresh: first(response) } : null;
};

export const lists: Area = {
  lists: {
    listsManagementQuery: response => {
      const self = viewer(document);
      return self ? { key: `lists:${self.handle.toLowerCase()}`, fresh: first(response) } : null;
    },
    userListsQuery: ofPerson(""),
    listsMembershipsQuery: ofPerson("on:"),
    ListsDiscovery: response => ({ key: "lists:discover", fresh: first(response) }),
    listMembersQuery: ofList("members"),
    listSubscribersQuery: ofList("subscribers"),
    listEditRecommendedUsersQuery: ofList("suggested"),
    listCreationRecommendedUsersQuery: ofList("suggested"),
  },
  values: {
    ListByIdQuery: about,
    listAddMemberSlotQuery: (data, response) => {
      const [user, found] = [variable(response, "userId"), memberships(data)];
      if (!user || !found) return;
      offered.set(user, variable(response, "cursor") ? [...(offered.get(user) ?? []), ...found] : found);
      if (offered.size > 10) offered.delete(offered.keys().next().value!);
      info(`member:${user}`, { lists: offered.get(user), at: Date.now() });
    },
  },
  items: {
    /** What X says below "Your Lists" when there are none. Elsewhere the app has words of its own for an empty list. */
    TimelineMessagePrompt: content => (/^\/\w+\/lists$/.test(document.location.pathname) && content.content?.body_text
      ? { kind: "note", data: { text: string(content.content.body_text, 200) } } : null),
  },
  place: path => {
    if (path === "/i/lists/suggested") return "lists:discover";
    const [, id, part = ""] = /^\/i\/lists\/(\d{1,20})(?:\/(members\/suggested|members|subscribers))?$/.exec(path) ?? [];
    if (id) return `${{ "": "list", members: "members", subscribers: "subscribers" }[part] ?? "suggested"}:${id}`;
    const [, handle = "", on] = /^\/(\w{1,15})\/lists(\/memberships)?$/.exec(path) ?? [];
    return handle && handle !== "i" ? `lists:${on ? "on:" : ""}${handle.toLowerCase()}` : "";
  },
  forget: () => offered.clear(),
};
