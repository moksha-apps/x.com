import type { Viewer } from "./identity.ts";
import { info } from "./store.ts";

const cells = '[data-testid="UserCell"], [data-testid="AccountSwitcher_Account"], main [role="button"], main button, [role="dialog"] [role="menuitem"]';

/** Restrict the list to switcher rows with one visible handle and the current account among them. */
export function accountChoices(doc: Document, current: Viewer): string[] {
  if (doc.location.origin !== "https://x.com" || doc.location.pathname !== "/account/switch") return [];
  const handles = new Map<string, string>();
  const rows = doc.querySelectorAll<HTMLElement>(cells);
  for (let i = 0; i < Math.min(32, rows.length); i++) {
    const row = rows[i];
    if (!row || !row.getClientRects().length || row.closest('[aria-hidden="true"], [hidden]')) continue;
    if (!row.innerText || row.innerText.length > 256 || row.closest('article, [data-testid="tweet"]')) continue;
    const matches = row.innerText.split("\n").map(line => line.trim()).filter(line => /^@\w{1,15}$/.test(line));
    const handle = matches.length === 1 ? matches[0]?.slice(1) : undefined;
    if (!handle) continue;
    handles.set(handle.toLowerCase(), handle);
  }
  return handles.has(current.handle.toLowerCase()) ? [...handles.values()] : [];
}

let showing = false;

export function publishChoices(doc: Document, current: Viewer | false | null) {
  if (current && doc.location.pathname === "/account/switch") {
    showing = true;
    info("accountChoices", { owner: current.id, handles: accountChoices(doc, current) });
  } else if (showing) {
    showing = false;
    info("accountChoices", { owner: "", handles: [] });
  }
}
