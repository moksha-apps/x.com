import assert from "node:assert/strict";
import test from "node:test";

globalThis.MutationObserver = class {};
const { all } = await import("../../page/areas/index.ts");
delete globalThis.MutationObserver;
const { connect } = await import("../../page/store.ts");
const notice = all("items").TimelineNotification;
const update = all("values").NotificationsTimeline;

test("a verified actor beyond the eight displayed faces still counts", () => {
  const group = badge => notice({
    rich_message: { text: "Nine accounts liked your post" },
    template: { from_users: Array.from({ length: 9 }, (_, i) => ({
      id_results: { result: { rest_id: String(i), core: { screen_name: "actor" + i }, ...(i === 8 ? badge : {}) } },
    })) },
  }).data;
  for (const badge of [{ verification: { verified_type: "Business" } }, { is_blue_verified: true }, { legacy: { verified_type: "Government" } }]) {
    const data = group(badge);
    assert.equal(data.people.length, 8);
    assert.equal(data.hasVerifiedActor, true);
  }
  assert.equal(group({ verification: { is_blue_verified: false }, is_blue_verified: true }).hasVerifiedActor, false);
  assert.equal(group({ legacy: { verified: true } }).hasVerifiedActor, false);
  assert.equal(group({ is_blue_verified: "false" }).hasVerifiedActor, false);
});

test("unread boundaries compare exact positions and reset independently on refresh", () => {
  const published = {};
  connect({ feed: (_, key) => ({ publish: rows => { published[key] = JSON.parse(rows.map(row => row.value.text).join("")).unread; } }) });
  function page(entries, seen, variables = {}) {
    const instructions = [{ entries: entries.map(([entry_id, sort_index]) => ({ entry_id, sort_index })) }];
    if (seen !== undefined) instructions.push({ __typename: "TimelineMarkEntriesUnreadGreaterThanSortIndex", sort_index: seen });
    update({ viewer_v2: { user_results: { result: { notification_timeline: { timeline: { instructions } } } } } },
      { requestBody: JSON.stringify({ variables }) });
  }
  page([["read", "9007199254740992"], ["new", "9007199254740993"], ["cursor-more", "9999999999999999"]], "9007199254740992");
  assert.deepEqual(published["notifications:all"], ["new"]);
  page([["new", "9007199254740993"], ["bad", "7x"], ["old", "90"]], undefined, { cursor: "more" });
  assert.deepEqual(published["notifications:all"], ["new"]);
  page([["mention", "2"]], 0, { timelineType: "Mentions" });
  page([], undefined);
  assert.deepEqual(published["notifications:all"], []);
  assert.deepEqual(published["notifications:mentions"], ["mention"]);
  page(Array.from({ length: 120 }, (_, i) => ["key" + i, String(i)]), "0");
  assert.equal(published["notifications:all"].length, 100);
  assert.equal(published["notifications:all"][0], "key119");
});
