# 🦜 X applet follow-up review

**Problem ID** `x-applet`  
**Problem** Build a new X applet from scratch on the Moksha platform.  
**Spirit animal** 🦜 Parrot

**Hold.** The fixes resolve several original defects, but destination checks and interrupted-write recovery still leave paths to unintended changes. I also found regressions affecting first sign-in, draft recovery and Chat.

I verified the clean applet checkout `.` on `main`, reviewing `138e1dea49b229fc6ac747169decc8544dd37725..bec9ddf595f3c5169519c64a479fab0a8c117862`. The platform checkout `../../..` was clean on `feat/x-applet` at `52f964a4eabae20b02f7ce78215a9afc25459ec6`.

## Original blocking findings

**B1. Closed.** `android/src/main/java/applet/Sending.kt:17–19`, `src/page/areas/writing.ts:233–238` and `src/page/evidence.ts:87–93` now use the same parsed preparation name. Both the independent read and Kotlin fallback can observe completion.

**B2. Open.** `android/src/main/java/applet/Library.kt:53–64` correctly rejects an existing unbound namespace and gates ordinary requests on `READY`. However, it persists the binding before creating the namespace. Interrupt account A between those writes, let account B acquire the handle and create the namespace, then return to A. Both bindings now authorize the same namespace. Persist a provisional reservation and verify exclusive ownership before making either binding usable.

**B3. Closed for the reported queued writes.** `android/src/main/java/applet/Account.kt:165–170` cancels the previous account's jobs. `android/src/main/java/applet/WebPage.kt:56–62` checks cancellation after taking the page, and `src/page/module.ts:19–22` compares the supplied owner against the document. Chat, posting and bookmark jobs use that account scope.

**B4. Open.** `android/src/main/java/applet/Account.kt:40,85–99` suppresses immediate cover whenever `borrowed` is true. `android/src/main/java/applet/WebPage.kt:21–25` sets it for every operation holding the page. Unexpected pending readiness during a long operation therefore leaves all private UI, controls and playback eligible for five seconds. `android/src/main/java/applet/Shell.kt:39–50` also permits the toast host after disconnection because `live` is null. Restrict the exception to known moves and previously drawn rows. Require current proof for controls, private fields, toasts and playback.

**B5. Open.** `src/page/areas/chat.ts:232–246` now checks the drawn conversation against its route, closing the old-panel case. However, `src/page/areas/chat.ts:449–453,544–545` accepts a missing message owner and checks only that edit mode exists before sending. `android/src/main/java/applet/ChatActions.kt:95–98` supplies the intended key. Require that exact key in the active edit state immediately before submission. The wrong-edit transition remains unverified live.

**B6. Closed for the removed header.** `android/src/main/java/applet/EditProfile.kt:166,205–208` sends an explicit removal even without an original banner. `src/page/areas/people.ts:333–365` removes the pending picture, waits for disappearance, checks the form again and verifies the returned banner.

**B7. Open.** `android/src/main/java/applet/Sending.kt:55–66,90–93` passes the expected IDs and ordered media. `src/page/areas/writing.ts:273–298,382–391` checks the route and author's handle before clicking. It compares the parent and quote IDs only against the outgoing request, after the effect. Two posts by the same author remain indistinguishable in a stale composer. The draft-save path at lines 321–335 checks only the route and normalized text. Require the drawn destination and ordered attachments for both effects. Decline when identity cannot be established.

## Original important findings

**I1. Closed.** `android/src/main/java/applet/Account.kt:117–124` calls `android/src/main/java/applet/App.kt:102–111` on an owner change even when the phase remains `READY`. The new owner starts Chat, folders, drafts and receipt recovery in a fresh scope.

**I2. Open.** `android/src/main/java/applet/Actions.kt:156–170,316–331` now retains unknown receipts on return and restart. But `submit()` still consumes any earlier receipt with the same target before dispatch. `android/src/main/java/applet/ListForm.kt:34,153` gives every new List the same target. A subsequent creation silently reviews the earlier one. `android/src/main/java/applet/Sending.kt:134–137` also dismisses an uncertain thread receipt after only a prefix is proven. Require explicit review or conclusive reconciliation and retain the original attempt on the unresolved remainder.

