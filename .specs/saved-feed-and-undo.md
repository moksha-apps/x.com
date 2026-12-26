# Saved Home and undo refresh

Problem ID: x-applet

Problem: Build the X applet and keep the reader's place on Home

Spirit animal: 🦜 Parrot

Private applet checkout on this Mac, `/Users/rit/Nirvana/moksha-worktrees/applet-platform/applets/moksha-apps/x.com`. Base was clean on `main` at `490df557f52b382ba2df718a97f67e62cb0cd623`, also on `origin/main`. This plan is the only local addition.

## What the reader sees

Open Following, read a few posts and close the app. The next cold start opens at the top of that saved list. Scroll halfway through a post while X connects. When X answers, that line stays put. Tap "New posts" to go to the top. Tap "Undo refresh" to return to the line. The new posts are still available.

- Save one list, the last settled For you or Following with a good read. Take eligible posts among its first 20 posts, even if that leaves five. Never save pinned lists, messages, notifications, bookmarks, searches or other feeds. No saved scroll position across launches.
- Show "Saved posts · Checking account" while connecting. Only reading, scrolling and Like work before proof. After 20 seconds show "Still can't reach X" with "Try again" and "Open X". Keep reading available. Without a usable copy, keep today's loading and error screens.
- Show one "Undo refresh" button for the last visible change anywhere on Home. It lasts 8 seconds from the change, extended by Android's recommended timeout for text and controls. Dismiss after one viewport of deliberate vertical reading, another visible refresh, Undo, or leaving the list. Do not count automatic scrolling or the pull gesture. Per-tab slots would allow several undos. No redo or disk record.
- A successful pull, showing waiting posts or an automatic replacement qualifies if it changes the displayed order or moves the reader. Reselecting Home at its root, the current tab or the X logo also qualifies for a jump alone. These call `top`, which does no network refresh. First load, proof, count changes, appends, arrivals behind the pill, empty replies and failures earn no button.

## Save only what Home needs

**PostModel.kt, src/page/post.ts and timeline.ts.** Add a small allowlisted encoder beside `Read.rows` and decode through that reader. Keep occurrence key, post ID, public author identity, time, plain text, truncation, public like count, photo or avatar links and dimensions. Flatten thread lines. Skip empty previews, ads, sensitive posts and authors without `open`, and quotes without a proven open author. Omit quote bodies and all viewer flags. Raw JSON includes bookmarks, votes, social context, video links and arbitrary row data.

`Author.open` means the author's protected flag was explicitly false. `unwrap` drops visibility wrappers. Before unwrapping, mark only ordinary public posts eligible, rejecting limited visibility, restricted audiences, communities, reposts and ambiguous cases, including nested quotes. Pass that positive flag through `Read.post`, default false. Check again on decode. Allow only bounded HTTPS image paths on X's known image hosts without credentials, signatures, query or fragment. Never save image bytes here.

**New SavedHome.kt, Feeds.kt and Home.kt.** Use one applet file in `noBackupFilesDir` with `AtomicFile`, a dedicated Android Keystore AES-GCM key and a fresh provider-generated IV per write. Authenticate the format marker. Encrypt `ownerKey(self.id)` from Journal.kt, list key, capture times, boot count and rows. Cap the encoded file at 512 KiB. Check length before reading. Validate fields, sizes, unique keys, tab and age before display. Never log contents.

Save after a proven, complete Home head read or selection of a previously read tab. Check the settled visible tab because the pager composes neighbors. Allow only `home:for-you` and `home:following` from `areas/feed.ts` and `network.ts`. Keep the latest 20 server posts per built-in tab in memory with their original capture times. Save only the active head. Never resave a preview, Undo, optimistic state or a paging tail as a fresh head. Clear on a valid head with no eligible posts. Keep the prior copy on transient read failure. Delete expired, incompatible or invalid files on discovery.

Serialize disk and Keystore work off the UI thread in one app-wide worker. Invalidate an owner generation synchronously before queuing deletion. Check generation on delivery and before atomic commit. Coalesce pending saves. A cancelled account scope must not cancel deletion. Purge the file, temporary copies and key on sign-out or mismatch. If deletion fails, revoke the key and suppress previews until cleanup succeeds.

## Open and prove the account

**MainActivity.kt, App.kt and Account.kt.** Start the read alongside `Session.open`. Keep the preview in App, separate from Self and private feeds. Show it on the first foreground after session access, including Lite consent. Never paint a late read over live Home. Compare the saved owner with `ownerKey(found.id)` on first successful `prove`, even when `self` is null, before `welcome` and publication of proof. Also check late disk results for mismatch. Clear preview, pending hearts and old Home state before exposing another account. Call the purge from both paths of `Account.forget`. Its null branch only clears feeds today. Guard outstanding proof attempts against a later sign-out. On session end clear all transient state. Rearm the startup timeout on `retry` because `start` schedules it only once.

