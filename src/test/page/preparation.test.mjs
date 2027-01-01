import assert from "node:assert/strict";
import test from "node:test";

globalThis.MutationObserver = class {};
const { all } = await import("../../page/areas/index.ts");
delete globalThis.MutationObserver;
const { reading } = await import("../../page/effects.ts");
const { viewEvidence } = await import("../../page/evidence.ts");
const { writing } = await import("../../page/areas/writing.ts");
const commands = reading(all("commands"));
const target = "prepared 12345678-1234-1234-1234-123456789abc";

function editor(t, reply = "", quote = "") {
  t.mock.timers.enable({ apis: ["setTimeout"] });
  const props = { inReplyToTweetId: reply || null, quoteTweetId: quote || null };
  const fiber = memoizedProps => {
    const root = { memoizedProps, stateNode: {} };
    root.stateNode.current = root;
    return root;
  };
  const search = reply ? "?in_reply_to=" + reply : quote ? "?quote_tweet_id=" + quote : "";
  const location = globalThis.location = { origin: "https://x.com", pathname: "/compose/post", search, hash: "" };
  const doc = globalThis.document = {
    location, cookie: "twid=u=1", defaultView: { __INITIAL_DATA__: { viewerId: "1", viewerScreenName: "sample" } },
    querySelectorAll(css) {
      if (css.includes("textarea")) return inputs;
      if (css.endsWith(" form")) return [field.form];
      if (css.includes("Who can reply")) return [who];
      if (css === '[role="dialog"]') return [dialog];
      return [];
    },
    querySelector(css) { return css.endsWith(" article") && quote ? form : null; },
  };
  const visible = {
    ownerDocument: doc, isConnected: true,
    getBoundingClientRect: () => ({ width: 200, height: 44 }),
    closest: css => css === '[role="dialog"]' ? dialog : css === "form" ? form : null,
  };
  const dialog = { ...visible, querySelectorAll: () => [] };
  const name = { textContent: "@sample", __reactFiber$author: fiber({ restId: reply || quote }) };
  const form = {
    ...visible, __reactFiber$fixture: fiber(props),
    contains: node => node === field || node === who,
    querySelector: css => css === "span[dir=ltr]" && quote ? name : null,
    querySelectorAll: css => css === "span[dir=ltr]" && quote ? [name] : [],
  };
  const who = { ...visible, getAttribute: () => "Who can reply: Everyone" };
  const field = { ...visible, form, value: "" };
  const inputs = [field];
  const args = { owner: "1", target: target + " ~run", submissionId: "one", attemptId: "two",
    path: location.pathname + search, text: "Two lines\nof text 🌲", reply, quote, handle: reply || quote ? "sample" : "" };
  t.after(() => { writing.forget(); delete globalThis.document; delete globalThis.location; });
  return { doc, args, field, inputs, dialog, props, who, name, plan: () => commands.preparePost({ document: doc }, args),
    revision: () => viewEvidence(doc, { ...args, target }).revision };
}

for (const [kind, reply, quote] of [["post", "", ""], ["reply", "12", ""], ["quote", "", "12"]]) {
  test("reviewing a " + kind + " fills only the verified textarea once", t => {
    const { revision, plan, args, field } = editor(t, reply, quote);
    const transfer = plan();
    assert.equal(revision(), "0");
    assert.deepEqual(transfer.steps.map(step => step.op), ["fill"]);
    assert.equal(transfer.steps[0].value, args.text);
    assert.equal(transfer.steps[0].target.strict, true);
    assert.equal(transfer.guard(field, 0), true);
    assert.equal(transfer.guard(field, 0), false);
    assert.equal(revision(), "0");
    field.value = args.text;
    assert.equal(transfer.until(), true);
    assert.equal(revision(), "1");
    field.value += "!";
    assert.equal(revision(), "0");
    field.value = args.text;
    t.mock.timers.tick(12_001);
    assert.equal(revision(), "0");
  });
}