**I3. Closed.** `src/page/evidence.ts:106–109` returns zero for missing state. `android/src/main/java/applet/Actions.kt:117–130` requires an explicit desired state or a confirmed command.

**I4. Open.** `android/src/main/java/applet/BookmarkActions.kt:39–49,130–150` now persists removal intent and rereads both sides. Yet the plain save at line 60 bypasses the per-post lock. After `finishRemoval()` reads an explicit false, a new save can succeed while the local service read is suspended. Cleanup then deletes the note and folders. Serialize ordinary saves with recovery and invalidate the pending removal on a newer save.

**I5. Closed for the original storage and acknowledgement faults.** `android/src/main/java/applet/Draft.kt:148–186,225–265` serializes separate per-owner documents. `android/src/main/java/applet/Sending.kt:87,165–180` waits before sending and before claiming local-save success. See the separate recovery regressions below.

**I6. Closed.** `android/src/main/java/applet/Chats.kt:108–133` preserves the edit and reply context while covered and restores the previous field on cancellation. `android/src/main/java/applet/ChatActions.kt:25–35` retains the distinction between editing and sending.

**I7. Open.** `src/page/areas/chat.ts:458–478` strips links, compares attachment counts and checks only whether a reply exists. Two different link-only messages, photos or replies can still match. `android/src/main/java/applet/Chats.kt:215–216` removes the parcel when that guessed bubble becomes sent. Require matching link, attachment and reply identities. Preserve uncertainty if multiple candidates fit.

**I8. Closed.** `android/src/main/java/applet/Lists.kt:106–117` supplies both IDs. `src/page/areas/lists.ts:41–67` resolves and rechecks the drawn row by List and person IDs independently of response order.

**I9. Closed for handle reassignment.** `android/src/main/java/applet/People.kt:85–88,142` includes the stable ID. `src/page/areas/people.ts:155–177,214–221,242–247` validates the current button's person and links menu selection to its trigger.

**I10. Open.** `src/page/evidence.ts:52–66` accepts arbitrary single-level subdomains, ignores ports, matches path fragments and allows requests sent up to 50 ms before the attempt. `src/page/areas/actions.ts:59–62` still accepts feedback for any post with the same direction. Such an answer can settle the wrong Kotlin submission. Match exact permitted origins, operations, target and request start. Leave unattributable errors unresolved.

**I11. Open on upgrade.** `src/page/post.ts:127` now requires explicit public visibility for new snapshots. But `android/src/main/java/applet/Draft.kt:175–182` copies old draft JSON unchanged before sanitizing it in memory. `android/src/main/java/applet/Library.kt:192–195` and `android/src/main/java/applet/Shelves.kt:121–130` still display legacy unknown-visibility excerpts. Sanitize during migration and suppress unverified legacy excerpts on read.

**I12. Closed.** `android/src/main/java/applet/App.kt:133,155,276` releases discarded screens. `android/src/main/java/applet/Feeds.kt:93–104,174–187` cancels watches and retries failed subscriptions with visible failure state.

**I13. Closed for the oversized value transport.** `src/page/store.ts:43–51` publishes versioned list fragments. `android/src/main/java/applet/Feeds.kt:160–166` joins complete records. `src/page/areas/writing.ts:434–441` bounds draft data and exposes continuation through X.

**I14. Closed.** `android/src/main/java/applet/PostRow.kt:177–188` returns the warning before composing media. `android/src/main/java/applet/Profile.kt:387–392` suppresses sensitive thumbnails and descriptions.

**I15. Open for replacements.** `android/src/main/java/applet/PostScreen.kt:35–47` handles an initial unavailable row. `src/page/timeline.ts:168–170` treats a replacement as an append, and `android/src/main/java/applet/Feeds.kt:254–270` keeps the first occurrence of a repeated key. An explicit replacement tombstone can therefore leave the old post and reply controls visible. Apply tombstones before deduplication.

## Original minor findings

**M1. Closed.** `src/page/network.ts:55–66` logs an operation name and fixed failure text without the parser exception.

