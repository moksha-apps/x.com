import assert from "node:assert/strict";
import test from "node:test";

globalThis.MutationObserver = class {};
await import("../../page/areas/index.ts");
const { chatField } = await import("../../page/areas/chat.ts");
delete globalThis.MutationObserver;

function field(id, { hidden = false, disabled = false } = {}) {
  const part = { memoizedProps: { conversationId: { id } }, stateNode: {} };
  part.stateNode.current = part;
  return {
    __reactFiber$fixture: part,
    getBoundingClientRect: () => ({ height: 20, width: 80 }),
    closest: () => hidden ? {} : null,
    matches: () => disabled,
  };
}

function ready(...fields) {
  return chatField({ querySelectorAll: css => css === '[data-testid="dm-composer-textarea"]' ? fields : [] }, "/i/chat/11-22");
}

test("a copied message needs one visible field from the expected chat", () => {
  assert.ok(ready(field("11:22")));
  assert.ok(ready(field("11:22"), field("11:33", { hidden: true })));
  assert.ok(!ready(field("11:22"), field("11:33")));
  assert.ok(!ready(field("11:22"), field("11:22")));
  assert.ok(!ready(field("11:33")));
  assert.ok(!ready(field("11:22", { hidden: true })));
  assert.ok(!ready(field("11:22", { disabled: true })));
  assert.ok(!ready(field(null)));
  assert.ok(!ready());
});

test("a stale field referring to the previous conversation fails even if its old props matched", () => {
  const old = field("11:22");
  old.__reactFiber$fixture.stateNode.current = field("11:33").__reactFiber$fixture;
  assert.ok(!ready(old));
  assert.ok(chatField({ querySelectorAll: () => [field("group_234")] }, "/i/chat/group_234"));
});
