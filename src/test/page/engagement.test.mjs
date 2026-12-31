import assert from "node:assert/strict";
import test from "node:test";

globalThis.MutationObserver = class {};
await import("../../page/areas/index.ts");
delete globalThis.MutationObserver;
const { commands } = await import("../../page/commands.ts");
const { reading } = await import("../../page/effects.ts");
const { forgetEvidence, settle, writeEvidence } = await import("../../page/evidence.ts");

function fixture(t, action = "like", on = true) {
  forgetEvidence();
  const at = 1_800_000_000_000;
  t.mock.method(Date, "now", () => at);
  const command = action === "like" ? "setLiked" : "setSaved";
  const args = { id: "12", target: action + " 12", owner: "1", on, submissionId: "sample", attemptId: "one" };
  const visible = { getBoundingClientRect: () => ({ width: 48, height: 48 }) };
  const main = {};
  const links = [];
  const articles = [];
  const holders = [];
  const doc = globalThis.document = {
    location: { origin: "https://x.com", pathname: "/home" },
    cookie: "twid=u=1",
    defaultView: { __INITIAL_DATA__: { viewerId: "1", viewerScreenName: "sample" } },
    querySelector: () => null,
    querySelectorAll(css) {
      if (css === "article") return articles;
      if (css === "main") return [main];
      return css === 'article [data-engagement-action="' + action + '"] button' ? [button] : [];
    },
  };
  globalThis.HTMLButtonElement = class {};
  t.after(() => {
    forgetEvidence();
    delete globalThis.document;
    delete globalThis.HTMLButtonElement;
  });
  const article = {
    ...visible,
    closest: css => css === "main" ? main : null,
    querySelectorAll(css) {
      if (css === 'a[href*="/status/"]') return links;
      return css === '[data-engagement-action="' + action + '"]' ? holders : [];
    },
  };
  articles.push(article);
  const link = id => ({ closest: css => css === "article" ? article : null, getAttribute: () => "/sample/status/" + id });
  links.push(link("12"));
  const holder = {
    closest: css => css === "article" ? article : null,
    getAttribute: () => null,
    querySelectorAll: () => [button],
  };
  holders.push(holder);
  const button = Object.assign(new HTMLButtonElement(), visible, {
    ownerDocument: doc, parentElement: holder, isConnected: true, pressed: String(!on),
    matches: () => false,
    getAttribute: key => key === "aria-pressed" ? button.pressed : null,
    closest(css) {
      if (css === "article") return article;
      if (css === "[data-engagement-action]") return holder;
      if (css.includes(":disabled") && button.disabled) return button;
      return null;
    },
  });
  const plan = () => reading(commands)[command]({ document: doc }, args);
  const read = () => writeEvidence(doc, args);
  const response = (operation, field, changes = {}) => ({
    method: "POST", status: 200, url: "https://x.com/i/api/graphql/fixture/" + operation, sentAt: at,
    requestBody: JSON.stringify({ variables: { tweet_id: args.id } }),
    body: JSON.stringify({ data: { [field]: "Done" } }), ...changes,
  });
  return { doc, args, plan, read, response, article, articles, links, link, holder, holders, button, at };
}

for (const [action, on, operation, field] of [
  ["like", true, "FavoriteTweet", "favorite_tweet"],
  ["like", false, "UnfavoriteTweet", "unfavorite_tweet"],
  ["bookmark", true, "CreateBookmark", "tweet_bookmark_put"],
  ["bookmark", false, "DeleteBookmark", "tweet_bookmark_delete"],
]) test(action + " " + on + " presses once and waits for the matching result", t => {
  const { plan, button, args, read, response } = fixture(t, action, on);
  const command = plan();
  assert.equal(command.steps.length, 1);
  assert.equal(command.steps[0].target.nth, 0);
  assert.equal(command.guard(button), true);
  assert.equal(command.guard(button), false);
  button.pressed = String(on);
  assert.deepEqual(plan(), { satisfied: true });
  assert.equal(read().accepted, undefined);
  settle(response(operation, field));
  assert.equal(command.until(), true);
  assert.equal(read().accepted, true);
  args.attemptId = "different";
  assert.equal(read().accepted, undefined);
});

test("a changed article, account, direction or button blocks the last step", t => {
  const { plan, doc, article, articles, args, button, links, link, holders, holder } = fixture(t);
  const { guard } = plan();
  assert.equal(guard({ ...button }), false);
  button.pressed = "true";
  assert.equal(guard(button), false);
  button.pressed = "false";
  button.disabled = true;
  assert.equal(guard(button), false);
  button.disabled = false;
  holder.getAttribute = () => "true";
  assert.equal(guard(button), false);
  holder.getAttribute = () => null;
  holders.push(holder);
  assert.equal(guard(button), false);
  holders.pop();
  links.push(link("13"));
  assert.equal(guard(button), false);
  links.pop();
  articles.push({ ...article, querySelectorAll: css => css.startsWith("a") ? [{ getAttribute: () => "/x/status/12", closest: c => c === "article" ? articles[1] : null }] : [] });
  assert.equal(guard(button), false);
  articles.pop();
  doc.cookie = "twid=u=2";
  assert.equal(guard(button), false);
  doc.cookie = "twid=u=1";
  args.on = false;
  assert.equal(guard(button), false);
  args.on = true;
  args.target = "bookmark 12";
  assert.equal(guard(button), false);
  args.target = "like 12";
  assert.equal(guard(button), true);
});

test("a nested, missing or ambiguous control is never selected by position", t => {
  const { plan, holder, article, button } = fixture(t);
  holder.closest = css => css === "article" ? {} : null;
  assert.throws(plan);
  holder.closest = css => css === "article" ? article : {};
  assert.throws(plan);
  holder.closest = css => css === "article" ? article : null;
  button.isConnected = false;
  assert.throws(plan);
  button.isConnected = true;
  button.pressed = null;
  assert.throws(plan);
  button.pressed = "false";
  button.getBoundingClientRect = () => ({ width: 0, height: 0 });
  assert.throws(plan);
});

test("unrelated responses, errors, stale requests and account changes cannot settle a like", t => {
  const { plan, button, read, doc, response, at } = fixture(t);
  assert.equal(plan().guard(button), true);
  const reply = response("FavoriteTweet", "favorite_tweet");
  for (const change of [
    { sentAt: at - 1 }, { sentAt: undefined }, { method: "GET" }, { status: 500 },
    { url: "https://example.org/FavoriteTweet" }, { url: reply.url + "Other" },
    { requestBody: undefined }, { requestBody: '{"variables":{"tweet_id":"13"}}' },
    { requestBody: '{"variables":{"tweet_id":"12","tweetId":"13"}}' },
    { body: '{"errors":[{"code":42}]}' }, { body: '{"errors":[{}],"data":{"favorite_tweet":"Done"}}' },
    { body: '{"data":{"unfavorite_tweet":"Done"}}' }, { body: '{"data":{"favorite_tweet":true}}' },
  ]) {
    settle({ ...reply, ...change });
    assert.equal(read().accepted, undefined);
  }
  doc.cookie = "twid=u=2";
  settle(reply);
  doc.cookie = "twid=u=1";
  settle(reply);
  assert.equal(read().accepted, undefined);
});