**Shell.kt, Home.kt, Timeline.kt and PostRow.kt.** Draw a separate preview branch outside `Proven` only during initial STARTING or initial STUCK. Never unlock `Signed` early. Use a plain lazy column, `Byline` without menu, plain text, reserved photo space and `Heart`. Omit the drawer, pins, personal badges, toast host and nested actions. Reuse the selected `HomeList.scroll` and padding. Initialize the pager to the saved tab before proof so `visits.top.place` also requests it. Reset to For you on mismatch. `key(self?.id)` rebuilds composition, but Visits already owns HomeScreen, its pager and scroll objects. Reuse them.

On matching proof seed the same `Listing` before its watch runs. Tag saved entries until a fresh match replaces them in place. Keep unmatched previews labeled and limited to reading and Like until refreshed or expired. Enable normal controls on live rows. Gate `Ahead`, pull, footer requests and `AutoPlay` on current proof, selected page and a real run. Skip preview media. Even 19 rows trigger today's prefetch. Offer Retry on first read failure even with visible rows.

**Actions.kt, WebPage.kt and Journal.kt.** Keep a temporary heart per post ID. Start neutral to hide previous likes. Tap fills immediately and announces "Like pending". Tap again before dispatch cancels. Never infer an unlike from stale data. At matching foreground proof, transfer each request once to an explicit `setLike(post, true, from)` using the existing toggle, wish and busy mark. Do not call the inverting `like` blindly. Preserve `Mark.busy` through fresh reads. Retain the latest confirmed state for rollback. Let `press` check for an already satisfied target. Use the existing serialized `web.at`, Home then detail lookup, owner guard and `submit`. Recheck proof, owner and foreground after waiting for the lock. Proof triggers dispatch. Four seconds is an estimate.

Never persist a pending tap. Keep `journal.open` immediately before `perform`. On refusal or missing target restore the last confirmed heart and count with "Couldn't like this post". For uncertain writes retain "Not confirmed by X" and "Check on X". Never replay. Cancel unsent likes on cover, expiry, sign-out, mismatch or session end. At startup timeout roll back and say "Like wasn't sent". Disable new likes until retry.

## Apply and undo a refresh

**Home.kt, Actions.kt and Sections.kt.** Give HomeScreen one optional `Before` tied to a Listing, with immutable rows and waiting references, first visible post occurrence key, offset, bar level and elapsed deadline. Use the nearest real row if the footer is first. Keep marks, bonds and website counters out. Release the slot on a timed job even if Home leaves composition. Route `top`, `Waiting` and Home pulls through one change function. In App.kt capture before `App.choose` resets the bars. Include pinned pulls through `Live.reload`. Leave other screens alone.

**Feeds.kt.** Stage Home changes locally until all batch reads finish. `collectLatest` can cancel a read. At application time capture the old view immediately before a real replacement, prepend or jump. Compare ordered visible keys and position. Publish rows and the slot together. Cancel any prior glide. Use the existing glide for jumps and restore by key and pixel offset after layout. Fall back to the next surviving old row, then previous, then top. Restore the bar level in Chrome.kt.

Replace Home's loose `asked` flag with one pending pull token per listing. Arm inside `WebPage.at` after tab selection, or before `again` for pinned reloads. Record list, generation, starting run and counters. Serialize against `more`. Require a successful nonempty new run or increased `newer` for pulls. Until command success keep arrivals in `waiting`. Then call `show` or replace with the new run. Move only if still on the same list and unmoved. Clear the matching token in `finally`, including timeout and cancellation. Keep unrelated appends flowing. `commands.ts` waits for `replies`, which `store.ts` increments even on rejection. Neither proves a refresh. Keep page commands unchanged. Treat ambiguous replies as arrivals. A failed or empty update must leave both `rows` and `waiting` intact, even on a new run.

**Joining lists.** Keep the current website run, held batch count, newer count, more flag and problem throughout Undo. Consume the slot before scrolling. Use the following merge both for Undo and when a new run meets a saved or steady list.

