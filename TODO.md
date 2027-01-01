# X delivery checklist

The [product guide](SPEC.md) describes the current build. This inventory covers ten groups of screens and sixteen groups of flows in this checkout. A local save keeps the post here. Changing X bookmarks takes a separate gesture.

| Inventory | Done | Partial | Target | Guide | Blocked | Total |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| [Screens](#screen-inventory) | 161 | 41 | 98 | 18 | 15 | 333 |
| [Flows](#flow-inventory) | 44 | 23 | 45 | 15 | 4 | 131 |

Each ID counts once in its table. This pass separates a usable part of a feature from a missing route, and describes specific X destinations separately from broader guidance. Reclassifying an existing route adds no native capability. A screen can show the right content while a separate action still needs X. The counts describe source coverage. They remain provisional until visual and device checks confirm the details.

- **Done** covers the main designed behavior, including sign-in pages meant to run on X. Exceptions and checks appear beside the row.
- **Partial** means part works here. The last column identifies the gap.
- **Target** requests a specific item or form on X. The reader finishes there. A redirect, missing proof or different account can turn this into guidance. A result such as Sent describes the intended website outcome, never a local receipt.
- **Guide** opens a wider page or an unconfirmed destination. The reader must find the control.
- **Blocked** means no confirmed route implements the requested behavior. A general destination without a known control does not count.

## Work in priority order

### 1. Keep playback safe and recoverable

- [x] [Playback](src/main/java/applet/Playback.kt) requests silence before checking outputs. Play can restore prior sound only with matching, nonempty outputs and continuing permission. [Showing](src/main/java/applet/Showing.kt) retries a failed pause during cleanup. [Sound](src/main/java/applet/Sound.kt) invalidates interrupted speaker requests.
- [ ] **F1.** A new video or speaker press now retries a failed release after the old activity closes. Verify with a failed pause and release across activity recreation. Sound must stay off until the old player confirms silence or releases.
- [ ] **F2 from recheck 15.** The next video now waits when three unrelated silent players are slow to close. Reproduce this with delayed releases. Verify one start without a new URL when a slot opens, no start after Back and no automatic playback after Pause. Check failure separately for shared output and repeated release errors.
- [ ] [Messages](src/main/java/applet/Chrome.kt) avoid the [small player](src/main/java/applet/SmallVideo.kt) when space permits. A message can still cover a silent list video's speaker or stay put if no space fits. Defer or reposition it so every control remains reachable. Check landscape, large text and the keyboard together.

### 2. Reconcile identity and content

- [x] [Timeline intake](src/page/timeline.ts) gathers notices before selecting rows. [Post parsing](src/page/post.ts) applies restrictions across matching copies and requires explicit download grants.
- [ ] A post unavailable notice without a copy of that post in the same answer leaves an existing card open. Carry the notice by ID into [Feeds](src/main/java/applet/Feeds.kt). Close stale cards, embeds and export actions without deleting a deliberate local save. Check both arrival orders and a later refresh.
- [ ] Check [profile ownership](src/page/holders.ts), reposts, article embeds, a renamed handle and a vacant handle. Require known IDs to agree before opening a person. Confirm a late response cannot revive restricted content. Check missing request times and more than four answers for the same embedded post.
- [ ] In [media renewal](src/main/java/applet/WebPage.kt), distinguish a moved clip or changed poster from a different file before accepting a new URL. Current checks can refuse the same media. Bound a slow lookup itself as well as the delay between attempts. Verify one complete permitted file and no published partial file on cancellation or proof loss.
- [ ] In [thread saves](src/main/java/applet/ThreadSaves.kt), avoid rescanning up to 100 posts per item while preserving eligibility checks. Interrupt and resume a long selection without changing earlier notes or duplicating entries.

### 3. Keep website changes deliberate

- [x] [Native actions](src/main/java/applet/Effects.kt) and [page commands](src/page/effects.ts) gate likes, reposts, X bookmarks and public follows. Sign-in, challenges, unlocking, passcodes, security, payments, reporting and eligibility checks stay with X on purpose.
- [x] On Samsung, the first post menu offered Add to X bookmarks separately from Save on the phone. X confirmed both adding the test post and removing it. The native Bookmarks list showed the addition and returned to the starting state after reopening History.
- [ ] Recheck posts with a missing or covered bookmark button. An earlier attempt from the nested menu produced no confirmed addition. Check the exact article and button before retrying.
- [ ] Keep other writes on X until the exact markup has been observed and reviewed **one action at a time**. Check [toggle evidence](docs/site.md#post-toggles) on ordinary posts, quotes and video. Establish owner, target, initial state, positive and negative results, cancellation and ambiguous return. Require fresh evidence after navigation. Never repeat an uncertain action. Recheck the relevant Target and Guide rows independently.
- [x] [Composer fixtures](src/test/page/writing.test.mjs) cover poll expiry, changed choices, a replaced form, excessive deadlines, an unexpected community, oversized input and duplicate refusals. A matching label alone cannot submit a post.
- [ ] Check [action recovery](src/main/java/applet/Journal.kt) with an uncertain poll and over 40 unrelated receipts, a late list roster and ambiguous chat attachments. Preserve uncertainty without resending or reopening a dismissed form.

### 4. Resolve dependencies and partial rows

- [ ] **Developer decision.** What may remain visible during a sign-in re-check? [Guard](src/main/java/applet/Guard.kt) hides private content at once. Preserve this default pending a decision. Verify expiry, same-owner recovery, account change and cold offline launch separately.
- [ ] **SDK.** The embedded browser lacks a file chooser. Keep upload and image search separate from native backup file selection. Verify selection, cancellation and return to the right account before offering embedded uploads. The platform link panel also controls reading, errors and page actions.
- [ ] **Site and account state.** Check live pin identity, unread counts, restricted replies, creator and organization tabs, Chat unlock, download grants and Spaces eligibility where available. Show a value only when X ties it to the current item. Keep unavailable controls out of the applet.
- [ ] **Local gaps.** Use the implementation links above each table to finish Partial rows. Verify every missing field or interaction in the last column. For blocked rows retain a working exit and clear explanation until the required capability exists. Recount after a status changes.

## Reactive timeline and search

The applet now accepts feed batches under the same proof and list generation, restores a document only while still wanted and stops offering results for old text. Verified Home, Explore, Search, Following, Saved and Settings on the upgraded default Dev app. Recheck interrupted suggestions, refresh undo, switching during decode and bookmark recovery with controlled fixtures. A neutral cover can still hide private results during a site move.

Opening Search this timeline now filters loaded posts without demanding a website move. In two warm trials the editor was present on the first observation. A cold start can still cover private rows until identity is known. Retest the editor when a website action interrupts a timeline change.

On a recent Dev build, a Like appeared in a separate read of Likes. Latest, People, Media and Lists remained selectable during search moves. The query stayed hidden while account proof was missing. Retest on the final build.

The composer checks exercise field transfer, the form guard and response matcher separately. Review on X requires an exact empty field. On a Dev phone, prefill stopped at an unverified audience. Copy and open X reached the intended reply. Recheck the direct manual choice after a failed prefill, including Back to draft. Only a person can press Post. Check reply and quote destinations, an interrupted transfer and the preserved draft after returning.

## Evidence and checks still due

The Samsung Dev check opened a video directly in the player and returned to Following with one Back. The earlier restored Home card had required opening the post first. On subsequent restarts the timeline supplied live clips, so the restored poster, expired address, slow response and Back during lookup still need a controlled replay. In each case check the account, post, poster and position before allowing playback. A response after dismissal must leave the current screen and audio alone.

On the same phone the composer opened the schedule calendar, time and time zone, reply permissions, poll choices and poll length. Removing the poll and backing out of the empty composer returned to Home. Reply showed the existing audience. No post, repost, message or follow was submitted. Check final submission, loss of proof, shared chat files and cancellation of a slow photo separately.

Earlier phone builds showed silent Home scrolling, Following, tabs, Lists, Alerts, a post and Back, the drawer, a profile, a photo and search. A disposable draft survived saving, reopening and editing. After discard it stayed gone on restart. On `5abd3ea` the feed video remained silent. A tap where a hidden bar used to be reached a reply editor. Scroll up to reveal the bar first. These observations do not verify the final build.

The earlier `05d632c` run reported 48 passing unit tests, clean type checks, 17 passing and five failing page checks, and lint with 19 warnings and eight hints. Only 247 of 729 shell touch checks ran in that round. **482 touch checks did not run on the final build.** Do not carry earlier passes forward as final results.

- [ ] Run the full touch set on the final build. Repeat article, repost, embed, delayed response, gap, rotation, storage and preference checks. Compare every Done screen with its design at normal and large text sizes.
- [ ] Repeat silent navigation with warm and cold Home, delayed refresh and Undo, tabs, drawer identity, pin conflicts, post targets, photo return, and unavailable saved items. Check account separation after switch and sign-out. Verify a late refresh preserves position and current counts.
- [ ] Exercise real keyboard composition, selection, newlines, Back, rotation, process interruption, storage failure and recovery of a separate copy. Check category drag cancellation, multi-select, move, note focus, interrupted import, export and restoration.
- [ ] Check TalkBack labels, focus order and return through menus, sheets, Accessibility and Moksha Settings. With disposable data verify diagnostic timer, Stop, preview and deletion. Repeat for the shared renderer only during distribution verification.
- [ ] After sound clearance, verify Pause, remute, loss of focus, keyboard, Home, tab change, explicit shrink, drag, audio route changes and interrupted permission waits. Verify Pictures and Movies separately on permitted fixtures.
- [ ] Measure comparable cold starts and scroll journeys. Separate first display, responsive sign-in, first live Home and late frames. Earlier signed-out samples measured 2,082 ms with 31 of 35 janky frames and 2,199 ms with 12 of 14 over ten seconds. Network conditions differed.

### Acceptance checks by journey

Use disposable content for changes. For a website handoff, check where the reader lands, what X offers and what the applet shows after Back. Keep missing evidence distinct from a refused action.

- [ ] **Accounts.** Check a first sign-in, locked and expired states, adding, reordering, restarting and switching. Check removal with changed counts, partial deletion and a still-signed-in website. Require a fresh owner before showing private data. Confirm ordinary sign-out preserves local work.
- [ ] **Home.** Reach the end of both main lists. Check the caught-up marker after paging, errors and Undo. Reopen reordered pins, expire a snooze and compare Following sort after loading another page. Ensure timeline search sends nothing before Search all of X.
- [ ] **Posts.** Hold Repost, open quote participants, follow missing thread parents and compare limited, hidden and nested replies. Check translations, sensitive reveals, poll status, note ratings and ad disclosures. On own posts check expired edits, pin replacement, reply moderation, deletion, promotion and delayed analytics. Do not infer a successful change from Back.
- [ ] **Media and links.** Switch gallery items before export. Check captions, quality changes, next clip, full screen and expired share access. Deny export on restricted or changed media. Verify linked-page failure, article fallback and the originating scroll position on return.
- [ ] **Composer.** Paste a long multiline draft. Check weighted overflow, thread order, mentions, quote and reply targets, community audience and interrupted handoffs. Check scheduled entries and attachment recovery. Verify the original draft survives an uncertain return and that removal preserves newer text.
- [ ] **Discovery and Alerts.** Check a changing sports score, time zone, expanded story, local search history after restart, all result tabs, filter totals and reset. Compare grouped counts with omitted actors, Verified paging, reduction and Undo. Keep security notices visible.
- [ ] **Chat.** Check locked and unlocked views, requests, group roles, recipient selection, message selection and Back. Change search terms while suggestions arrive. Verify that leaving the recipient picker preserves a loaded Likes list and hides it during any loss of proof. Verify that a stale chat field cannot copy text and that a missed visit keeps every selection. Compare shared-item paging and attachment types. Check saved text through process loss, expiry, deletion and sign-out. Require proof before restoring it or showing a clipboard preview.
- [ ] **People and places.** Check profile restrictions, follow requests, QR sharing, import, cancellation and changing accounts during the picker, organization affiliates and return from Highlights. Verify private list visibility, member counts, community approval and leaving, and planned versus live Spaces. Check Grok history, limits and attachment handoff. Verify creator and plan destinations without purchasing.
- [ ] **Library.** Check notes at 280 and 1,000 code points, old notes, duplicate names, overlapping category moves, sorting across pages and bulk edits of 100 copies. Resume a thread subset and a partial import after restart. Confirm counts, no duplicate copies and unchanged X bookmarks. Export each format with and without notes. Restore a backup twice, interrupt a file and check revision conflicts before clearing disposable data.
- [ ] **Settings.** Restart with each theme and initial timeline. Check the signed-out cover, all link choices, text sizes and reduced motion. Verify search, account labels, shared roles, contact controls, alert choices and website values after Back. Check text reporting without a receiving app. Compare offline license notices with [Zen Maru Gothic](src/main/assets/licenses/zenmarugothic-OFL.txt) and [IBM Plex Mono](src/main/assets/licenses/ibmplexmono-OFL.txt).

## Screen inventory

### 01 Start and accounts

[Shell](src/main/java/applet/Shell.kt), [Accounts](src/main/java/applet/Accounts.kt), [Drawer](src/main/java/applet/Drawer.kt), [Guard](src/main/java/applet/Guard.kt)

| ID | Screen | Status | Scope or remaining step |
| --- | --- | --- | --- |
| 01/01 | Welcome | Done |  |
| 01/02 | X sign-in | Done | X hosts the form. |
| 01/03 | Security check | Done | X handles the challenge. |
| 01/04 | First load | Done | Neutral placeholders until identity returns. |
| 01/05 | Signed out | Done |  |
| 01/06 | Menu | Partial | [Menu](src/main/java/applet/Drawer.kt) opens the main destinations. No Calls directory. |
| 01/07 | Switch account | Partial | Other accounts have handles only. Names, photos and counts need site data. |
| 01/08 | Switching | Target | [Accounts](src/main/java/applet/Accounts.kt) opens the account chooser on X. The reader selects the account there. |
| 01/09 | Add an account | Done | Finish adding on X. |
| 01/10 | Manage accounts | Partial | Local order and removal work. Link routing and phone alerts are unavailable. |
| 01/11 | Account options | Partial | Removal and order work. Link and notification rules need platform support. |
| 01/12 | Remove account | Done | Current account only. Switch first for another account. |
| 01/13 | Offline | Partial | Warm Home can retain rows. Cold start needs proof before showing posts. |
| 01/14 | Couldn't load | Done |  |
| 01/15 | Session ended | Partial | Private content disappears immediately. Retention decision pending. |
| 01/16 | Slow down | Done |  |
| 01/17 | Account locked | Done |  |
| 01/18 | Applet needs an update | Partial | Retry and original page work. No built-in update check. |
| 01/19 | Original page | Done | Moksha supplies the header. |

### 02 Home

[Home](src/main/java/applet/Home.kt), [HomeOptions](src/main/java/applet/HomeOptions.kt), [Timelines](src/main/java/applet/Timelines.kt), [PostRow](src/main/java/applet/PostRow.kt), [PostMenu](src/main/java/applet/PostMenu.kt)

| ID | Screen | Status | Scope or remaining step |
| --- | --- | --- | --- |
| 02/01 | For you | Done | Check clipped tabs, ALT badge and counts after Back. |
| 02/02 | Following | Done | Order applies to loaded rows. |
| 02/03 | Sort Following | Done |  |
| 02/04 | A pinned list | Partial | Missing kind, link and member count. X must tie these to this tab. |
| 02/05 | New posts waiting | Done |  |
| 02/06 | Caught up | Done |  |
| 02/07 | People to follow | Partial | [Follow controls](src/main/java/applet/People.kt) share pending state. Verify a public suggestion and its profile. |
| 02/08 | Following, empty | Done |  |
| 02/09 | Timelines | Partial | Separate search, local order, limited type information. Pin changes use X. |
| 02/10 | Find a timeline | Guide | Search tabs and lists here. Find topics on X. |
| 02/11 | Edit pinned | Guide | Change local order here. Use Home on X for site pins. |
| 02/12 | Snooze topics | Partial | Word and hashtag matching only. X supplies no reliable topic per post. |
| 02/13 | Repost, pin, reply, long text | Done |  |
| 02/14 | Quote, link, thread | Done | Check scroll restoration after opening each target. |
| 02/15 | Photos, GIF, article | Done |  |
| 02/16 | Notes, warnings, limits | Done | Specific English removal and audience notices where recognized. Other reasons can share a generic message. |
| 02/17 | Ad, translation, community, labels | Done |  |
| 02/18 | Poll, before voting | Target |  |
| 02/19 | Poll, after voting | Done |  |
| 02/20 | Liked, reposted, saved | Partial | All three marks update here. Check the repost count after returning. |
| 02/21 | Repost | Partial | [Repost sheet](src/main/java/applet/PostMenu.kt) checks the current account. No alternate-account action. |
| 02/22 | Reposted | Partial | Check the success message and Undo after a confirmed response. |
| 02/23 | Undo repost | Partial | Requires a menu linked to the original post. Verify a fresh read after undo. |
| 02/24 | Share | Done | [Share sheet](src/main/java/applet/SendTo.kt) includes recipient search, chat selection, Copy link and Android sharing. |
| 02/25 | Send in Chat | Target | Review the text and open each selected chat separately. Paste and send on X. |
| 02/26 | Sent | Target |  |
| 02/27 | Link copied | Done |  |
| 02/28 | Post menu | Done |  |
| 02/29 | Not interested | Target |  |
| 02/30 | Followed | Partial | Check the acknowledgement against an independent profile read. |
| 02/31 | Muted | Target |  |
| 02/32 | Block | Target |  |
| 02/33 | Report | Target | [Open the post](src/main/java/applet/PostMenu.kt) or [profile](src/main/java/applet/People.kt). Choose the reason and submit on X. |
| 02/34 | Ad menu | Target |  |
| 02/35 | Add to lists | Guide | Find membership controls on X. |
| 02/36 | Action refused | Partial | Likes and X bookmarks roll back. Missing confirmation requires review. Other actions use X. |

### 03 Reading a post

[PostScreen](src/main/java/applet/PostScreen.kt), [Engagements](src/main/java/applet/Engagements.kt), [Viewer](src/main/java/applet/Viewer.kt), [Player](src/main/java/applet/Player.kt), [Article](src/main/java/applet/Article.kt)

| ID | Screen | Status | Scope or remaining step |
| --- | --- | --- | --- |
| 03/01 | Post | Done |  |
| 03/02 | Sort replies | Done |  |
| 03/03 | Reply in place | Target |  |
| 03/04 | Reply sent | Target |  |
| 03/05 | A thread | Done | More of a thread appears when X supplies it. |
| 03/06 | Replies to replies | Done |  |
| 03/07 | Reposts and quotes | Done | Recent quotes use search. Check live ordering. |
| 03/08 | Reposted by | Done |  |
| 03/09 | Hidden replies | Done |  |
| 03/10 | Replies limited | Done | Unknown rules use a generic restriction. |
| 03/11 | Loading replies | Done |  |
| 03/12 | Post unavailable | Done |  |
| 03/13 | Ask about a post | Target | [Open the post](src/main/java/applet/Routes.kt) and use its Grok control on X. |
| 03/14 | Community note | Target |  |
| 03/15 | Your post | Done |  |
| 03/16 | Your post menu | Target |  |
| 03/17 | Delete post | Target |  |
| 03/18 | Post deleted | Target | Check deletion on X. No guaranteed profile return or success message. |
| 03/19 | Pinned | Target |  |
| 03/20 | Change who can reply | Target |  |
| 03/21 | Reply to you, menu | Target | Broader author menu. X handles moderation. |
| 03/22 | How it's doing | Target | [Open the post’s analytics](src/main/java/applet/PostMenu.kt) on X when eligible. |
| 03/23 | Edit history | Target | [Open earlier versions](src/main/java/applet/PostActions.kt) on X for an edited post. |
| 03/24 | Photo | Done | Verify close after swiping to another picture. |
| 03/25 | Photo options | Partial | [Share or save eligible media](src/main/java/applet/PhotoShare.kt). Image search is missing. |
| 03/26 | Photo saved | Done | Requires an explicit grant. Check live photo eligibility. |
| 03/27 | Picture description | Done |  |
| 03/28 | Video | Done | Full screen requires a wide video. |
| 03/29 | Full screen video | Done |  |
| 03/30 | Small window | Done | Explicit in-app continuation only. |
| 03/31 | Video settings | Done | Quality and captions depend on the clip. Saving requires permission. |
| 03/32 | Link with the post | Partial | [Open the link](src/main/java/applet/ReadingPreferences.kt) with an optional public post excerpt. No draggable discussion. |
| 03/33 | Post pulled up | Blocked | No draggable discussion above the panel. |
| 03/34 | Tucked while reading | Blocked | No custom collapse on scroll. |
| 03/35 | Page options | Blocked | Moksha supplies page options. |
| 03/36 | Link won't open | Partial | Offer a browser after a launch failure. The platform handles errors inside the panel. |
| 03/37 | Liked from the page | Blocked | No Like control in the panel. |
| 03/38 | Reader view | Blocked | No applet reader controls over the panel. |
| 03/39 | Article | Done |  |

### 04 Writing a post

[Composer](src/main/java/applet/Composer.kt), [ComposerPage](src/main/java/applet/ComposerPage.kt), [Draft](src/main/java/applet/Draft.kt), [Sending](src/main/java/applet/Sending.kt), [UnsentScreen](src/main/java/applet/UnsentScreen.kt)

| ID | Screen | Status | Scope or remaining step |
| --- | --- | --- | --- |
| 04/01 | New post, empty | Done |  |
| 04/02 | New post, written | Target |  |
| 04/03 | Nearly full | Target |  |
| 04/04 | Too long | Target |  |
| 04/05 | Mention someone | Done | Local candidates first. A tap requests one name. |
| 04/06 | Add a topic | Done | Local matches depend on prior content. A tap requests one topic. |
| 04/07 | Who sees it | Done | [Choose the profile or a joined community](src/main/java/applet/Audience.kt) and keep writing. Check a renamed or unavailable community on reopen. |
| 04/08 | Who can reply | Partial | The [picker](src/main/java/applet/Audience.kt) saves a draft choice. Apply it on X before posting. A reply shows the inherited rules. |
| 04/09 | Post from | Blocked | Switch accounts before composing. |
| 04/10 | Choose photos | Blocked | No custom gallery. Use the browser for website uploads. |
| 04/11 | With photos | Target |  |
| 04/12 | Describe a photo | Target |  |
| 04/13 | Edit a photo | Target |  |
| 04/14 | Tag people | Target |  |
| 04/15 | GIFs | Target |  |
| 04/16 | Poll | Partial | Draft two to four choices and review them here. Add them to the poll on X. |
| 04/17 | Poll length | Done | [Length picker](src/main/java/applet/Poll.kt) checks five minutes to seven days. Verify the saved value after reopening. |
| 04/18 | Schedule | Done | [Date, time and zone](src/main/java/applet/DraftSchedule.kt) stay in the local draft. Check skipped and repeated local times and reopening. |
| 04/19 | Ready to schedule | Partial | Tap the time to change or clear it. Schedule opens a review. The reader sets the time on X. |
| 04/20 | Add a place | Guide | [More options](src/main/java/applet/ComposerPage.kt) opens X’s composer or Grok. Find the setting or finish writing there. |
| 04/21 | More to add | Target |  |
| 04/22 | Say what this is | Guide | [More options](src/main/java/applet/ComposerPage.kt) opens X’s composer or Grok. Find the setting or finish writing there. |
| 04/23 | Thread | Target |  |
| 04/24 | Quote | Target | Save the attachment before typing. Review on X requires its matching author preview and ID. |
| 04/25 | Reply, full page | Partial | Keep a draft and check the inherited rules in the editor. Review and press Post on X. |
| 04/26 | Edit a post | Target | [Edit](src/main/java/applet/PostMenu.kt) opens the post when its edit window allows. Finish in X’s editor. |
| 04/27 | Sending | Target |  |
| 04/28 | Sent | Target |  |
| 04/29 | Didn't send | Target |  |
| 04/30 | Already said | Target |  |
| 04/31 | Scheduled | Target |  |
| 04/32 | Leave the composer | Done | Unchanged saved drafts can close directly. |
| 04/33 | Draft saved | Done | Wait for storage acknowledgement. Failure leaves the editor open. |
| 04/34 | Drafts | Done | Unreadable records or missing attachments limit recovery. |
| 04/35 | Scheduled | Guide | Find scheduled entries on X. |
| 04/36 | Scheduled post | Guide | The composer cannot prove which scheduled post it holds. |
| 04/37 | Select drafts | Done |  |
| 04/38 | Delete drafts | Done |  |
| 04/39 | No drafts | Done |  |

### 05 Explore and search

[Explore](src/main/java/applet/Explore.kt), [Search](src/main/java/applet/Search.kt), [Filters](src/main/java/applet/Filters.kt), [People](src/main/java/applet/People.kt)

| ID | Screen | Status | Scope or remaining step |
| --- | --- | --- | --- |
| 05/01 | Explore | Done |  |
| 05/02 | Trending | Done | Trend changes use X. |
| 05/03 | News | Done |  |
| 05/04 | Sport | Done |  |
| 05/05 | A story | Done |  |
| 05/06 | Trend options | Guide | Locate the trend in X's list. |
| 05/07 | Search, before typing | Done |  |
| 05/08 | Clear recent | Done | Keep recent entries until storage confirms removal. |
| 05/09 | Nothing recent | Done |  |
| 05/10 | While typing | Done |  |
| 05/11 | Results, Top | Done |  |
| 05/12 | Results, Latest | Done | Keep tabs visible on a switch. Check the query, badge and rows hide together during proof loss. |
| 05/13 | Results, People | Done |  |
| 05/14 | Results, Media | Done |  |
| 05/15 | Results, Lists | Done |  |
| 05/16 | No results | Done | Spellings depend on X. |
| 05/17 | Search options | Done |  |
| 05/18 | Filters | Done | Check poll searches live. Reset keeps the main words. |
| 05/19 | Date range | Done |  |
| 05/20 | Filtered results | Done |  |
| 05/21 | Find people | Target |  |
| 05/22 | Find people by topic | Blocked | Creators replaces unavailable topic discovery. |
| 05/23 | People you may know | Target |  |

### 06 Notifications

[Notifications](src/main/java/applet/Notifications.kt)

| ID | Screen | Status | Scope or remaining step |
| --- | --- | --- | --- |
| 06/01 | All | Done |  |
| 06/02 | Mentions | Done |  |
| 06/03 | Verified | Done | Derived from returned participants. Omitted members can hide a match. |
| 06/04 | All, empty | Done |  |
| 06/05 | See less often | Done | Local reduction only. |
| 06/06 | Seeing fewer | Done | No change to X preferences. |
| 06/07 | New followers | Target |  |
| 06/08 | Allow phone alerts | Blocked | No phone notification delivery. |

### 07 Chat

[Chat](src/main/java/applet/Chat.kt), [Conversation](src/main/java/applet/Conversation.kt), [ChatInfo](src/main/java/applet/ChatInfo.kt), [ChatActions](src/main/java/applet/ChatActions.kt)

| ID | Screen | Status | Scope or remaining step |
| --- | --- | --- | --- |
| 07/01 | Chat passcode | Guide | [Open Chat on X](src/main/java/applet/Chat.kt) to complete setup or enter the passcode. |
| 07/02 | Enter passcode | Guide | [Open Chat on X](src/main/java/applet/Chat.kt) to complete setup or enter the passcode. |
| 07/03 | Inbox | Partial | Unread dots lack per-chat totals. |
| 07/04 | Inbox, empty | Done |  |
| 07/05 | Filter | Partial | Four filters work. Mark all read requires X. |
| 07/06 | Filtered to unread | Partial | No per-chat totals. |
| 07/07 | Hold a chat | Guide | Locate the chat in X's inbox. |
| 07/08 | Delete chat | Guide | Check the conversation before deleting on X. |
| 07/09 | Search chats | Partial | Search names, [loaded messages](src/main/java/applet/InboxSearch.kt) and inbox previews. Unloaded history requires X. |
| 07/10 | Requests | Done |  |
| 07/11 | One request | Partial | Read the request here. X handles acceptance, deletion and blocking. |
| 07/12 | New message | Partial | [Search recipients](src/main/java/applet/ChatPeople.kt) and open a chat. X decides who can receive messages. |
| 07/13 | New group | Guide | [Create a group](src/main/java/applet/ChatPeople.kt) opens Chat. Follow the steps on X. |
| 07/14 | Conversation | Partial | Read and prepare text here. No proven encryption label. Send and attach elsewhere. |
| 07/15 | Writing | Target |  |
| 07/16 | Didn't send | Target |  |
| 07/17 | Hold a message | Target | Find the message in the requested conversation. |
| 07/18 | Reply to a message | Target | Find the message in the requested conversation. |
| 07/19 | Delete message | Target | Find the message in the requested conversation. |
| 07/20 | Add to a message | Target | Find the message in the requested conversation. |
| 07/21 | Voice message | Guide | [Open the chat in a browser](src/main/java/applet/Conversation.kt). Recording depends on browser and account support. |
| 07/22 | Group | Partial | Same limits as direct messages. |
| 07/23 | Chat details | Target |  |
| 07/24 | Group details | Partial | [Group details](src/main/java/applet/ChatInfo.kt) shows the group, search and shared items. Change participants on X. |
| 07/25 | Photos, links and files | Done | Automatic and manual paging. Oldest boundary unverified. |
| 07/26 | Mute | Target |  |
| 07/27 | Disappearing messages | Target | [Open conversation details](src/main/java/applet/ChatInfo.kt) on X and choose the setting there. |
| 07/28 | Calls | Blocked | No native call history or confirmed directory. |
| 07/29 | A call | Blocked | A capable external browser and site support are required. |

### 08 Profiles, lists and places

[Profile](src/main/java/applet/Profile.kt), [Lists](src/main/java/applet/Lists.kt), [CommunityScreen](src/main/java/applet/CommunityScreen.kt), [Spaces](src/main/java/applet/Spaces.kt), [Grok](src/main/java/applet/Grok.kt)

| ID | Screen | Status | Scope or remaining step |
| --- | --- | --- | --- |
| 08/01 | Profile | Done | [Profile](src/main/java/applet/Profile.kt) can show verified controls while the header loads. Compare first visit, quick return, proof loss and a changed handle. Highlights opens X. |
| 08/02 | Following them | Partial | Public profiles with a verified control. Alerts still open X. |
| 08/03 | Unfollow | Partial | Confirm in the applet. Check X's question, cancellation and the resulting relationship. |
| 08/04 | Alerts for an account | Target | [Open the profile](src/main/java/applet/People.kt) and choose alerts using the bell on X. |
| 08/05 | Replies | Done |  |
| 08/06 | Media | Done |  |
| 08/07 | Highlights | Target | [Open Highlights](src/main/java/applet/Profile.kt) on X when that tab is available. |
| 08/08 | Profile menu | Target |  |
| 08/09 | About this account | Done |  |
| 08/10 | Muted account | Target |  |
| 08/11 | Blocked by you | Target |  |
| 08/12 | They blocked you | Done |  |
| 08/13 | Protected account | Done |  |
| 08/14 | Follow requested | Target |  |
| 08/15 | Organisation with affiliates | Done | Verify affiliates and Back on a device. |
| 08/16 | No such account | Done |  |
| 08/17 | Suspended account | Done |  |
| 08/18 | Your profile | Done |  |
| 08/19 | Your profile menu | Done |  |
| 08/20 | Your profile, no posts | Done |  |
| 08/21 | Edit profile | Target |  |
| 08/22 | QR code | Partial | [Scan one](src/main/java/applet/ProfileMenu.kt) reads the original profile PNG shared by this applet. No camera scan. |
| 08/23 | Followers | Done |  |
| 08/24 | Following | Done |  |
| 08/25 | Likes | Done |  |
| 08/26 | Likes, empty | Done |  |
| 08/27 | Lists | Done |  |
| 08/28 | No lists | Done |  |
| 08/29 | One list | Done |  |
| 08/30 | List menu | Target |  |
| 08/31 | People on a list | Target |  |
| 08/32 | New list | Target |  |
| 08/33 | Add people | Target |  |
| 08/34 | Edit list | Target |  |
| 08/35 | Delete list | Target |  |
| 08/36 | Communities | Done |  |
| 08/37 | Explore communities | Done |  |
| 08/38 | Search communities | Done |  |
| 08/39 | A community | Target |  |
| 08/40 | About a community | Done |  |
| 08/41 | Join | Target |  |
| 08/42 | Community menu | Target |  |
| 08/43 | Spaces | Partial | Derived from recent posts. No complete directory. Reminders use X. |
| 08/44 | Listening to a Space | Target | [Open the room](src/main/java/applet/Spaces.kt) on X. Playback depends on website support. |
| 08/45 | Start a Space | Target | [Start a Space](src/main/java/applet/Spaces.kt) opens X’s hosting page. X decides eligibility. |
| 08/46 | Grok | Target |  |
| 08/47 | An answer | Target | [Write a question](src/main/java/applet/Grok.kt), then paste, send and read the answer on X. |
| 08/48 | Past chats | Guide | [Open Grok](src/main/java/applet/Grok.kt) and find chat history on X. |
| 08/49 | Limit reached | Blocked | X explains usage limits. |
| 08/50 | Creator Studio | Target | [Open Creator Studio](src/main/java/applet/Drawer.kt) on X. |
| 08/51 | Premium | Target | [Open Premium](src/main/java/applet/Drawer.kt) on X. Plans and payment stay there. |

### 09 Saved and categories

[BookmarkActions](src/main/java/applet/BookmarkActions.kt), [Categories](src/main/java/applet/Categories.kt), [Shelves](src/main/java/applet/Shelves.kt), [BringOver](src/main/java/applet/BringOver.kt), [SavedFiles](src/main/java/applet/SavedFiles.kt)

| ID | Screen | Status | Scope or remaining step |
| --- | --- | --- | --- |
| 09/01 | Saved | Done |  |
| 09/02 | Save to categories | Done | Usual category starts selected. |
| 09/03 | Two chosen | Done |  |
| 09/04 | Find or make one | Done |  |
| 09/05 | New category | Done |  |
| 09/06 | Ready to make | Done |  |
| 09/07 | Name in use | Done |  |
| 09/08 | Add a note | Done | Check keyboard clearance and focus return. |
| 09/09 | Saved to two | Done | Optional Add on X can replace Change. |
| 09/10 | Remove a saved post | Done |  |
| 09/11 | Saved | Done |  |
| 09/12 | All saved | Done |  |
| 09/13 | Sort | Done |  |
| 09/14 | List options | Done |  |
| 09/15 | No category | Done |  |
| 09/16 | Loading | Done | Check intermediate loading with a slow library. |
| 09/17 | Nothing saved | Done |  |
| 09/18 | Trains and maps | Done |  |
| 09/19 | Empty category | Done |  |
| 09/20 | Category menu | Done |  |
| 09/21 | Rename and recolour | Done |  |
| 09/22 | New category | Done |  |
| 09/23 | Reorder | Done | Verify drag cancellation and the delete target. |
| 09/24 | Move everything | Done | Verify return to Saved after a successful move. |
| 09/25 | Delete category | Done |  |
| 09/26 | Category deleted | Done |  |
| 09/27 | Saved item menu | Done |  |
| 09/28 | Change categories | Done |  |
| 09/29 | Edit note | Done |  |
| 09/30 | Taken out | Done |  |
| 09/31 | Removed | Done | Feedback waits for account proof. |
| 09/32 | Select several | Done |  |
| 09/33 | Sort several | Done |  |
| 09/34 | Remove several | Done |  |
| 09/35 | Deleted on X | Done | Check lookup by post ID and fallback on a device. |
| 09/36 | Search saved | Done |  |
| 09/37 | Results | Done |  |
| 09/38 | No results | Done |  |
| 09/39 | Saved settings | Partial | The switch offers Add on X after a local save. It needs a separate tap to change the X bookmark. |
| 09/40 | Bring over | Done |  |
| 09/41 | Bringing over | Done |  |
| 09/42 | Brought over | Done |  |
| 09/43 | Stopped part way | Done |  |
| 09/44 | Save a copy | Done |  |
| 09/45 | Changed twice | Done |  |
| 09/46 | Delete everything | Done |  |

### 10 Settings

[Settings](src/main/java/applet/Settings.kt), [OwnSettings](src/main/java/applet/OwnSettings.kt), [Display](src/main/java/applet/Display.kt), [Muted](src/main/java/applet/Muted.kt)

| ID | Screen | Status | Scope or remaining step |
| --- | --- | --- | --- |
| 10/01 | Settings | Done |  |
| 10/02 | Search settings | Done | Check results and scrolling with the keyboard open. |
| 10/03 | Your account | Done |  |
| 10/04 | Change username | Target | [Username](src/main/java/applet/Settings.kt) opens the username page. X checks availability and saves changes. |
| 10/05 | Username taken | Blocked | X checks availability. |
| 10/06 | Label this account | Target |  |
| 10/07 | Sign out | Guide | No proof of an intermediate confirmation. |
| 10/08 | Security and access | Target |  |
| 10/09 | Shared access | Target | [Shared access](src/main/java/applet/Settings.kt) opens X’s delegate settings. |
| 10/10 | Privacy and safety | Done | Values require a recent reading in this session. |
| 10/11 | Who sees your posts | Target |  |
| 10/12 | Protect posts | Guide | Find the switch on the audience page. |
| 10/13 | Photo tagging | Target |  |
| 10/14 | Your posts | Target |  |
| 10/15 | Sensitive media | Target |  |
| 10/16 | Muted accounts | Target |  |
| 10/17 | Muted accounts, empty | Done |  |
| 10/18 | Muted words | Guide | Find the term on X. |
| 10/19 | Mute a word | Target |  |
| 10/20 | Blocked accounts | Target |  |
| 10/21 | Being found | Target |  |
| 10/22 | Remove contacts | Target |  |
| 10/23 | About your account | Target |  |
| 10/24 | Ads, partners and Grok | Target |  |
| 10/25 | Notifications | Target |  |
| 10/26 | What to alert me about | Target |  |
| 10/27 | Email | Target |  |
| 10/28 | Hide from certain people | Target |  |
| 10/29 | Chat | Target |  |
| 10/30 | Who can message you | Target |  |
| 10/31 | Calls | Target |  |
| 10/32 | Chat storage | Blocked | No separate chat file cache. Opens phone storage. |
| 10/33 | Reset chat | Blocked | No local copy of the website's decrypted chat store to reset. |
| 10/34 | Timeline and links | Done |  |
| 10/35 | Explore | Target | X supplies Explore and sports controls. |
| 10/36 | Places | Target |  |
| 10/37 | Spaces | Target |  |
| 10/38 | Accessibility and display | Partial | No Spaces sounds preference without native playback. |
| 10/39 | Play videos | Done |  |
| 10/40 | Languages | Target | [Languages](src/main/java/applet/Settings.kt) opens X’s language settings. The applet cannot reconstruct every selection. |
| 10/41 | Storage | Done |  |
| 10/42 | About and help | Partial | No applet update check. |
| 10/43 | Report a problem | Partial | [Share a text report](src/main/java/applet/OwnSettings.kt). Screen capture stays protected. |

## Flow inventory

### 1. Start and accounts

[Accounts](src/main/java/applet/Accounts.kt), [Account](src/main/java/applet/Account.kt)

| ID | Flow | Status | Scope or remaining step |
| --- | --- | --- | --- |
| 1.1 | Sign in for the first time | Done |  |
| 1.2 | Add another account | Done | Adding ends on X's page by design. |
| 1.3 | Switch account | Target | [Accounts](src/main/java/applet/Accounts.kt) opens the account chooser on X. The reader selects the account there. |
| 1.4 | Reorder accounts and set switching rules | Partial | Local order and removal work. Link routing and phone alerts are unavailable. |
| 1.5 | Remove an account from this phone | Target |  |
| 1.6 | Sign out, and sign in again | Guide | Check sign-out on X. No guaranteed confirmation step. |
| 1.7 | Unlock an account X has locked | Target | [Open the current account check](src/main/java/applet/App.kt) on X. X decides access. |

### 2. Home and timelines

[Home](src/main/java/applet/Home.kt), [Timelines](src/main/java/applet/Timelines.kt)

| ID | Flow | Status | Scope or remaining step |
| --- | --- | --- | --- |
| 2.1 | Read and move between timelines | Done |  |
| 2.2 | Change the order of Following | Done |  |
| 2.3 | Pin a topic or list to Home | Guide | Find the pin control on Home. |
| 2.4 | Reorder or unpin timelines | Guide | Local order is available. Change site pins on Home. |
| 2.5 | Snooze topics | Partial | Match typed terms and loaded trends by words. No topic ID per post. |
| 2.6 | Vote in a poll | Target |  |
| 2.7 | Follow suggested people | Partial | Public accounts only. Verify the [person and button](src/page/areas/follow.ts) on a suggestion. |
| 2.8 | See a sensitive photo or the original language | Done |  |

### 3. Acting on a post

[PostActions](src/main/java/applet/PostActions.kt), [PostMenu](src/main/java/applet/PostMenu.kt)

| ID | Flow | Status | Scope or remaining step |
| --- | --- | --- | --- |
| 3.1 | Like or unlike a post | Done | [Guarded press](src/page/commands.ts), shared pending state and recovery. Verify both directions on the live site. |
| 3.2 | Repost | Partial | [Guarded menu](src/page/areas/repost.ts) and shared pending state. Confirm the menu and original post ID on X. |
| 3.3 | Undo a repost | Partial | Use the success message or menu. Verify X returns the original post and clears the mark. |
| 3.4 | Send a post in Chat | Target | [Recipient review](src/main/java/applet/SendTo.kt) keeps selected chats until the reader removes them. Sending stays on X. |
| 3.5 | Copy a link or share outside the applet | Done |  |
| 3.6 | Say you're not interested | Target |  |
| 3.7 | Follow the author from a post | Partial | The action can check the profile without leaving the post. Verify return position and result. |
| 3.8 | Mute an account | Target |  |
| 3.9 | Block an account | Target |  |
| 3.10 | Report a post, ad or account | Target | [Open the post](src/main/java/applet/PostMenu.kt) or [profile](src/main/java/applet/People.kt). Choose the reason and submit on X. |
| 3.11 | Put someone on lists | Guide | Choose memberships on X. |

### 4. Reading a post

[PostScreen](src/main/java/applet/PostScreen.kt), [Engagements](src/main/java/applet/Engagements.kt)

| ID | Flow | Status | Scope or remaining step |
| --- | --- | --- | --- |
| 4.1 | Open a post and read the replies | Done |  |
| 4.2 | Read a thread | Done | The row for more of the thread appears only when X sends one. |
| 4.3 | Reply in place | Target |  |
| 4.4 | See who quoted or reposted | Done | Recent quotes use X's search. Verify live. |
| 4.5 | Read hidden replies | Done |  |
| 4.6 | Ask Grok about a post | Target | [Open the post](src/main/java/applet/Routes.kt) and use its Grok control on X. |
| 4.7 | Rate a community note | Target | [Rate this note](src/main/java/applet/NoteScreen.kt) opens the note on X. |

### 5. Your own posts

[PostMenu](src/main/java/applet/PostMenu.kt)

| ID | Flow | Status | Scope or remaining step |
| --- | --- | --- | --- |
| 5.1 | Edit a post | Target | [Edit](src/main/java/applet/PostMenu.kt) opens the post when its edit window allows. Finish in X’s editor. |
| 5.2 | Pin a post to your profile | Target |  |
| 5.3 | Change who can reply after posting | Target |  |
| 5.4 | See how a post is doing | Target | [Open the post’s analytics](src/main/java/applet/PostMenu.kt) on X when eligible. |
| 5.5 | Hide a reply, or act on the person | Target |  |
| 5.6 | Delete a post | Target |  |

### 6. Photos, video, links and articles

[Viewer](src/main/java/applet/Viewer.kt), [Player](src/main/java/applet/Player.kt), [ReadingPreferences](src/main/java/applet/ReadingPreferences.kt), [Article](src/main/java/applet/Article.kt)

| ID | Flow | Status | Scope or remaining step |
| --- | --- | --- | --- |
| 6.1 | Look at photos | Done |  |
| 6.2 | Save or reuse a photo | Partial | [Share or save eligible media](src/main/java/applet/PhotoShare.kt). Image search is missing. |
| 6.3 | Watch a video | Done |  |
| 6.4 | Open a link and keep the post | Partial | [Supported X destinations](src/main/java/applet/Routes.kt) open here. Other [links](src/main/java/applet/ReadingPreferences.kt) can show a public post excerpt. No draggable discussion. Check links with encoded words and Back to the same row. |
| 6.5 | Use a page's options | Blocked | Only the platform panel's controls are available. |
| 6.6 | Read an article | Done |  |

### 7. Writing a post

[Composer](src/main/java/applet/Composer.kt), [Draft](src/main/java/applet/Draft.kt), [Sending](src/main/java/applet/Sending.kt)

| ID | Flow | Status | Scope or remaining step |
| --- | --- | --- | --- |
| 7.1 | Write and send a post | Partial | Compose and review locally. Only the person can press Post on X. |
| 7.2 | Mention someone or add a topic | Done | Asks X for a name or topic only when pressed. Verify live. |
| 7.3 | Post from another account | Blocked | Cannot post from another account without switching. |
| 7.4 | Add photos or video | Target |  |
| 7.5 | Add a GIF | Target |  |
| 7.6 | Add a poll | Partial | Check a saved poll, its duration and removal. The person adds the poll on X. |
| 7.7 | Write a thread | Target |  |
| 7.8 | Quote a post | Target |  |
| 7.9 | Reply on a full page | Partial | Draft and read reply rules here. X can withhold poll options and handles submission. |
| 7.10 | Add a place, a label or Grok's help | Guide | [More options](src/main/java/applet/ComposerPage.kt) opens X’s composer or Grok. Find the setting or finish writing there. |
| 7.11 | Schedule a post | Partial | Keep the intended time and zone in a draft. Confirm on X, then check Scheduled and the profile in the applet. |
| 7.12 | Change a scheduled post | Guide | Check the entry in the scheduled list. |
| 7.13 | Leave the composer and keep a draft | Done | Leaves only after the phone has stored the draft. |
| 7.14 | Open or delete drafts | Done |  |

### 8. Explore and search

[Search](src/main/java/applet/Search.kt), [Explore](src/main/java/applet/Explore.kt), [Filters](src/main/java/applet/Filters.kt)

| ID | Flow | Status | Scope or remaining step |
| --- | --- | --- | --- |
| 8.1 | Browse what's happening | Done |  |
| 8.2 | Tune a trend | Guide | Find the trend and open its menu. |
| 8.3 | Search X | Done | Check spelling suggestions when X supplies them. |
| 8.4 | Filter results | Done | Finds polls with words, pictures or video. Verify live. |
| 8.5 | Save or share a search | Done |  |
| 8.6 | Clear recent searches | Done |  |
| 8.7 | Search one person's posts | Done |  |
| 8.8 | Find people to follow | Partial | Public follows use the same controls as profiles. Requests stay on X. |

### 9. Alerts

[Notifications](src/main/java/applet/Notifications.kt)

| ID | Flow | Status | Scope or remaining step |
| --- | --- | --- | --- |
| 9.1 | Read notifications | Done |  |
| 9.2 | See fewer of one kind | Done | On this phone only. |
| 9.3 | Allow alerts on the phone | Blocked | The applet cannot deliver alerts to the phone. |

### 10. Chat and calls

[Chat](src/main/java/applet/Chat.kt), [Conversation](src/main/java/applet/Conversation.kt), [ChatInfo](src/main/java/applet/ChatInfo.kt)

| ID | Flow | Status | Scope or remaining step |
| --- | --- | --- | --- |
| 10.1 | Unlock chat | Guide | [Open Chat on X](src/main/java/applet/Chat.kt) to complete setup or enter the passcode. |
| 10.2 | Filter and tidy the inbox | Guide | Filter locally. Manage rows on X. |
| 10.3 | Delete a chat | Guide | Find the chat in the inbox before deletion. |
| 10.4 | Search chats | Partial | [Open a matching message](src/main/java/applet/ChatPeople.kt) in a loaded chat. [Shared files and video results](src/main/java/applet/ChatSearch.kt) lead to the original message. Check a deleted message, a locked chat, Back during photo loading and paging with a private fixture. Search older history on X. |
| 10.5 | Answer a message request | Target | [Accept or Delete](src/main/java/applet/Conversation.kt) opens the requested chat for confirmation on X. |
| 10.6 | Start a chat | Partial | [Search recipients](src/main/java/applet/ChatPeople.kt) and open a chat. X decides who can receive messages. |
| 10.7 | Make a group | Guide | [Create a group](src/main/java/applet/ChatPeople.kt) opens Chat. Follow the steps on X. |
| 10.8 | Send a message | Target | [Check the conversation and visible field](src/main/java/applet/ChatActions.kt) before copying. Verify live unlocked Chat. |
| 10.9 | Send a voice message | Guide | [Open the chat in a browser](src/main/java/applet/Conversation.kt). Recording depends on browser and account support. |
| 10.10 | React to, reply to or manage a message | Target | Find the message in the requested conversation. |
| 10.11 | Delete a message | Target | Find the message in the requested conversation. |
| 10.12 | Change a chat's settings | Target |  |
| 10.13 | See what was shared in a chat | Done | Older batches load. Verify the earliest boundary. |
| 10.14 | Manage a group | Target | [Open conversation details](src/main/java/applet/ChatInfo.kt) on X and choose the setting there. |
| 10.15 | Make a call | Blocked | Calls need external browser support. |

### 11. Profiles

[Profile](src/main/java/applet/Profile.kt), [ProfileMenu](src/main/java/applet/ProfileMenu.kt), [ProfileCode](src/main/java/applet/ProfileCode.kt)

| ID | Flow | Status | Scope or remaining step |
| --- | --- | --- | --- |
| 11.1 | Follow someone | Partial | Match a public account by ID. Check a confirmed follow and an uncertain response. |
| 11.2 | Unfollow someone | Partial | Confirm before input. Check the same profile, response and refreshed state. |
| 11.3 | Get alerts for one account | Target | [Open the profile](src/main/java/applet/People.kt) and choose alerts using the bell on X. |
| 11.4 | Look at a blocked account, or unblock it | Target |  |
| 11.5 | Edit your profile | Target |  |
| 11.6 | Share a profile or its QR code | Partial | Share the link or code. [Import an original PNG](src/main/java/applet/ProfileScan.kt) and review its handle. Other image formats and camera scanning are unavailable. |
| 11.7 | See followers and following | Done |  |
| 11.8 | Look back at liked posts | Done |  |

### 12. Lists

[Lists](src/main/java/applet/Lists.kt), [ListScreen](src/main/java/applet/ListScreen.kt)

| ID | Flow | Status | Scope or remaining step |
| --- | --- | --- | --- |
| 12.1 | Make a list | Target |  |
| 12.2 | Find and follow a list | Target |  |
| 12.3 | Pin a list to Home | Guide | Find the list and its pin in X's Lists page. |
| 12.4 | Change who is on a list | Target |  |
| 12.5 | Edit or delete a list | Target |  |

### 13. Communities and Spaces

[Communities](src/main/java/applet/Communities.kt), [CommunityScreen](src/main/java/applet/CommunityScreen.kt), [Spaces](src/main/java/applet/Spaces.kt)

| ID | Flow | Status | Scope or remaining step |
| --- | --- | --- | --- |
| 13.1 | Find a community | Done | Join opens x.com. |
| 13.2 | Join a community | Target |  |
| 13.3 | Post in a community | Partial | [Start a draft in the community](src/main/java/applet/CommunityScreen.kt) or select it in the composer. Check membership and publish on X. |
| 13.4 | Leave, pin or share a community | Target | Share locally. Use X for membership and pins. |
| 13.5 | Listen to a Space | Target | [Open the room](src/main/java/applet/Spaces.kt) on X. Playback depends on website support. |
| 13.6 | Start a Space | Target | [Start a Space](src/main/java/applet/Spaces.kt) opens X’s hosting page. X decides eligibility. |

### 14. Grok, Creator Studio and Premium

[Grok](src/main/java/applet/Grok.kt)

| ID | Flow | Status | Scope or remaining step |
| --- | --- | --- | --- |
| 14.1 | Ask Grok | Target | [Write a question](src/main/java/applet/Grok.kt), then paste, send and read the answer on X. |
| 14.2 | Return to a past chat | Guide | [Open Grok](src/main/java/applet/Grok.kt) and find chat history on X. |

### 15. Saved and categories

[SavedScreen](src/main/java/applet/SavedScreen.kt), [Categories](src/main/java/applet/Categories.kt), [BringOver](src/main/java/applet/BringOver.kt), [SavedFiles](src/main/java/applet/SavedFiles.kt)

| ID | Flow | Status | Scope or remaining step |
| --- | --- | --- | --- |
| 15.1 | Save a post | Done |  |
| 15.2 | Save to categories | Done |  |
| 15.3 | Make a category while saving | Done |  |
| 15.4 | Open and browse the library | Done |  |
| 15.5 | Make a category in the library | Done |  |
| 15.6 | Rename or recolour a category | Done |  |
| 15.7 | Reorder categories | Done |  |
| 15.8 | Move everything to another category | Partial | [Undo](src/main/java/applet/Filing.kt) preserves the original overlap and tracks partial batches. Verify interruption on a device. A restart can lose the Undo offer. |
| 15.9 | Delete a category | Done |  |
| 15.10 | Change one saved post | Done |  |
| 15.11 | Remove a post from saved | Done |  |
| 15.12 | Work on several posts at once | Partial | [Bulk swaps](src/main/java/applet/Filing.kt) report confirmed and uncertain batches separately. Undo requires the matching revision. Large removals still need manual review after interruption. |
| 15.13 | Open a saved post that X no longer has | Done |  |
| 15.14 | Search saved posts | Done |  |
| 15.15 | Bring over X bookmarks | Done |  |
| 15.16 | Save a copy as a file | Done | Restore JSON only. HTML and CSV are for reading. |
| 15.17 | Delete everything saved | Done |  |

### 16. Settings

[Settings](src/main/java/applet/Settings.kt), [OwnSettings](src/main/java/applet/OwnSettings.kt), [SiteSettings](src/main/java/applet/SiteSettings.kt)

| ID | Flow | Status | Scope or remaining step |
| --- | --- | --- | --- |
| 16.1 | Find and change a setting | Target |  |
| 16.2 | Change your username | Target | [Username](src/main/java/applet/Settings.kt) opens the username page. X checks availability and saves changes. |
| 16.3 | Protect your posts | Guide | Find the switch on the audience page. |
| 16.4 | Mute a word | Target |  |
| 16.5 | Unmute or unblock someone | Target |  |
| 16.6 | Take back contacts sent to X | Target |  |
| 16.7 | Free up space | Partial | [Clear pictures and inspect draft counts](src/main/java/applet/OwnSettings.kt). No independent Chat cache or reset. |
| 16.8 | Report a problem with the applet | Partial | [Share a text report](src/main/java/applet/OwnSettings.kt). Screen capture stays protected. |
