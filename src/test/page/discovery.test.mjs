import assert from "node:assert/strict";
import test from "node:test";

globalThis.MutationObserver = class {};
const { all } = await import("../../page/areas/index.ts");
delete globalThis.MutationObserver;
const { timeline } = await import("../../page/timeline.ts");
const { viewEvidence } = await import("../../page/evidence.ts");

test("Highlights needs a visible tab on the current profile at the time of the tap", () => {
  const tab = { href: "https://x.com/Example/highlights", getClientRects: () => [1], closest: () => null };
  const doc = {
    location: { origin: "https://x.com", pathname: "/example/media" },
    querySelectorAll: css => css === 'a[role="tab"][href]' ? [tab] : [],
  };
  const shown = () => viewEvidence(doc, { target: "highlights example" }).revision;
  assert.equal(shown(), "1");
  doc.location.pathname = "/other";
  assert.equal(shown(), "0");
  doc.location.pathname = "/example/status/42";
  assert.equal(shown(), "0");
  doc.location.pathname = "/example";
  for (const href of ["https://x.com/other/highlights", "https://x.com/example/highlights?next=/home",
    "https://other.example/example/highlights", "https://x.com/example/media"]) {
    tab.href = href;
    assert.equal(shown(), "0");
  }
  tab.href = "https://x.com/example/highlights";
  tab.closest = () => ({ hidden: true });
  assert.equal(shown(), "0");
  tab.closest = () => null;
  tab.getClientRects = () => [];
  assert.equal(shown(), "0");
  tab.getClientRects = () => [1];
  doc.location.origin = "https://other.example";
  assert.equal(shown(), "0");
});

const event = fields => all("items").TimelineEventSummary({ title: "Final", ...fields }).data;

test("event display values need explicit evidence on this card", () => {
  assert.equal(event({ score: "0–0" }).score, "0–0");
  const match = event({ score_label: "East 3 - 2 West", start_time_label: "Today at 18:00" });
  assert.equal(match.score, "East 3 - 2 West");
  assert.equal(match.start, undefined);
  assert.equal(event({ time_string: "Tomorrow at 3 PM" }).start, "Tomorrow at 3 PM");
  assert.equal(event({ start_time_label: "21:00 UTC" }).start, "21:00 UTC");
  assert.equal(event({ start_time_ms: "1800000000000" }).startMs, 1800000000000);
  for (const fields of [
    { title: "Final 3-1", description: "18:00", nested: { score: "4-1" } },
    { score: "2026-12-01", start_time_ms: 1234, time_string: "25:90" },
    { score: 4, start_time_ms: [], start_time_label: "3 PM\naccount" },
    { score: "0-1", promotedMetadata: { promoted_trend_description: "4-2" } },
    { score: "1-2", promoted_metadata: {} },
  ]) {
    const data = event(fields);
    assert.equal(data.score, undefined);
    assert.equal(data.start, undefined);
    assert.equal(data.startMs, undefined);
  }
});

test("a replacement withdraws the old score and leaves the next event alone", () => {
  const entry = (entry_id, fields) => ({
    entry_id, content: { itemContent: { __typename: "TimelineEventSummary", title: entry_id, ...fields } },
  });
  const { rows } = timeline({ instructions: [
    { __typename: "TimelineAddEntries", entries: [entry("one", { score: "1-0" }), entry("two", { score: "2-2" })] },
    { __typename: "TimelineReplaceEntry", entry: entry("one", { start_time_label: "Friday 17:00" }) },
  ] });
  assert.equal(rows[0].data.score, undefined);
  assert.equal(rows[0].data.start, "Friday 17:00");
  assert.equal(rows[1].data.score, "2-2");
});
