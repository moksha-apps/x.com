import assert from "node:assert/strict";
import test from "node:test";

// The area registry also initializes chat's observer. No page is opened.
globalThis.MutationObserver = class {};
const { all } = await import("../../page/areas/index.ts");
delete globalThis.MutationObserver;
const { sendPost } = all("commands");
const { settle, viewEvidence } = await import("../../page/evidence.ts");
const end = 1_800_000_000_000;

function poll(t) {
  const field = { value: "Which tree?", querySelectorAll: () => [] };
  const choices = ["Oak", "Pine"];
  const path = "/compose/post";
  globalThis.location = { pathname: path, search: "" };
  globalThis.document = {
    querySelectorAll(css) {
      if (css.includes("textarea")) return [field];
      if (css.endsWith(" button")) return [{ getAttribute: () => "Post" }];
      return [];
    },
    querySelector(css) {
      const at = /Choice (\d)/.exec(css);
      return at && choices[at[1] - 1] ? { value: choices[at[1] - 1] } : null;
    },
  };
  t.after(() => {
    delete globalThis.document;
    delete globalThis.location;
  });
  const args = {
    target: "send example", submissionId: "test", attemptId: "test", path, texts: [field.value],
    media: [[]], poll: [...choices], pollEnd: end, reply: "", quote: "", handle: "", at: 0, audience: "",
  };
  return { choices, args, field };
}

test("a poll expiring while the composer waits cannot reach the send button", t => {
  const { args } = poll(t);
  let now = end - 300_000;
  t.mock.method(Date, "now", () => now);
  const command = sendPost(null, args);
  assert.equal(command.steps.length, 1);
  assert.equal(command.steps[0].target.text, "Post");
  now++;
  assert.equal(command.guard({}), false);
  assert.throws(() => sendPost(null, args), /holds something else/);
});

test("the final guard rejects a changed choice or a replaced composer", t => {
  const { choices, args } = poll(t);
  t.mock.method(Date, "now", () => end - 900_000);
  const command = sendPost(null, args);
  choices[1] = "Maple";
  assert.equal(command.guard({}), false);
  choices[1] = "Pine";
  globalThis.location.pathname = "/home";
  assert.equal(command.guard({}), false);
});

test("a custom poll deadline cannot exceed seven days", t => {
  const { args } = poll(t);
  t.mock.method(Date, "now", () => end - 604_800_001);
  assert.throws(() => sendPost(null, args), /holds something else/);
  args.pollEnd = 0;
  assert.equal(sendPost(null, args).steps.length, 1);
});

test("an unexpected community or an oversized field stops submission at the final guard", t => {
  const { args, field } = poll(t);
  args.pollEnd = 0;
  const command = sendPost(null, args);
  const root = { memoizedProps: {}, stateNode: {} };
  root.stateNode.current = root;
  const read = document.querySelector;
  document.querySelector = css => css.endsWith(" form") ? { __reactFiber$fixture: root } : read(css);
  assert.equal(command.guard({}), true);
  root.memoizedProps.communityId = "123";
  assert.equal(command.guard({}), false);
  delete root.memoizedProps.communityId;
  field.value = args.texts[0] = "x".repeat(4_001);
  assert.equal(command.guard({}), false);
});

test("only a matched refusal with the duplicate code distinguishes a duplicate", t => {
  const { args } = poll(t);
  args.pollEnd = 0;
  const start = () => assert.equal(sendPost(null, args).guard({}), true);
  const result = (token = "example") => viewEvidence(null, { target: "postRefusal " + token }).revision;
  const response = {
    method: "POST", status: 200, url: "https://x.com/i/api/graphql/fixture/CreateTweet",
    requestBody: JSON.stringify({ variables: { tweet_text: args.texts[0] } }),
    body: JSON.stringify({ errors: [{ code: 187 }] }), sentAt: end,
  };
  t.mock.method(Date, "now", () => end);
  start();
  settle({ ...response, sentAt: end - 1 });
  settle({ ...response, requestBody: "{}" });
  settle({ ...response, url: "https://example.org/CreateTweet" });
  settle({ ...response, body: JSON.stringify({ errors: [{ code: 187 }], data: { other: true } }) });
  assert.equal(result(), "0");
  settle(response);
  assert.equal(result(), "2");
  assert.equal(result("another"), "0");
  args.target = "send next";
  start();
  assert.equal(result(), "0");
  settle({ ...response, body: JSON.stringify({ errors: [{ code: 187 }, { code: 88 }] }) });
  assert.equal(result("next"), "1");
  start();
  settle({ ...response, body: JSON.stringify({ errors: [{ message: "duplicate" }] }) });
  assert.equal(result("next"), "1");
});

test("posting visibility belongs to the current verified account", async () => {
  const { publishSelf, setSelf } = await import("../../page/self.ts");
  const boot = { viewerId: "1", viewerScreenName: "First" };
  const doc = { location: { origin: "https://x.com" }, cookie: "twid=u=1",
    defaultView: { __INITIAL_DATA__: boot }, querySelector: () => null };
  let result;
  publishSelf({ document: doc, feed: () => ({ set: value => { result = value; } }) });
  setSelf({ rest_id: "2", privacy: { protected: false } });
  assert.equal(result.protectedPosts, undefined);
  setSelf({ rest_id: "1", privacy: { protected: true } });
  assert.equal(result.protectedPosts, true);
  boot.viewerId = "2";
  boot.viewerScreenName = "Second";
  doc.cookie = "twid=u=2";
  publishSelf();
  assert.equal(result.protectedPosts, undefined);
  setSelf({ rest_id: "2", privacy: { protected: false } });
  assert.equal(result.protectedPosts, false);
});
