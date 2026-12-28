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
