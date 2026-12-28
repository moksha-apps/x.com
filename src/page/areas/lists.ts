import type { Command, PageRuntime, Step } from "@moksha/page";
import { first, pick, variable, type Area, type Call, type Json } from "../area.ts";
import { approach, byText, covered } from "../dom.ts";
import { begin, settled } from "../evidence.ts";
import { viewer } from "../identity.ts";
import { images } from "../network.ts";
import { author, https, string } from "../post.ts";
import { source } from "../source.ts";
import { info } from "../store.ts";
import { answerButton, SLOW } from "./people.ts";

// X's Lists: the ones someone keeps or follows, one List with its people, and X's own forms for them.

const number = (id: string) => { if (!/^\d{1,20}$/.test(id)) throw new Error("No such List"); };

const cover = (about: Json) =>
  https((about.custom_banner ?? about.custom_banner_media_results?.result?.media_info ?? about.default_banner_media?.media_info ?? about.default_banner_media)?.original_img_url);

function about(data: Json) {
  const list = data.list_by_rest_id_v2;
  const id = string(list?.rest_id, 20);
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

/** The button that puts a person on one of the reader's Lists or takes them off. Two Lists can share a name, so the row is known by the numbers it was drawn from. */
const memberButton = (doc: Document, user: string, id: string) =>
  [...doc.querySelectorAll<HTMLButtonElement>('[role="dialog"] button')].find(button => /^(Add|Remove)$/.test(button.textContent?.trim() ?? "")
    && source(button, props => (props.list?.rest_id && props.userId ? props.list.rest_id === id && props.userId === user : null))) ?? null;

/** A click on a button known by its words, scrolled clear of X's bars first. */
function press(doc: Document, css: string, button: Element): Step[] {
  const click: Step = { op: "click", target: byText(doc, css, button) };
  return [...approach(button), click];
}

interface Change extends Call { id: string; on: boolean }

const setListMember: Command<Change & { user: string }> = ({ document }, args) => {
  number(args.id);
  number(args.user);
  const button = memberButton(document, args.user, args.id);
  if (!button) throw new Error("The List is not in the dialog");
  if ((button.textContent?.trim() === "Remove") === args.on) return { satisfied: true };
  const steps = press(document, '[role="dialog"] button', button);
  return {
    steps,
    guard: (element: Element | null, completed: number) => {
      if (completed < steps.length - 1) return true;
      if (!element || element !== memberButton(document, args.user, args.id)) return false;
      begin({
        ...pick(args), by: args.on ? "/ListMemberAdd" : "/setListMembershipRemoveMutation", names: sent => sent.listId === args.id && sent.userId === args.user,
        proof: data => (args.on ? data?.list_member_add_v4?.__typename === "AddListMemberSuccessResult" : !!data?.list_member_remove_v3?.id),
      });
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
  };
};

/** The button on a List's own page. X draws it twice, and one of them only once the page has moved. */
function followButton(doc: Document, id: string): HTMLButtonElement | null {
  if (doc.location.pathname !== `/i/lists/${id}`) return null;
  const found = [...doc.querySelectorAll<HTMLButtonElement>("main button")].filter(button => /^(Follow|Following)$/.test(button.textContent?.trim() ?? "") && !button.closest("article"));
  return found.find(button => button.getClientRects().length && !covered(button)) ?? found[0] ?? null;
}

const setListFollowed: Command<Change> = ({ document }, args) => {
  number(args.id);
  const button = followButton(document, args.id);
  if (!button) throw new Error("The List is not open");
  if ((button.textContent?.trim() === "Following") === args.on) return { satisfied: true };
  const steps = press(document, "main button", button);
  return {
    steps,
    guard: (element: Element | null, completed: number) => {
      if (completed < steps.length - 1) return true;
      if (!element || (element.textContent?.trim() === "Following") === args.on) return false;
      // The answer still says how it was before, so its name is the proof.
      begin({ ...pick(args), by: args.on ? "/followListButtonSubscribeMutation" : "/followListButtonUnsubscribeMutation",
        names: sent => sent.listId === args.id, proof: data => !!(args.on ? data?.list_subscribe_v3 : data?.list_unsubscribe_v3)?.id });
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
  };
};

/** The pin beside one of the reader's Lists, on the page that holds them all. */
const pinButton = (doc: Document, id: string) => [...doc.querySelectorAll<HTMLButtonElement>('button[aria-label="Pin List"], button[aria-label="Unpin List"]')]
  .find(button => button.closest('[role="link"]')?.querySelector(`a[href="/i/lists/${id}"]`)) ?? null;

const setListPinned: Command<Change> = ({ document }, args) => {
  number(args.id);
  const button = pinButton(document, args.id);
  if (!button) throw new Error("The List is not on the page");
  const label = button.getAttribute("aria-label")!;
  if ((label === "Unpin List") === args.on) return { satisfied: true };
  const css = `button[aria-label="${label}"]`;
  const steps: Step[] = [{ op: "click", target: { css, nth: [...document.querySelectorAll(css)].indexOf(button) } }];
  steps.unshift(...approach(button));
  return {
    steps,
    guard: (element: Element | null, completed: number) => {
      if (completed < steps.length - 1) return true;
      if (!element || element !== pinButton(document, args.id)) return false;
      begin({
        ...pick(args), by: args.on ? "/pinListButtonPinMutation" : "/pinListButtonUnpinMutation", names: sent => sent.listId === args.id,
        proof: data => (args.on ? data?.pin_timeline?.__typename === "PinTimelineSuccessResult" : data?.unpin_timeline?.__typename === "UnpinTimelineSuccessResult"),
      });
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
  };
};

const NAME = '[role="dialog"] input[maxlength="25"]';
const TEXT = '[role="dialog"] textarea[maxlength="100"]';
const HIDE = '[role="dialog"] [role="checkbox"]';
const FILE = '[role="dialog"] input[type="file"]';

/** Which of X's two forms is open: "new", or the number of the List that is being changed. */
const formOf = (path: string) => (path === "/i/lists/create" ? "new" : /^\/i\/lists\/(\d{1,20})\/info$/.exec(path)?.[1] ?? "");
const checked = (doc: Document) => doc.querySelector(HIDE)?.getAttribute("aria-checked") === "true";

let form = "";
let told = false;
/** The covers chosen since the form opened, which live only in this page until they are saved. */
let covers: string[] = [];

function chosen(doc: Document): number {
  const address = [...doc.querySelectorAll<HTMLImageElement>('[role="dialog"] img')].map(image => image.src).find(src => src.startsWith("blob:"));
  if (!address) return 0;
  if (!covers.includes(address)) covers.push(address);
  return covers.indexOf(address) + 1;
}

/** X's form opens with what the List says now. */
function look(page: PageRuntime) {
  const doc = page.document;
  const now = formOf(doc.location.pathname);
  if (now !== form) {
    // X crops a chosen photo from the picture it draws, so pictures must load while its form is open.
    if (!!now !== !!form) images(page, "list", !!now);
    if (form) info(`form:${form}`, { open: false });
    form = now;
    told = false;
    covers = [];
  }
  const [name, text] = [doc.querySelector<HTMLInputElement>(NAME), doc.querySelector<HTMLTextAreaElement>(TEXT)];
  if (!form || told || !name || !text || !doc.querySelector(HIDE)) return;
  told = true;
  info(`form:${form}`, { open: true, since: Date.now(), name: name.value, text: text.value, private: checked(doc),
    cover: https([...doc.querySelectorAll<HTMLImageElement>('[role="dialog"] img')].map(image => image.src).find(src => src.includes("pbs.twimg.com/"))) });
}

const placeCover: Command<Call & { form: string; file: string }> = ({ document }, args) => {
  if (formOf(document.location.pathname) !== args.form || !document.querySelector(FILE)) throw new Error("The form is not open");
  const before = chosen(document);
  return {
    steps: [{ op: "attachFiles", target: { css: FILE }, files: [args.file] }, { op: "click", target: answerButton("Apply"), timeoutMs: SLOW }],
    until: () => chosen(document) > before,
    deadlineMs: 14_000,
  };
};

/** Fills X's form and saves it. A new List's number is told as `made`, with the write it came from. */
const saveList: Command<Call & { form: string; name: string; text: string; private: boolean; cover: boolean }> = ({ document }, args) => {
  const [name, text] = [document.querySelector<HTMLInputElement>(NAME), document.querySelector<HTMLTextAreaElement>(TEXT)];
  if (formOf(document.location.pathname) !== args.form || !name || !text) throw new Error("The form is not open");
  if (args.cover && !chosen(document)) throw new Error("The photo is gone");
  const steps: Step[] = [
    ...(name.value === args.name ? [] : [{ op: "fill" as const, target: { css: NAME }, value: args.name }]),
    ...(text.value === args.text ? [] : [{ op: "fill" as const, target: { css: TEXT }, value: args.text }]),
    ...(checked(document) === args.private ? [] : [{ op: "click" as const, target: { css: HIDE } }]),
    { op: "click", target: answerButton(args.form === "new" ? "Next" : "Save"), timeoutMs: 2_000 },
  ];
  return {
    steps,
    guard: (element: Element | null, completed: number) => {
      if (!element) return false;
      if (completed < steps.length - 1) return true;
      if (name.value !== args.name || text.value !== args.text || checked(document) !== args.private) return false;
      begin({
        ...pick(args), by: args.form === "new" ? "/ListCreate" : "/listEditSlotUpdateMutation", names: sent => sent.name === args.name && (args.form === "new" || sent.listId === args.form),
        proof: data => {
          const saved = args.form === "new" ? data?.list_create_v2 : data?.list_update_v2;
          if (saved?.name !== args.name) return false;
          if (args.form === "new") made(saved.id, args.target);
          return true;
        },
      });
      return true;
    },
    until: () => settled(args.submissionId),
    // A cover is sent before the words.
    deadlineMs: args.cover ? 30_000 : 14_000,
  };
};

function made(name: unknown, by: string) {
  try {
    const id = /^List:(\d{1,20})$/.exec(atob(String(name ?? "")))?.[1];
    if (id) info("made", { id, by, at: Date.now() });
  } catch { /* The reader still finds the new List among their own. */ }
}

const deleteList: Command<Call & { id: string }> = ({ document }, args) => {
  number(args.id);
  const path = `/i/lists/${args.id}/info`;
  if (document.location.pathname !== path) throw new Error("The form is not open");
  return {
    steps: [{ op: "click", target: answerButton("Delete List"), timeoutMs: SLOW },
      { op: "click", target: { css: '[role="alertdialog"] button', text: "Delete", exact: true }, timeoutMs: SLOW }],
    guard: (element: Element | null, completed: number) => {
      if (!element || document.location.pathname !== path) return false;
      if (completed === 1) begin({ ...pick(args), by: "/listEditSlotDeleteMutation", names: sent => sent.listId === args.id, proof: data => data?.list_delete === "Done" });
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
  };
};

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
  views: {
    listfollow: (doc, id) => { const button = followButton(doc, id); return button ? (button.textContent?.trim() === "Following" ? 2 : 1) : 0; },
    listpin: (doc, id) => { const button = pinButton(doc, id); return button ? (button.getAttribute("aria-label") === "Unpin List" ? 2 : 1) : 0; },
    /** For `member <list>/<person>`: 1 when the person is not on the List, 2 when they are. */
    member: (doc, name) => { const [id = "", user = ""] = name.split("/"); const button = memberButton(doc, user, id); return button ? (button.textContent?.trim() === "Remove" ? 2 : 1) : 0; },
    /** X's form is ready to be filled in. */
    form: (doc, name) => Number(form === name && told && formOf(doc.location.pathname) === name),
    cover: chosen,
  },
  writes: ["/followListButtonSubscribeMutation", "/followListButtonUnsubscribeMutation", "/pinListButtonPinMutation", "/pinListButtonUnpinMutation",
    "/ListMemberAdd", "/setListMembershipRemoveMutation", "/ListCreate", "/listEditSlotUpdateMutation", "/listEditSlotDeleteMutation"],
  commands: { setListMember, setListFollowed, setListPinned, placeCover, saveList, deleteList },
  look,
};