test("a changed target, document, owner, audience or field blocks even the first input", t => {
  const { doc, field, inputs, dialog, props, plan, who } = editor(t, "12");
  const ok = plan();
  const guard = () => ok.guard(field, 0);
  field.value = "A website draft";
  assert.throws(plan);
  assert.equal(guard(), false);
  field.value = "";
  props.inReplyToTweetId = "13";
  assert.equal(guard(), false);
  props.inReplyToTweetId = "12";
  props.quoteTweetId = "14";
  assert.equal(guard(), false);
  props.quoteTweetId = null;
  props.communityId = "15";
  assert.equal(guard(), false);
  delete props.communityId;
  doc.cookie = "twid=u=2";
  assert.equal(guard(), false);
  doc.cookie = "twid=u=1";
  const before = field.form;
  field.form = { ...before };
  assert.equal(guard(), false);
  field.form = before;
  inputs.push({ ...field });
  assert.equal(guard(), false);
  inputs.pop();
  field.readOnly = true;
  assert.equal(guard(), false);
  field.readOnly = false;
  const label = who.getAttribute;
  who.getAttribute = () => "Who can reply: Verified accounts";
  assert.equal(guard(), false);
  who.getAttribute = label;
  dialog.querySelectorAll = css => css.includes("media") ? [{}] : [];
  assert.equal(guard(), false);
  dialog.querySelectorAll = () => [];
  globalThis.document = { ...doc };
  assert.equal(guard(), false);
  globalThis.document = doc;
  assert.equal(ok.guard(dialog, 0), false);
  assert.equal(guard(), true);
});

test("missing model IDs and conflicting quote previews never fall back to the address", t => {
  const { props, name, plan, args, field } = editor(t, "", "12");
  const guard = plan().guard;
  name.textContent = "@different";
  assert.equal(guard(field, 0), false);
  name.textContent = "@sample";
  delete props.inReplyToTweetId;
  assert.throws(plan);
  props.inReplyToTweetId = null;
  args.reply = "12";
  assert.throws(plan);
  assert.throws(() => commands.sendPost({}, args), /made on X/);
});

test("readiness reports late audience and occupied fields without entering or posting text", t => {
  const { doc, field, who, inputs, plan } = editor(t, "12");
  const state = () => viewEvidence(doc, { target: "editorState 1" }).revision;
  assert.equal(state(), "1");
  assert.equal(viewEvidence(doc, { target: "editorState 2" }).revision, "0");
  const label = who.getAttribute;
  who.getAttribute = () => "";
  assert.equal(state(), "5");
  assert.throws(plan);
  who.getAttribute = label;
  inputs.push({ ...field });
  assert.equal(state(), "3");
  inputs.pop();
  field.value = "Prior draft";
  assert.equal(state(), "4");
  assert.throws(plan);
  assert.equal(field.value, "Prior draft");
  field.value = "";
  assert.equal(state(), "1");
  assert.deepEqual(plan().steps.map(step => step.op), ["fill"]);
});

test("only the exact parent can supply a hidden Everyone marker in the same reply form", t => {
  const { doc, field, props, who, plan, args, revision } = editor(t, "12");
  who.getBoundingClientRect = () => ({ width: 0, height: 0 });
  const review = plan();
  assert.deepEqual(review.steps.map(step => step.op), ["fill"]);
  const guard = () => review.guard(field, 0);
  doc.location.search = "?in_reply_to=13";
  assert.equal(guard(), false);
  doc.location.search = "?in_reply_to=12";
  props.inReplyToTweetId = "13";
  assert.equal(guard(), false);
  props.inReplyToTweetId = "12";
  const closest = who.closest;
  who.closest = css => css === "form" ? null : closest(css);
  assert.equal(guard(), false);
  who.closest = closest;
  const select = doc.querySelectorAll;
  for (const markers of [[], [who, { ...who }]]) {
    doc.querySelectorAll = css => css.includes("Who can reply") ? markers : select(css);
    assert.equal(guard(), false);
  }
  doc.querySelectorAll = select;
  assert.equal(guard(), true);
  field.value = args.text;
  assert.equal(revision(), "1");
  who.getAttribute = () => "Who can reply: Verified accounts";
  assert.equal(revision(), "0");
});

for (const quote of ["", "12"]) {
  test("a hidden audience still blocks " + (quote ? "a quote" : "a new post"), t => {
    const { plan, who } = editor(t, "", quote);
    who.getBoundingClientRect = () => ({ width: 0, height: 0 });
    assert.throws(plan);
  });
}
