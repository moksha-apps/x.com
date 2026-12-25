import type { Json } from "./area.ts";

/** One part of what React keeps about the page, as far as it is read here. */
interface Part {
  return: Part | null;
  child: Part | null;
  sibling: Part | null;
  alternate: Part | null;
  memoizedProps: Json | null;
  stateNode: any;
}

/**
 * What X drew [element] from. X's markup names people and Lists only in words that two of them can share, and a
 * conversation not at all, but React keeps the data beside each element. [find] is asked of one part after another, from
 * the element outwards, and the first answer counts. Null means it cannot be told, so nothing may be changed there.
 */
export function source<T>(element: Element | null, find: (props: Json) => T | null | undefined): T | null {
  const name = element && Object.keys(element).find(key => key.startsWith("__reactFiber$"));
  if (!name) return null;
  const way: Part[] = [];
  for (let part: Part | null = (element as unknown as Json)[name]; part; part = part.return) way.push(part);
  // React keeps an older copy of each part beside the one that is drawn, and the element can lead to either. So the way is walked again from the top.
  let part: Part | null = way.at(-1)?.stateNode?.current ?? null;
  let found: T | null = null;
  for (let at = way.length - 1; at >= 0; at--) {
    if (at < way.length - 1) {
      part = part!.child;
      while (part && part !== way[at] && part !== way[at]!.alternate) part = part.sibling;
    }
    if (!part) return null;
    // The nearest answer is met last.
    if (part.memoizedProps && typeof part.memoizedProps === "object") found = find(part.memoizedProps) ?? found;
  }
  return found;
}
