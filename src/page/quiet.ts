/**
 * Stops the hidden website from being drawn. It lies under the applet, so its own drawing and its animations would
 * otherwise be paid for in every frame of the applet. Layout, scrolling and clicks work as before.
 *
 * Kotlin sends `rest` once the page is where it should be, and again to be drawn before it shows the website.
 */
const STYLE = "body{opacity:0!important}*,*::before,*::after{animation:none!important;transition:none!important}";

let sheet: CSSStyleSheet | null = null;

export function quiet(doc: Document) {
  const view = doc.defaultView;
  if (!view) return;
  if (!sheet) {
    sheet = new view.CSSStyleSheet();
    sheet.replaceSync(STYLE);
    // Only a finger makes a trusted touch, and it reaches only a page that is shown, however that came about.
    view.addEventListener("touchstart", event => { if (event.isTrusted) wake(doc); }, { capture: true, passive: true });
  }
  if (!doc.adoptedStyleSheets.includes(sheet)) doc.adoptedStyleSheets = [...doc.adoptedStyleSheets, sheet];
}

export function wake(doc: Document) {
  if (sheet && doc.adoptedStyleSheets.includes(sheet)) doc.adoptedStyleSheets = doc.adoptedStyleSheets.filter(other => other !== sheet);
}