**M2. Closed.** `tools/service.mjs:14–24` records the checked revision. `android/build.gradle.kts:46–60` requires the module, matching digest and revision before asset merging.

**M3. Closed.** `android/src/main/java/applet/MainActivity.kt:110–114` stops playback on destruction. `android/src/main/java/applet/Playback.kt:59,76–90` releases the player and allows the worker thread to expire after five idle seconds.

## New blocking defects

**N1. A journal read failure can invite a duplicate post.**  
`android/src/main/java/applet/Journal.kt:31–32` · `android/src/main/java/applet/Draft.kt:238–252` · `android/src/main/java/applet/UnsentScreen.kt:86–94`  
Interrupt delivery after the website accepts a single post. On restart, let the draft read succeed and the journal read fail. `left()` returns an empty list, and `settle()` converts the interrupted draft to `FAILED`. The UI says it was never sent and offers it again. Distinguish an unavailable journal from a successfully read empty journal. Leave interrupted drafts uncertain until recovery succeeds.

**N2. A delayed draft save can delete newer edits.**  
`android/src/main/java/applet/Sending.kt:158–174` · `android/src/main/java/applet/UnsentScreen.kt:63–94` · `android/src/main/java/applet/Draft.kt:226–235`  
Save a draft to X, reopen the local `KEPT` entry while the website is answering and edit it. The old confirmation callback removes the draft by token regardless of its newer contents or stage. The completion path removes it again. Capture an immutable attempt and draft revision. Remove only that revision, or keep the draft unavailable for editing until the save ends.

## New important defects

**N3. First sign-in can leave Home permanently empty.**  
`android/src/main/java/applet/Shell.kt:39–49` · `android/src/main/java/applet/Home.kt:90–100` · `android/src/main/java/applet/Account.kt:74,165–170` · `android/src/main/java/applet/Feeds.kt:89–100`  
On a cold signed-out start, Home can compose before readiness reports sign-in. Its watches belong to the account scope that `forget()` cancels. With no previous `self`, cleanup skips `app.forget()`. After sign-in, `getOrPut` returns those cached listings and information objects with canceled watches. Clear the feed cache whenever its scope is canceled, including before first proof.

**N4. A successful post can crash the applet while reading its confirmation.**  
`src/page/areas/writing.ts:299–306` · `src/page/post.ts:298–304` · `android/src/main/java/applet/Sending.kt:93–99` · `android/src/main/java/applet/PostModel.kt:202`  
A creation response with a valid ID but missing or unreadable post details appends `null` to `sent.posts`. Kotlin calls `getJSONObject` on every entry without handling that case. Preserve confirmed IDs separately, decode optional previews defensively and retain unresolved thread parts when their parent cannot be reconstructed.

**N5. A failed attachment send can replace a newer reply destination.**  
`android/src/main/java/applet/ChatActions.kt:38–49` · `android/src/main/java/applet/Conversation.kt:294,339–345`  
Send an attachment replying to A, then select Reply on B before the earlier attempt fails. The field is still empty, so the failure handler restores A over B. The next send uses A's key, which the page will correctly verify against the wrong native selection. Restore only if the composer has remained untouched since dispatch. Otherwise keep the failed parcel available separately.

**N6. Deleting a conversation retains the message being edited or answered.**  
`android/src/main/java/applet/ChatActions.kt:173–181` · `android/src/main/java/applet/Chats.kt:108–133,177–179`  
Start a reply or edit, return to the inbox, delete that conversation successfully and reopen it through the person's profile. Deletion calls the same `forget()` used for temporary cover. It retains the selected message, prior field and reply context in the cached `Talk`. Separate temporary cover from permanent deletion and evict the conversation after confirmed deletion.

## Verdict and coverage

**Hold.** Resolve the remaining destination, ownership and recovery defects before release. The first-sign-in regression also warrants verification on a fresh installation.

This was a read-only static review. I made no changes, ran no builds or tests, used no device and performed no website writes. I did not verify live DOM transitions, response variants, timing, accessibility traversal or packaging output. The platform-only finding I16 and the wider platform review belong to the separate reviewer. Both checkouts remained clean at their supplied revisions.
