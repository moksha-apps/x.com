# 🦜 Review of the native X applet

**Problem ID** `x-applet`  
**Problem** Build a new X applet from scratch on the Moksha platform.  
**Spirit animal** 🦜 Parrot

**Recommendation — block release.** The composer cannot confirm its own preparation steps. Account changes can expose another account's data, and several writes lack a reliable check of their destination.

I reviewed the exported X snapshot `.` at the supplied revision `138e1dea49b229fc6ac747169decc8544dd37725` against the implementation plan `.specs/implementation-plan.md` and the website inventory `.specs/website-check.md`.

## Blocking

**B1. Composer preparation records a different key from the one the host reads.**  
`android/src/main/java/applet/Actions.kt:187–202` · `src/page/areas/writing.ts:230–235` · `src/page/evidence.ts:82–85`  
Every compose move appends a run suffix. The page stores that suffix in `done`, but the evidence reader strips it. The independent read and Kotlin fallback therefore both see zero. The host requires an advancing revision `runtime/host/src/receipts.rs:145`. Ordinary posts, replies, quotes, threads, scheduling and website draft saves fail at preparation even when the field changed. Use one target parser for both sides, following the existing Chat implementation.

**B2. A reused handle can give a different account access to the previous owner's bookmarks.**  
`android/src/main/java/applet/Library.kt:47–76,171–175` · `android/src/main/java/applet/BookmarkActions.kt:59–72,124–144`  
`open()` installs the new owner's ID and the handle-derived namespace before returning `FOREIGN`. Ordinary unbookmark still calls `library.item()`. The request guard accepts that namespace because the new account matches `owner`. A shared post can consequently expose the previous owner's note, copy its snapshot into the new account's recovery storage and delete the original. Keep the namespace provisional until its binding succeeds. Require a verified binding for every library operation, including ordinary bookmark shortcuts.

**B3. Queued writes can acquire the identity of a later account.**  
`android/src/main/java/applet/ChatActions.kt:38–55` · `android/src/main/java/applet/WebPage.kt:50–59` · `android/src/main/java/applet/Actions.kt:151–156,286–289`  
A gesture can wait for the shared page while the account changes. `submit()` obtains the owner after that wait. The page then verifies the newly supplied owner. Account cleanup cancels toggle jobs but leaves activity-scoped Chat, composer and bookmark work running. A delayed operation can act under the next account or restore the previous account's draft into its UI. Capture an account generation at the gesture, cancel its jobs on change and check that generation before dispatch, persistence and result delivery. The exact race timing remains unverified on a device.

**B4. Private screens remain accessible after unexpected proof loss.**  
`android/src/main/java/applet/Account.kt:54–76,132–134` · `android/src/main/java/applet/Shell.kt:31–41,88` · `android/src/main/java/applet/Home.kt:35–53`  
An unexpected invalidation clears the proof counter without covering the foreground. Pending readiness is ignored. Retry can restore `READY` before verification, and cold start renders the signed-in shell with globally persisted pin names. The cover also leaves underlying accessibility semantics and the toast host available. Gate private composition, actions, accessibility and playback on proof. Keep the plan's bounded exception for previously drawn rows during an expected move. Store personal pins per verified owner.

**B5. Chat can accept a previous conversation's panel as the new destination.**  
`src/page/areas/chat.ts:227–245,523–526,572–596`  
When the URL changes before the panel, `here()` excludes the old header from the remembered keys but counts it among drawn rows. A header-only old panel therefore passes immediately. The final guard checks the URL and composer state, without proving the recipient or the selected reply/edit message. A fast switch can display or send private content in the wrong conversation. Require positive evidence tying the drawn panel to the requested conversation and verify the message key immediately before the effect. Use the website when the target cannot be established. The live transition timing is uncertain.

**B6. Removing a newly selected header can still publish that picture.**  
`android/src/main/java/applet/EditProfile.kt:158–164,181–203` · `src/page/areas/people.ts:317–342`  
Start without a header, choose a photo, remove it, change another field and save. The native preview disappears, but `cleared` becomes false. The page receives `keep`, leaves the selected photo in its form and accepts any resulting banner. Explicitly remove the pending photo or reconstruct the form. Verify that `keep` preserved the original banner and that the returned profile matches the requested fields.

**B7. The final post guard does not establish reply, quote or attachment identity.**  
`android/src/main/java/applet/Sending.kt:70–79,110–116` · `src/page/areas/writing.ts:255–286`  
This becomes reachable once B1 is fixed. The command receives no expected parent or quote ID. It accepts matching text and attachment counts, poll presence and schedule presence. A stale composer can publish with the wrong destination or files. Thread confirmation counts distinct returned IDs and assumes they represent a successful prefix, then discards those parts and reconstructs the remainder without attachments. Verify each intended destination and payload at the final click. Associate each returned post with its exact part and retain every unresolved part intact.