1. Restore the old order with current content for matching occurrences. Apply `instead` replacements and removals to held copies too. Reuse `swap` and `join`. Deduplicate both inputs first because `join` trusts its first argument. Use `Entry.key` for occurrences and post ID for shared marks. Match changed keys by post ID only for unique standalone posts. Preserve distinct conversation occurrences.
2. Put unseen rows before the first shared occurrence in `waiting`, together with later arrivals and old waiting rows, newest first. Subtract visible keys. Append remaining unseen loaded rows below the restored rows in website order. For example, restoring B,C over A,B,C,D leaves B,C,D with A behind the pill. Filter future appends against both lists.
3. Without overlap set `Listing.detached` and keep the new run behind the pill, including appends. At the old end show "Continue with current feed" to reveal it through the same action. Suspend automatic paging across this boundary. On acceptance `show` replaces detached rows with waiting rows, clears the flag and resumes `more`. If a page advances `held` without adding visible rows, offer "Load more" while X reports more, or Retry on failure. Without an old cursor, unseen historical gaps cannot be recovered.

**Shell.kt and Chrome.kt.** Place Undo in the signed Home root beside the post button, above navigation insets plus the visible bar height. Reserve 88 dp at the end. Follow `Bars.level`. Keep the top `ToastHost` independent. Hide Undo from input and accessibility under overlays.

## Loopholes

| Situation | Result | Owner |
| --- | --- | --- |
| Undo during a second pull, double taps | Invalidate the pending jump. Late posts wait. Consume once, ignore repeated taps and concurrent pulls. | Home, Actions |
| Scroll before reply | A user scroll cancels permission to jump. Keep the new place and show the pill. | Home |
| Append or new arrival during Undo window | Keep the tail and waiting posts. Neither restarts the clock. | Feeds |
| Tab switch, pin removed or reordered | Discard the slot on departure or loss of the exact listing. Never match a reused label or index. | Home |
| Website reloads itself | Keep steady rows. Refresh matching content and marks, queue unseen posts. Offer Undo for actual displacement. | Feeds |
| Rotation or process death | Manifest handles rotation in place. Recheck offset after resizing. Recreation loses Undo and unsent taps. Only eligible saved Home returns. | MainActivity |
| Lock, background, website cover | Close preview access even before READY. Require proof on return. Hide Undo and let elapsed time run. | MainActivity, Shell |
| Two accounts or remote sign-out | Purge on mismatch or sign-in signal. Offline, the last owner's reading choices can be seen until detection or expiry. | Account |
| Clock changed | Reject negative age, age at least 24 hours by either wall or elapsed clock, or uncertain boot continuity. Check boot count on read. Recheck on resume and expire preview rows, including those in Undo, on screen. | SavedHome |
| Storage full, lost key, damaged or unknown format | Abort failed writes. Purge unreadable copies. Fall back to normal startup. Never write plaintext. | SavedHome |
| Deleted, dismissed, muted, blocked or newly private | Check current Mark and Bond for posts and quotes on save and restore. Honor `gone`, `remove`, `hidden`, `deleted`, `muting` and `blocking`. Invalidate disk and prune retained copies on evidence. Discard retained copies after possible muted-word edits on website return. Absence alone proves nothing. | Feeds, PostActions, People, Muted |
| Expired picture | Use `Images.ready` or placeholders before proof. `Picture` fetches on a miss. Use Images after proof. Keep space on failure. Existing HTTP cache is separate. | Images |
| Open post, profile, link, reply, repost, bookmark or menu before proof | Omit clicks, long presses, focus actions and queued navigation. Apply to Share and media too. | PostRow |
| TalkBack or large text | Polite announcement, button role, 48 dp minimum target, wrapping label, no focus theft. Stack above the post button if narrow. | Shell |
| Lite or Standalone | Same applet code, separate app storage and keys. No renderer storage or consent bypass. | App |

## Build and check in order

Use Dev builds on an assigned emulator. For applet commands pass `--device <serial> --application computer.nirvana.moksha.dev`. Run existing applet checks at each step.

1. Save and revoke. Inspect only file presence, size and eligibility counts. Switch tabs, sign out, change accounts, corrupt the file and test expiry. Check no other feed creates it. Simulate lost keys and a failed write on disposable data.
2. Read and reconcile. Cold start offline and online. Compare first readable text with the observed 4.3 second wait. Scroll through proof, retry twice, lock and return. Check no early media, paging or private controls.
3. Like. Tap once, twice, switch accounts and kill before proof. With an authorized test post, verify the exact heart on X and no second submission. Exercise rejection and lost confirmation separately.
4. Undo. Try each trigger, identical and failed pulls, two rapid refreshes, delayed replies, rotation, TalkBack and maximum font. Check the same line and expiry.
5. Page past Undo with overlap and disjoint feeds. Append twice, hide a row, return via the pill and repeat on a pin. Repeat the cold start, owner change and Undo journey on both distributions.

The approved preview exception can expose stale public text, even after deletion or a privacy change, for up to 24 hours. Waiting for fresh content would forfeit the early read. Leave out offline browsing history, durable action queues, cursor replay and a second image cache.
