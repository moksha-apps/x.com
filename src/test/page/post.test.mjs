import assert from "node:assert/strict";
import test from "node:test";
import { post } from "../../page/post.ts";

const end = 2000000000000;
const eligible = { is_edit_eligible: true, editable_until_msecs: String(end), edits_remaining: "1" };
const sample = {
  __typename: "Tweet", rest_id: "12", details: { full_text: "hello" },
  core: { user_results: { result: { rest_id: "18", core: { screen_name: "sample" }, privacy: { protected: false } } } },
};
const read = edit_control => post({ ...sample, edit_control });

test("edit permission needs a positive balance, a deadline and explicit eligibility", () => {
  assert.equal(read(eligible).editableUntil, end);
  for (const edits of [undefined, {}, { ...eligible, is_edit_eligible: "true" },
    { ...eligible, edits_remaining: 0 }, { ...eligible, editable_until_msecs: "not a time" }]) {
    assert.equal(read(edits).editableUntil, undefined);
  }
});

test("history belongs to a chain of distinct identifiers that includes this post", () => {
  assert.equal(read({ edit_tweet_ids: ["10", "12"] }).edited, true);
  for (const ids of [["12"], ["10", "11"], ["12", "12"], ["12", "unknown"]]) {
    assert.equal(read({ edit_tweet_ids: ids }).edited, undefined);
  }
});

test("an unavailable post cannot inherit edit controls", () => {
  assert.equal(post({ ...sample, details: null, edit_control: eligible }), null);
  const quoted = post({ ...sample, quoted_tweet_results: { result: { ...sample, rest_id: "15", edit_control: eligible } } });
  assert.equal(quoted.editableUntil, undefined);
});

test("media restrictions stay with the correct photo", () => {
  const image = { type: "photo", media_url_https: "https://pbs.twimg.com/media/sample.jpg" };
  const photos = post({ ...sample, media_entities2: [
    { ...image, allow_download_status: { allow_download: false } }, image, { ...image, is_downloadable: false },
  ] }).media;
  assert.deepEqual(photos.map(photo => photo.downloadBlocked), [true, undefined, true]);
});

test("thread membership needs exact identifiers, never a truncated match", () => {
  const read = (parent, legacy) => post({ ...sample, reply_to_results: { rest_id: parent }, legacy });
  const linked = read("11", { conversation_id_str: "10" });
  assert.equal(linked.parent, "11");
  assert.equal(linked.thread, "10");
  assert.equal(read(undefined, { in_reply_to_status_id_str: "11" }).parent, "11");
  assert.equal(read("11", { in_reply_to_status_id_str: "10" }).threadExcluded, true);
  assert.equal(read("11", { is_quote_status: true }).threadExcluded, true);
  for (const id of ["11x", "1".repeat(21), 11, "-11", "0"]) {
    assert.equal(read(id, {}).threadExcluded, true);
    assert.equal(read("11", { conversation_id_str: id }).threadExcluded, true);
  }
});

test("a promoted or recommended reply is excluded even with the same author and parent", async () => {
  globalThis.MutationObserver = class {};
  await import("../../page/areas/index.ts");
  delete globalThis.MutationObserver;
  const { timeline } = await import("../../page/timeline.ts");
  const row = (entry_id, extra) => timeline({ instructions: [{ __typename: "TimelineAddEntries", entries: [
    { entry_id, content: { itemContent: { __typename: "TimelineTweet", ...extra,
      tweet_results: { result: { ...sample, reply_to_results: { rest_id: "11" } } } } } },
  ] }] }, "11").rows[0].post;
  assert.equal(row("tweet-12", {}).parent, "11");
  assert.equal(row("tweet-12", { promotedMetadata: {} }).ad, true);
  assert.equal(row("recommended-tweet-12", {}).threadExcluded, true);
  assert.equal(row("tweet-12", { social_context: { context_type: "Recommendation" } }).threadExcluded, true);
});

test("AI disclosure stays with the post that explicitly declares it", () => {
  const media = flag => ({ ...sample, content_disclosure: { ai_generated_disclosure: { has_ai_generated_media: flag } } });
  for (const value of [false, undefined, 1, "true"]) assert.equal(post(media(value)).ai, undefined);
  assert.equal(post(media(true)).ai, true);
  const outer = post({ ...sample, quoted_tweet_results: { result: { ...media(true), rest_id: "15" } } });
  assert.equal(outer.ai, undefined);
  assert.equal(outer.quote.ai, true);
});

test("article follow needs an explicit relationship for this author", () => {
  const result = sample.core.user_results.result;
  const relation = { following: false, blocking: false, blocked_by: false };
  const author = { ...result, follow_request_sent: false, relationship_perspectives: relation };
  const eligible = change => post({
    ...sample, article: { article_results: { result: { title: "Test" } } },
    core: { user_results: { result: { ...author, ...change } } },
  }).article.canFollow;
  assert.equal(eligible({}), true);
  assert.equal(eligible({ privacy: { protected: true } }), true);
  for (const change of [{ privacy: {} }, { follow_request_sent: true }, { follow_request_sent: undefined }])
    assert.equal(eligible(change), undefined);
  for (const key of Object.keys(relation)) for (const value of [true, undefined, "false"])
    assert.equal(eligible({ relationship_perspectives: { ...relation, [key]: value } }), undefined);
});

test("only an explicit bottom termination confirms the end of Home", async () => {
  globalThis.MutationObserver = class {};
  await import("../../page/areas/index.ts");
  delete globalThis.MutationObserver;
  const { timeline } = await import("../../page/timeline.ts");
  const { accept, connect, reject } = await import("../../page/store.ts");
  let latest;
  connect({ feed: () => ({ publish() {}, set(value) { latest = value; } }) });
  const home = "home:following";
  const entries = [
    { entry_id: "tweet-12", sort_index: "20", content: { itemContent: { __typename: "TimelineTweet", tweet_results: { result: sample } } } },
    { sort_index: "10", content: { __typename: "TimelineTimelineCursor", cursor_type: "Bottom", value: "again" } },
  ];
  const stop = direction => ({ __typename: "TimelineTerminateTimeline", direction });
  const page = (...steps) => timeline({ instructions: [{ __typename: "TimelineAddEntries", entries }, ...steps] });
  accept(home, page(), true);
  assert.equal(latest.more, true);
  accept(home, { ...page(), append: false, top: 10n });
  assert.equal(latest.more, false);
  assert.equal(latest.ended, false);
  for (const direction of ["Top", undefined, "unknown"]) assert.equal(page(stop(direction)).ended, false);
  accept(home, timeline({ instructions: [stop("Bottom")] }));
  assert.equal(latest.ended, true);
  assert.equal(latest.more, false);
  reject(home, "failed");
  assert.equal(latest.ended, false);
  accept(home, page(), true);
  assert.equal(latest.ended, false);
});
