import assert from "node:assert/strict";
import test from "node:test";
import { accountChoices, publishChoices } from "../../page/accounts.ts";
import { connect } from "../../page/store.ts";

const self = { id: "7", handle: "First" };
const cell = (innerText, hidden = false) => ({ innerText, getClientRects: () => [1], closest: () => hidden });
const page = (...rows) => ({ location: { origin: "https://x.com", pathname: "/account/switch" }, querySelectorAll: () => rows });

test("only visible single handles on this owner's account switcher qualify", () => {
  const doc = page(cell("First account\n@first"), cell("@SECOND"), cell("@second"), cell("@hidden", true),
    cell("@third\n@fourth"), cell("@toolongforthisfield"), cell("follow @unknown"));
  assert.deepEqual(accountChoices(doc, self), ["first", "second"]);
  assert.deepEqual(accountChoices(doc, { id: "8", handle: "other" }), []);
  doc.location.pathname = "/home";
  assert.deepEqual(accountChoices(doc, self), []);
  doc.location.pathname = "/account/switch";
  doc.location.origin = "https://example.org";
  assert.deepEqual(accountChoices(doc, self), []);
});

test("proof loss and leaving the switcher withdraw the last choices", () => {
  let last;
  connect({ feed: () => ({ publish: rows => { last = JSON.parse(rows.map(row => row.value.text).join("")); } }) });
  const doc = page(cell("@first"), cell("@second"));
  publishChoices(doc, self);
  assert.deepEqual(last, { owner: "7", handles: ["first", "second"] });
  publishChoices(doc, null);
  assert.deepEqual(last, { owner: "", handles: [] });
  publishChoices(doc, self);
  doc.location.pathname = "/settings";
  publishChoices(doc, self);
  assert.deepEqual(last, { owner: "", handles: [] });
});
