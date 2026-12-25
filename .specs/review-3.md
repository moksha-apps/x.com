# 🦜 X applet follow-up review

**Problem ID** `x-applet`  
**Problem** Build a new X applet from scratch on the Moksha platform.  
**Spirit animal** 🦜 Parrot

**Ship.** Round 4 resolves the release blockers at `c12a7cc`. The earlier findings and verdict below describe the previous revisions.

This follows [review 2](review-2.md). I reviewed the exported applet on `main` at `bec9ddf595f3c5169519c64a479fab0a8c117862..67dd17ce748b39cf596463b11895bfe47be09b4c`, then the checkout `.` on `main` through `9350b1614ecf0d6513628e833cbe590a532ca31e`. Only the two earlier reports were untracked on receipt. I consulted the platform at `../../..` on `feat/x-applet`, first at `2b4fa95a33e54329e13065d91e2c9fb5734a11a1` and now at `34f70ebf2a106d18ea6e840d4bfe8073e0647c57`. I excluded MStack.

Locations below use `android/src/main/java/applet/` for Kotlin and `src/page/` for TypeScript. Line numbers refer to the latest checkout.

## Blocking

**B4. Open. Private fields stay usable during a move the applet starts.**  
`Account.kt:41,91,101-107` · `WebPage.kt:81-104` · `Shell.kt:42,48-51` · `Conversation.kt:52-86,360-368`  
Leave an unsent message in a conversation, go back to the inbox and reopen it while the hidden page is slow. The conversation retains its field. When the platform withdraws proof during the move, `lost()` sets proof to zero but skips both `resting` and cover. The whole conversation stays interactive for up to five seconds. The same exception spans a fallback document load. On an expected site redirect, `resting` stops playback and intercepts taps, but the shell still draws the entire screen.
Require current proof for interaction, playback and toasts. Clear field focus and hide private editors when proof drops. Keep only the previously drawn rows and tapped header during a known same-document move. Cover immediately before a full load. See [the display exception](implementation-plan.md#identity-and-lifetime).

## Important

**I2. Open for receipt recovery. Trimming can permanently lose the ability to resolve an action.**  
`Actions.kt:170-185,214-238,337-364,375-379` · `Journal.kt:21-36` · `Chats.kt:222,281-285` · platform `runtime/host/src/receipts.rs:149-159,225-234`  
After 41 outstanding non-poll actions, trimming an older post, List creation or Chat write removes its unique identity from memory and disk. The host still has the unresolved receipt. A later decision about that draft can no longer find it, even after restart. Chat also keeps receipts when a later check proves the button was never pressed. Repeated failures accumulate across sessions. At 256 unresolved grants the host refuses new grants across the applet. Reaching that limit is unlikely, but losing the recovery record happens at the first such eviction.
Keep the durable identity until the user resolves the action or the applet has conclusive evidence. Trim only the memory cache and look up evicted identities when needed. Clear proven no-press Chat attempts promptly.

## Minor

**I2. An unresolved poll looks open after restart.**  
`Actions.kt:164,337-341` · `Feeds.kt:68` · `PostModel.kt:136,150` · `Cards.kt:62` · `PostActions.kt:62-69`  
Restart after an uncertain vote and reopen the poll before the site reports a choice. The restored receipt prevents a second submission, but the new mark starts at zero. The user can select an option and briefly sees that choice before the applet reports uncertainty again. Restore the pending state from the journal when creating the mark and clear the receipt once a positive choice is proven.

**R5. A delayed List result can interrupt later navigation.**  
`ListForm.kt:164-174` · `App.kt:71,121-135,249-255`  
Create a List, then go back again or switch tabs after the form closes. If the matching result arrives during the next 1.5 seconds, the account-scoped job pushes the List and its roster onto the current stack. The ID is correct, but the user has already left. Capture the return screen and tab after closing the form and check both before opening the roster.

**I7. The website handoff is fixed. A rare delivery mismatch remains.**  
`areas/chat.ts:502-527` · `Chats.kt:221-222`  
Send an uncaptioned photo while a second client sends a different uncaptioned photo to the same conversation. If the other photo is the first new outgoing row after the local press, the matcher assigns it the local token immediately. A sent row then removes the local parcel even if its upload failed. Where available, require the local outgoing message ID before retiring the parcel. Comparing image contents is not worth the complexity for this case.

## Findings from the two rounds

| ID | Disposition at the latest revision | Evidence |
|---|---|---|
| B2 | Closed | `Library.kt:53-73` verifies the provisional namespace reservation before finalizing ownership. |
| B4 | Open | `Actions.kt:191,381` removes the broad Chat exception. `Account.kt:101-107` still bypasses the guard while moving. |
| B5 | Closed | `areas/chat.ts:460-463,593,645-652` checks the active edit key before pressing the button. |
| B7 | Closed | `areas/writing.ts:272-279,320-328,386-391` checks the drawn destination and ordered attachments for sending and saving. |
| I2 | Open | `Sending.kt:134-142` preserves partial attempts. `ListForm.kt:154` separates creations. `Actions.kt:164,182-185` prevents repeat votes but drops other recovery identities. |
| I4 | Closed | `BookmarkActions.kt:60-64,143-153,191-198` serializes saves with removal recovery and clears superseded intent. |
| I7 | Open only for delivery matching | `WebPage.kt:116`, `ChatActions.kt:29,44` and `Chats.kt:175,283` clear selections and reject pre-visit attachments. `areas/chat.ts:494-525` verifies links and reply IDs but matches files by kind. |
| I10 | Closed | `evidence.ts:52-80,98-100` checks the request and evaluates mixed responses with a result before recording an outcome. |
| I11 | Closed | `Draft.kt:175-184`, `Library.kt:201-205,223-233` and `BookmarkActions.kt:214-217` restrict unverified copies, including pending choices, to their address. |
| I15 | Closed | `timeline.ts:152-162` and `Feeds.kt:200-207,257-260` apply replacements before deduplication. |
| N1 | Closed | `Journal.kt:31-32` and `App.kt:109-111` skip draft settlement when the journal cannot be read. |
| N2 | Closed | `Sending.kt:165-177` and `UnsentScreen.kt:66,92` exclude pending saves from edits and deletion. |
| N3 | Closed | `Account.kt:178-186` clears canceled watches even before first sign-in. |
| N4 | Closed | `areas/writing.ts:300-305` skips missing previews. `Sending.kt:134-142` preserves unresolved threads. |
| N5 | Closed | `ChatActions.kt:58-62` preserves a newer reply selection. |
| N6 | Closed | `ChatActions.kt:187` and `Chats.kt:185` evict the deleted conversation. |
| R1 | Closed | `ChatActions.kt:46-62` and `Conversation.kt:303-309` retain a failed caption when the composer is occupied and allow rewriting with fresh attachments. |
| R2 | Closed | `areas/lists.ts:201-220` publishes the creation target with the ID. `ListForm.kt:154-173` waits for that target. R5 concerns navigation only. |
| R3 | Closed | `Actions.kt:169,191,381` skips repeated network outcome reads for Chat, including conversation deletion. |
| R4 | Closed | `self.ts:11,32-40` preserves missing counts and accepts explicit zero. `Account.kt:165-168` reuses values only for the same owner. |

## Verdict and coverage

**Hold.** Fix B4 before release and preserve the ability to resolve outstanding receipts. I found no wrong-post regression in the hide path. `dom.ts:55-57,152-155`, `commands.ts:85-104` and `Actions.kt:134-147` retain the exact post lookup after revealing waiting posts.

I reviewed both patches and traced the affected applet and host paths. The reported phone journeys and type check came from the implementer. I ran no builds or tests, used no device and made no website requests. I did not reproduce timing, account transitions, concurrent delivery, upgrades or backlog limits live. I changed only this report and made no commit.

## Round 4

**Ship.** I checked `9350b16..c12a7cc3f6c0616355ba3bc275dcb67433451a3c` on `main`. I found no new blocking or important regression. Locations here refer to this revision.

- **B4. Accepted.** `WebPage.kt:100-105` and `Account.kt:91,102-105` pause interaction and playback before a full reload. `Conversation.kt:343-345,357,371` hides draft content and guards Send and attachment removal. Typing can continue. Cached rows remain visible during refresh and tappable during known in-page moves. `WebPage.kt:58-71` checks proof and cancellation before running queued work. `Account.kt:132-140,184-192` cancels the old scope and clears its data on owner change. I found no concrete path to another account's data through that exception.
- **I2, receipt cleanup. Closed.** `Actions.kt:183-186,221-238` now clears the host receipt before dropping the journal entry. I accept the 40-entry limit for non-poll actions. Trimming does not resend them. `Chats.kt:283-285` reviews a proven no-press attempt immediately.
- **I2, polls. Closed.** `Actions.kt:358-364` restores uncertain votes. `Feeds.kt:68-76,256-259` shuts existing and newly created marks, then calls `App.kt:67` to review a receipt when a later feed shows the choice. `Actions.kt:164` still prevents a repeat submission.
- **R5. Closed.** `ListForm.kt:166-176` checks both the tab and the return screen after the wait and before opening the roster.
- **I7. Accepted.** `areas/chat.ts:502-527` still cannot distinguish two otherwise matching photos sent concurrently on different clients. Image comparison would be disproportionate.

I reviewed the applet diff and related code only. The implementer reported phone checks for conversation drafts, profile refresh and List creation and deletion. Restart recovery, trimming past 40 receipts and navigating away during the List wait remain unverified live.

## Dispositions by Claude Opus

| Findings | Outcome |
|---|---|
| Review 1 and review 2 | Fixed on `main` before `9350b16`, then rechecked in the table above. |
| B4 | Fixed in `7ba309c`. |
| I2, receipts and polls | Fixed in `2510edd`. |
| R5 | Fixed in `c12a7cc`. |
| I7 | Accepted as a known limit. |

`01a6433` came after the last review. It fixes a list that never loaded when X ignored a move, found on the phone.