## Important

**I1. A direct signed-in account switch skips startup for the new owner.**  
`android/src/main/java/applet/Account.kt:95–101,138–143` · `android/src/main/java/applet/App.kt:96–103,184–196` · `android/src/main/java/applet/Draft.kt:115–127`  
Switching directly between verified owners leaves the phase at `READY`. Cleanup stops Chat and clears drafts, but the phase-only observer sees no change. The new account can lose Chat, folder initialization and draft persistence. An earlier suspended draft read can also repopulate the cleared list. Observe verified owner and generation together, cancel prior initialization and validate the owner after each read.

**I2. Uncertain writes are automatically marked reviewed.**  
`android/src/main/java/applet/Actions.kt:156–182,272–282` · `android/src/main/java/applet/Journal.kt:18–36`  
A lost answer enters `UNSURE`, then calls `clear()` anyway. Startup does the same after lookup. The host consumes the outstanding grant `runtime/host/src/receipts.rs:149`. A fresh attempt can duplicate an already successful creation, and recovery has lost its connection to the original intent. Keep uncertain receipts and their draft or resource association until conclusive reconciliation or explicit review. Apply confirmed outcomes before consuming their receipts.

**I3. Missing bookmark state is interpreted as proof that the bookmark is off.**  
`src/page/dom.ts:87–90` · `src/page/evidence.ts:98–100`  
`pressed()` returns null when the attribute is unavailable. The evidence reader converts null to revision 1. An unbookmark then returns `DONE` without a site change and permits deletion of the local note and folders. Return revision zero for unknown state and require an explicit false before deleting local data.

**I4. Interrupted bookmark recovery can lose choices or delete a resaved bookmark's local copy.**  
`android/src/main/java/applet/BookmarkActions.kt:34–47,124–143`  
Startup deletes an unconfirmed choice from durable storage before the reader resolves it. A second restart loses it. Removal stores its recovery record only after X confirms, and `finishRemoval()` checks just the local revision. Persist the intended removal before dispatch, retain unresolved choices and reread both sides before finishing.

**I5. Draft autosave can silently lose the latest text.**  
`android/src/main/java/applet/Draft.kt:130–157` · `android/src/main/java/applet/Sending.kt:128–142`  
All 30 drafts share one document. The host limits a document to 32,768 bytes `runtime/host/src/storage.rs:115`. Long threads or several drafts exceed it. Concurrent read/put jobs can also conflict after their initial freshness check. Failures are swallowed while the UI reports a successful local save. Serialize per-owner writes, bound encoded bytes, split the records and acknowledge durable storage before showing success.

**I6. Backgrounding Chat turns an edit into a new message.**  
`android/src/main/java/applet/Chats.kt:106–111,151,233–238` · `android/src/main/java/applet/ChatActions.kt:25–35`  
Covering the app clears `edits` and `answers` but preserves the field. After returning, Send creates an ordinary message containing the edit text. Entering edit mode also overwrites existing unsent text. Keep draft text and operation context together. Restore the original draft on cancel and require the edit or reply target to be revalidated before submission.

**I7. Chat can associate an unrelated bubble with a pending send.**  
`src/page/areas/chat.ts:451–462` · `android/src/main/java/applet/Chats.kt:191–192`  
Any newly drawn outbound attachment satisfies the match, even for an unrelated text-only send. The page assigns the token before delivery, and Kotlin removes the pending parcel immediately on seeing it. A later failure or uncertain result loses its recovery UI. Match the expected content, conversation, attachment and reply context. Retain the parcel until delivery is proven.

**I8. List membership can change the wrong list.**  
`src/page/areas/lists.ts:39–69`  
The page uses the index in a cached response to select an Add or Remove button. Equal counts survive reordering, and the final guard repeats the same lookup. An incorrect membership change can occur before the response reveals the mismatch. Require a stable ID on the drawn row or an unambiguous verified row match. Decline ambiguous changes.

**I9. Relationship actions identify people by handle until after the click.**  
`src/page/areas/people.ts:155–160,181–186,194–235`  
A stale profile or reassigned handle can select a different person. The ID is syntax-checked before input and compared against the request afterward. Verify the current profile or row's stable ID against the intended person immediately before follow, mute or block.

**I10. Write evidence can accept a different operation's response.**  
`src/page/evidence.ts:49–65` · `src/page/network.ts:55–67`  
One active attempt receives every tapped write response. Matching checks the method, variables and response shape without checking the expected operation or origin. Several relationship operations use identical ID checks. A delayed response for the same person can settle the wrong action. Bind each attempt to the exact authorized origin, operation, direction and request timing. Reject unmatched errors as evidence.

