import assert from "node:assert/strict";
import test from "node:test";

// The area registry also initializes chat's observer. No page is opened.
globalThis.MutationObserver = class {};
const { all } = await import("../../page/areas/index.ts");
delete globalThis.MutationObserver;
const { sendPost } = all("commands");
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
  return { choices, args };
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