**I11. Protected and unknown-visibility content reaches persistent storage.**  
`android/src/main/java/applet/Draft.kt:97–100` · `src/page/post.ts:124` · `android/src/main/java/applet/Library.kt:208–212`  
Reply and quote drafts serialize source text, spans, media URLs and descriptions without checking protection. Bookmark snapshots treat missing privacy information as public. Revoked access therefore leaves readable copies behind. Persist only the locator for restricted or unknown content and recheck access before rendering it.

**I12. Repeated tab resets exhaust the host's live stream limit.**  
`android/src/main/java/applet/App.kt:115–120,255–258` · `android/src/main/java/applet/Feeds.kt:83–97,141–165`  
Open distinct posts and repeatedly tap the current tab to return to its root. Reset removes screens without calling their cleanup. Their watches remain live alongside the twelve Chat watches and account watches. The host caps live streams at 32 `runtime/host/src/streams.rs:11`. Subsequent screens can remain empty because watch failures are swallowed. Close every discarded screen whose key is no longer held and surface failed subscriptions.

**I13. Large Chat and draft feeds exceed the page transport budget.**  
`src/page/areas/chat.ts:106–112,208–223` · `src/page/areas/writing.ts:411–413`  
The inbox publishes 120 rows and the draft feed up to 100 posts in individual value records. Conversation sizing counts JavaScript characters and never shrinks an oversized drawn run. The SDK splits list snapshots but rejects oversized values `sdk/page/src/watch.ts:332`. Long or multilingual content can leave stale or empty screens. Page these records by encoded byte size, preserve continuation and handle errors visibly.

**I14. Sensitive media remains interactive beneath its warning.**  
`android/src/main/java/applet/PostRow.kt:181–205`  
Multi-photo posts retain clickable images and description controls under the warning. The warning background does not consume pointer events or remove the underlying accessibility semantics. Single images also retain their descriptions. Compose only the warning until Show is selected, then load and expose the media.

**I15. An unavailable focal post can retain its old content indefinitely.**  
`src/page/timeline.ts:66–68` · `android/src/main/java/applet/PostScreen.kt:40–45,58–74`  
A deleted or restricted focal post becomes a generic `gone` row. The screen cannot associate that row with its target and falls back to the cached seed, including reply controls. Without a seed it can show loading placeholders forever. Preserve focal identity on explicit unavailability and replace the seed with the unavailable state.

**I16. The runtime accepts network controls before normal message validation.**  
`runtime/android/session/src/main/kotlin/computer/nirvana/moksha/runtime/WebsitePort.kt:132–141` · `runtime/android/session/src/main/kotlin/computer/nirvana/moksha/runtime/EmbeddedAssets.kt:195–205`  
The main-frame and origin checks are present. Network messages branch before the byte limit, active-channel and document-generation checks. Rules accept unbounded patterns, and malformed messages clear existing rules. A stale or oversized control can change current blocking behavior or consume excessive resources. Apply size and rule budgets before parsing, bind controls to the current document channel and ignore rejected controls without changing valid rules. I did not exercise this on a device.

## Minor

**M1. Network error logging can expose private response fragments.**  
`src/page/network.ts:57–62`  
The handlers log raw exceptions, including JSON parser exceptions that can contain input fragments. Log a bounded operation name and a fixed failure category. Whether those fragments reach persistent device logs depends on the build and runtime.

**M2. The generated bookmarks service can be missing or stale in a clean build.**  
`tools/service.mjs:1–22` · `android/build.gradle.kts:37`  
The packing script checks the source revision, but Gradle only consumes its output directory. A clean or separately invoked build can omit that step. Make asset generation a build dependency or fail asset merging when the expected module and digest are absent or inconsistent. An external build wrapper could already handle this, which I could not confirm from the snapshot.

**M3. Playback leaves an executor alive after activity destruction.**  
`android/src/main/java/applet/Playback.kt:56–86` · `android/src/main/java/applet/MainActivity.kt:110–113`  
Once playback has scheduled release work, its single-thread executor survives activity destruction. Add a final disposal method that releases outstanding resources and shuts down the executor after surface cleanup.

## Scope and remaining gaps

- I verified the Moksha `feat/x-applet` checkout at `5a33c57300df28bd59f3c68894ffde0fe48da2a5`, with base `ec2c33290984ab4637ea6d112be996dddc7fb21a`. The shared servelets checkout matched `420235b67d9574da7beefe202f899b95e004c58c`.
- The exported applet had no Git metadata. I relied on its supplied revision and did not access the live checkout.
- This was a read-only static review. I changed no files, branches or commits. I did not build either provider, run tests, use a device, perform website writes or inspect private website content.
- I traced the relevant SDK contracts but did not complete a separate compatibility audit of every public SDK binding, the popup lifecycle, the full servelet implementation or Binder behavior under process death. Live timing, accessibility traversal and website-specific selectors remain unverified.
