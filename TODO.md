# X tasks

Match each section to the [product specification](SPEC.md). A checkmark covers the named implementation, host test or observation only. Where a task says the app opens X, the check covers the link or action in the source. Account eligibility and available controls still need live verification.

Use controlled fixtures for changes to posts, accounts, messages and saved data. [Earlier site observations](docs/site.md) describe one browser session.

## 1. Identity

- [x] ✅ [Account](src/main/java/applet/Account.kt) handles sign-in through X, waits for identity proof and cancels the previous account's work on a switch. The composer and chat display the posting or sending handle.
- [x] ✅ Holding the avatar or opening Settings leads to [Accounts](src/main/java/applet/Accounts.kt). Switch, add and reconnect open X. Local account order has Undo and reset.
- [x] ✅ [Page fixtures](src/test/page/accounts.test.mjs) reject ambiguous handles and withdraw choices on proof loss or leaving the switcher. [Order tests](src/test/java/applet/PhoneOrderTest.kt) cover duplicate, missing and new entries.
- [ ] Decide which account opens incoming links and alerts. Define what sign-out retains and how removing an account from this phone differs. Provide a removal path with a clear description of what it clears.
- [ ] Verify first sign-in, verification and locked account recovery on X. Add, reorder, restart, undo, reset, switch, sign out and reconnect with test accounts. Check that private timelines, messages, drafts, folders and settings never cross accounts.

## 2. Home

- [x] ✅ [Home](src/main/java/applet/Home.kt) supports swiping between For you, Following and pinned timelines with separate scroll positions. New posts wait behind a button. Undo refresh restores the previous order and place.
- [x] ✅ [Timeline search](src/main/java/applet/TimelineSearch.kt) searches loaded posts and offers a wider X search. [Manage timelines](src/main/java/applet/Timelines.kt) supports pins for the topics, Lists and Communities X offers. Local tab order has Undo and reset.
- [x] ✅ Tapping Following again offers X's order, Latest and Trending. Trending ranks loaded groups by engagement. Tapping For you again offers seven-day word and hashtag snoozes. Both changes have Undo. [Host tests](src/test/java/applet/HomeOptionsTest.kt) cover grouping, literal matches and expiry.
- [x] ✅ [Post rows](src/main/java/applet/PostRow.kt) and [cards](src/main/java/applet/Cards.kt) show pins, reposts, replies, quotes, ads, verification, links, articles, galleries, GIFs, video, sensitive covers, descriptions, supplied translations and original text. Polls show choices, voting, time left and results. Community notes show context.
- [x] ✅ Find people opens follow suggestions. [Saved Home](src/main/java/applet/SavedHome.kt) limits the encrypted startup preview to eligible public rows among the first 20, for less than a day.
- [x] ✅ [Home](src/main/java/applet/Feeds.kt) shows “You’re caught up” only when X explicitly ends the bottom of the current list and there are no pending, failed or waiting pages. [Page tests](src/test/page/post.test.mjs) distinguish a repeated cursor from an explicit end.
- [ ] Reach the end of For you and Following on a phone. Confirm which responses X supplies and check the marker after refresh, an error and Undo.
- [ ] Verify swipes, tab positions, search, pins, unpinning on X and local reordering after restart. Check sorting and snoozes across paging, refresh, expiry, autoplay and account changes.
- [ ] Verify suggestions, sensitive media, translations, poll votes and fresh content on a slow connection. See the [startup and refresh cases](#home-timeline).

## 3. Post actions

- [x] ✅ The [action handler](src/main/java/applet/Actions.kt) updates like and repost counts locally, checks the website state and reports failed or uncertain changes. Confirmed repost changes offer Undo.
- [x] ✅ [Post options](src/main/java/applet/PostMenu.kt) include quote, copy link, Send via Chat, follow or unfollow, List membership, mute, block and Home recommendation feedback. The share button opens Android sharing. Undo is available for account and conversation mutes and Not interested.
- [x] ✅ Reports for posts, ads and people and requests for a Community Note continue on X.
- [ ] Verify likes and unlikes, repeated taps, refusal, count rollback, repost reversal after confirmation, recommendation feedback and mutes. Check the author, List, Chat recipient, shared link and report targets before acting.

## 4. Reading conversations

- [x] ✅ [Post detail](src/main/java/applet/PostScreen.kt) shows the focal post, date, supplied views and interaction counts with ancestors and replies. It offers relevant, recent and most-liked order, nested reply expansion and an [inline reply](src/main/java/applet/ReplyBox.kt) with a restricted state.
- [x] ✅ [Activity](src/main/java/applet/Engagements.kt) opens quotes, reposts and hidden replies. Note ratings open X. [Explain this post](src/main/java/applet/Routes.kt) warns about reliability before opening Grok on X.
- [ ] Verify long-press access to post activity and participant lists. Check a long thread with missing parents, restricted replies, inline and full-page replies and hidden replies. Compare totals with X and check the note and Grok destinations.

## 5. Author controls

- [x] ✅ [Edit fixtures](src/test/page/post.test.mjs) check explicit eligibility, remaining edits, a deadline and distinct history IDs. The [post menu](src/main/java/applet/PostMenu.kt) checks the owner and deadline again before Edit on X. Edited posts link to history.
- [x] ✅ [Author actions](src/main/java/applet/PostActions.kt) confirm profile pin, unpin and delete, change who can reply and restore a post after failed deletion. Highlight and analytics open X.
- [ ] Add author controls for hiding and restoring replies. Viewing hidden replies and dismissing a Home recommendation do not moderate a reply.
- [ ] Provide posting and editing paths for ad and AI disclosures. Define the return after editing labels.
- [x] ✅ The [post model](src/main/java/applet/PostModel.kt) carries X’s AI media disclosure into post rows, post detail, quotes and eligible Home previews. Page tests keep a quoted disclosure separate from the outer post.
- [ ] Compare disclosed and undisclosed posts and quotes with X on a phone, including a sensitive photo before and after reveal.
- [ ] Confirm X's promotion destination and add an explicit handoff. Check whether analytics shows views, interactions, opens, profile visits, follows and replies, including delayed counts.
- [ ] Verify eligible and expired edit windows, history, actual menu text, conflicting edits, pin replacement and reversal, reply audience changes and confirmed deletion on disposable posts.

## 6. Media and articles

- [x] ✅ The [viewer](src/main/java/applet/Viewer.kt) supports paging, pinch and double-tap zoom, drag to dismiss, position indicators, post actions and alt text. Eligible public post photos offer full resolution, copy and share. Saving to the gallery also requires Android 10 or later.
- [x] ✅ [Photo tests](src/test/java/applet/PhotoTest.kt) check original image paths and byte limits. Page fixtures keep download restrictions with the relevant photo.
- [x] ✅ The [player](src/main/java/applet/Player.kt) offers playback, seeking, sound, speed, available quality levels and full screen. The app keeps the playback position in memory when leaving a video.
- [x] ✅ [Link preferences](src/main/java/applet/ReadingPreferences.kt) can attach a public, non-sensitive source excerpt to a link card. The shared WebView sheet shortens the header on scroll and offers return, share, copy, an external browser and Reader on eligible pages.
- [x] ✅ [Articles](src/main/java/applet/Article.kt) show the author, date and available reading time. The byline opens the profile. Unsupported blocks can open on X.
- [x] ✅ The article header offers the shared Follow action for a different author when X supplies the relationship and privacy fields and neither account blocks the other. A current follow or pending request hides the control.
- [ ] Check which public and protected article authors provide all fields. Verify Follow, a request, a refused change and account switching with fixtures on a phone.
- [ ] Add image search with an explicit destination that respects photo restrictions. Offer captions when a video provides a supported track.
- [ ] Verify the selected photo, controls, copy and share, refused downloads, expired recipient grants and absence of export actions on private post photos. Check autoplay, quality changes and return from full screen.
- [ ] Verify scroll and pull gestures on linked pages, including return to discussion when opened from a timeline. Check Reader, page actions, failed links and long articles.

## 7. Composition and drafts

- [x] ✅ The [composer](src/main/java/applet/Composer.kt) supports posts, full-page replies, quotes, threads, mention suggestions, reply permissions and scheduling. It marks text above the weighted limit of 280 and limits input to 4,000 UTF-16 units per field.
- [x] ✅ Pick photos or video, attach a GIF, tag people and add descriptions up to 1,000 code points. Reorder pending files and movable posts before Attach. Uploaded media and GIFs keep their positions.
- [x] ✅ The [still editor](src/main/java/applet/PhotoEditor.kt) crops and adjusts position and exposure on a preview. Reset selects the original. [Host tests](src/test/java/applet/PhotoEditorTest.kt) cover bounds, reset and ordering around uploaded media.
- [x] ✅ [Polls](src/main/java/applet/Draft.kt) start with two choices and allow four. Choices must be nonblank and at most 25 code points. Duration is five minutes to seven days. Custom times use quarter-hour confirmation. [Host](src/test/java/applet/SearchAndPollTest.kt) and [page](src/test/page/writing.test.mjs) fixtures cover boundaries, changed choices, expired confirmation and a replaced composer.
- [x] ✅ [Sending](src/main/java/applet/Sending.kt) requires a local draft before submission and keeps uncertain or partly sent threads for review. [Drafts and scheduled posts](src/main/java/applet/UnsentScreen.kt) support reopening, changing and deleting. Complex website drafts open on X.
- [x] ✅ Typing `#` in the full composer offers up to eight matching hashtags from eligible public posts in the first 100 loaded For you rows. [Composer tests](src/test/java/applet/ComposerTest.kt) cover duplicate tags, cursor position and keeping the original text after an oversized paste or completion.
- [x] ✅ The full composer and [expanded quick reply](src/main/java/applet/ReplyBox.kt) show the posting handle and warn when an edit exceeds 4,000 UTF-16 units. [Drafts](src/main/java/applet/Draft.kt) identify a Community reply by the source post's Community ID. Public and protected labels require the account's privacy flag. New Community posts still open on X.
- [x] ✅ [Page fixtures](src/test/page/writing.test.mjs) verify that switching accounts clears the prior privacy flag and that an unexpected Community blocks submission. The [adapter](src/page/areas/writing.ts) reports a duplicate only for a matching refusal with no result, no confirmed posts and code 187 on every error. In the fixtures, the adapter ignored stale responses and treated mixed codes as a general refusal.
- [ ] On a phone, check the handle and audience after switching accounts and when privacy is unknown. Check Community replies, hashtag and mention selection, and recovery after a long paste in both fields. Use controlled responses to compare duplicate, rejected, partial and uncertain sends.
- [ ] Provide location, sensitive media and optional Grok assistance. See [author controls](#5-author-controls) for disclosures.
- [ ] Verify weighted length warnings, quotes, thread order, scheduling changes, interrupted sends, draft recovery and deletion. Reconcile uncertain results before another send.
- [ ] Verify crop and exposure on an uploaded still, preview limits, Reset, tags, video, GIFs, five-minute attachment expiry, dismissal and partial transfer. Check description reminders, Describe, dismissal and posting without a description across accounts and restarts.
- [ ] Verify both poll duration boundaries against X, including the displayed end time and emoji lengths.

## 8. Explore and search

- [x] ✅ [Explore](src/main/java/applet/Explore.kt) includes personalized stories, trends, News and Sports. Stories have Top and Latest results. Trend options and Explore settings open X.
- [x] ✅ [Search](src/main/java/applet/Search.kt) combines recent and saved queries, clearing, suggestions, direct handles, profile search and sharing. Results include Top, Latest, People, Media and Lists.
- [x] ✅ [Filters](src/main/java/applet/Filters.kt) build queries for relationships, place, media, words, phrases, exclusions, hashtags, authors, mentions, dates, language, replies and minimum engagement. Host fixtures cover query encoding and reopening searches with place and threshold fields.
- [x] ✅ For events without a promotion, the [event reader](src/page/areas/discover.ts) checks for a score, then a start label or timestamp on the same card. [Page fixtures](src/test/page/discovery.test.mjs) cover a draw, missing fields and a replacement that removes the old score without changing the next event.
- [ ] Compare Sports cards with X on a phone before and during an event. Verify the field names, time zone and a score change after refresh. Confirm where X exposes topic, place, sports and summary preferences.
- [ ] Verify stories, trend tuning, suggestions, finding people, all result types and active filter totals after edit and reset. Check saved searches across restart, sharing, clearing recents and account changes.

## 9. Alerts

- [x] ✅ The [Alerts screen](src/main/java/applet/Notifications.kt) shows grouped activity, unread marks and source links. The navigation bar shows supplied counts. All and Mentions come from X. Verified filters loaded activity by the actors X supplies.
- [x] ✅ Local collapse and Undo cover likes, reposts, new followers, recommendations and milestones. Security alerts stay outside that list. Notification settings open X.
- [x] ✅ [Page fixtures](src/test/page/notifications.test.mjs) cover a verified actor beyond the eight displayed faces and independent unread boundaries. Host tests exclude unknown badges.
- [ ] Add an explicit phone notification opt-in, permission request and delivery path with account routing. The X settings link alone cannot deliver Android notifications.
- [ ] Compare all three views, counts, summaries, retry, paging, omitted actors and opening the source. Check collapse and Undo with security alerts present.

## 10. Chat and calls

- [x] ✅ [Chat](src/main/java/applet/Chat.kt) leaves passcode setup and unlock on X. The inbox supports All, Unread, Direct and Groups, search, read and unread changes, pins, confirmed deletion and request review. Answering requests and creating groups continue on X.
- [x] ✅ [Conversations](src/main/java/applet/Conversation.kt) show X's supplied status line on the latest message or an edit. They support text, photos, video, GIFs, reactions, quoted replies, editing, copy, forwarding text and Delete for me. The voice message option opens X. Holding a message opens its actions.
- [x] ✅ [Search within a chat](src/main/java/applet/ChatSearch.kt) filters loaded text, media, links and posts, and other attachments. It can load older messages and open a result in context.
- [x] ✅ [Host tests](src/test/java/applet/ChatNavigationTest.kt) cover existing conversation paths, rejected malformed destinations, appending forwarded text to a draft, edited and deleted messages, attachment filters and returning to a message by key.
- [x] ✅ [Conversation info](src/main/java/applet/ChatInfo.kt) uses mute and screenshot switches supplied by X. Archive, safety number and disappearing messages open X's info page. Calls on X opens the conversation to check availability.
- [x] ✅ Holding a message opens [details and selection](src/main/java/applet/MessageSelection.kt). Details show available sender, time, type, status line and attachment count. Copy uses the selected text in conversation order and marks the clipboard content as sensitive.
- [ ] Verify multi-selection, Back, long text, attachments, clipboard previews, edits, deletion and lost account proof on a phone. Check the details against X, including a message with no status.
- [ ] Support message pins where X permits them. The current pin controls apply to whole conversations.
- [ ] Show encryption and receipt status only when X provides evidence for that conversation.
- [x] ✅ The composer’s plus menu offers [Save text draft](src/main/java/applet/ChatDraft.kt) for a verified, unlocked conversation. One encrypted copy per account and chat can be restored for 24 hours. The reader chooses whether to save, replace, restore or discard it. Restore requires an empty composer and never sends. The copy excludes attachments, quotes and message metadata.
- [x] ✅ [Draft fixtures](src/test/java/applet/ChatDraftTest.kt) check text recovery with a temporary JVM key, account and conversation isolation, expiry, size limits, confirmation after a reload and refusal to replace a draft or retry an uncertain send. A failed text message can return to the composer through Write again.
- [ ] Test Android Keystore and file recovery across a process stop, interrupted save, expiry, confirmation, conversation deletion, lock, sign-out and account change. Unsaved edits, attachment handles and pending bubbles remain in memory. Decide whether to offer automatic recovery before retaining more private text.
- [ ] Identify supported destinations for group membership, adding people, roles, background and blocking. Establish where X exposes call history and voice or video callbacks before offering those actions.
- [ ] Verify long-press options, locked and unlocked inboxes, direct and group destinations, requests, search, read states, mute, pins and removal. Check older results, return position, forwarding a link into an existing draft and message edits or deletion. Exercise attachments, voice and calls only where X supports them.

## 11. Profiles

- [x] ✅ [Profiles](src/main/java/applet/Profile.kt) show Posts, Replies, Reposts and Media. They distinguish protected, blocked, blocked-by, missing and suspended states. [Connections](src/main/java/applet/Circles.kt) include affiliates when X returns that tab.
- [x] ✅ [Profile options](src/main/java/applet/ProfileMenu.kt) include account details, Lists, follow controls, mute, block, reporting, sharing and a QR code. My likes and Edit profile appear for the owner. Alerts and repost preferences open the followed account on X.
- [x] ✅ [Edit profile](src/main/java/applet/EditProfile.kt) covers name, bio, location, website and photos. Birth date opens X. [Host fixtures](src/test/java/applet/ProfileCodeTest.kt) compare generated QR grids for three profile links.
- [x] ✅ [Share QR image](src/main/java/applet/PhotoShare.kt) exports a temporary PNG through a read-only Android content URI. A host test compares the pixels and white border with the displayed grid.
- [ ] Share a QR image into a test receiver, scan it, cancel sharing and check expiry and account changes on a phone.
- [x] ✅ The [profile header](src/main/java/applet/Profile.kt) offers Highlights on X only for a visible tab on that profile. It rechecks the link on tap. [Page fixtures](src/test/page/discovery.test.mjs) reject another profile's link, a hidden tab, a changed page and other origins.
- [ ] On a phone, open Highlights on an eligible profile and return to the same tab and scroll position. Check that the link disappears when X withdraws the tab or the account changes.
- [ ] Verify protected and mutually restricted accounts, follow requests, unfollowing, alerts, disabling reposts, affiliate visibility, follower lists, account details and profile edits. Open My likes and return. Scan the QR code in each theme and check the exact profile link.

## 12. Lists

- [x] ✅ The [Lists screen](src/main/java/applet/Lists.kt) includes discovery, follow, unfollow, Home pins and membership changes. [List forms](src/main/java/applet/ListForm.kt) support creation, privacy, cover, metadata and confirmed deletion for owned Lists.
- [x] ✅ The [adapter](src/page/areas/lists.ts) flags explicit public visibility. [List detail](src/main/java/applet/ListScreen.kt) requires that flag for Share and Copy link and shows members and followers.
- [ ] Verify public and private creation, discovery, follow, pinning, adding and removing members, edits and deletion. Confirm private and unknown visibility never offer link sharing.

## 13. Communities and Spaces

- [x] ✅ The [Communities screen](src/main/java/applet/Communities.kt) supports discovery and search. [Community detail](src/main/java/applet/CommunityScreen.kt) offers Top, Latest, Media, About, rules, members, moderators, joining, leaving, pins and sharing. Requests for moderator approval, posting, invitations, notifications and reports continue on X.
- [x] ✅ [Spaces in the menu](src/main/java/applet/Drawer.kt) opens Latest search results for Spaces. Links can continue on X.
- [ ] Add a way to distinguish live and planned Spaces and reach hosting where X offers it. Search results alone do not establish a schedule or participant roles.
- [ ] Verify membership counts across joining, approval and leaving, community search, pinning, posting, sharing and notification changes. Check live links, listening and host, speaker and listener roles on X.

## 14. Grok and paid tools

- [x] ✅ The [Grok tab](src/main/java/applet/App.kt) opens X. The [menu](src/main/java/applet/Drawer.kt) links to Premium, Creator Studio, Business and Ads. Their account and payment steps remain with the site.
- [ ] Verify suggestions, questions, attachments, conversation history, source counts, copy, regeneration, feedback and usage-limit explanations on X. Identify missing controls or unsupported accounts.
- [ ] Check that the intended creator metrics, earnings, uploads and plan pages are reachable without completing a purchase.

## 15. Local saves

### Copies, notes and folders

- [x] ✅ [Save](src/main/java/applet/BookmarkActions.kt) writes a local copy first. The [library](src/main/java/applet/Library.kt) stores author, time and link information with an excerpt of up to 3,200 bytes for public authors. It omits video. Bookmark on X is separate and sends no private note.
- [x] ✅ [Holding Save](src/main/java/applet/PostRow.kt) opens the folder picker. The post menu also opens it. [Save preferences](src/main/java/applet/SavePreferences.kt) offers a default folder, a prompt and an optional X bookmark shortcut. The normal save confirmation uses a [five-second timer](src/main/java/applet/Chrome.kt).
- [x] ✅ [Folders and note](src/main/java/applet/Folders.kt) supports creating a folder while saving, choosing multiple folders and editing one private note up to 1,000 code points. Longer notes use the local snapshot beyond the service's 280-character field. The app indexes the note for local search.
- [x] ✅ [Folder management](src/main/java/applet/FoldersScreen.kt) offers six colors, dragging between visible rows and Move up or down. The service rejects duplicate names ignoring case. The menu offers Rename, Move everything and Delete folder. Deleting a folder keeps its posts and notes.
- [x] ✅ [Saved and likes](src/main/java/applet/HistoryScreen.kt) separates local copies, On X and Likes. Browse All, No folder, named folders and Notes. Search locally and sort loaded copies by save time, post date, stored likes or author. A saved excerpt remains available without a live post.
- [x] ✅ The [row menu](src/main/java/applet/Shelves.kt) starts selection for up to 100 loaded copies. Add to a new or existing folder or remove membership. Undo targets just the confirmed changes. Removing copies requires separate confirmation. Single-copy removal offers Undo.
- [x] ✅ [Host tests](src/test/java/applet/LocalChoicesTest.kt) cover whole code points, mixed folder selections, reversing only new memberships and CSV escaping.
- [ ] Sort across the whole filtered library. Currently each newly loaded page can change the order of earlier results.
- [ ] Verify save feedback and opening the picker before it closes. Restart and check the filled icon, unavailable posts, default folder, account isolation and separate website action. Confirm a failed X bookmark leaves the local copy and note intact.
- [ ] Verify edits and searches across 280 and 1,000 code points, legacy notes and local query privacy. Check duplicate names, colors, drag and arrow order, rename, deletion and interrupted moves with overlapping folders. Retry a partial move and compare counts.
- [ ] Check all three tabs, paging and loaded sort order. Select 100 disposable copies, create a folder, undo mixed changes, introduce a revision conflict and confirm removal.

### Thread selection

- [x] ✅ [Thread review](src/main/java/applet/ThreadReview.kt) starts with the opened post selected. It follows eligible loaded public replies by the same author, stops at gaps or ambiguous branches and allows a folder choice. The selection does not promise a complete thread.
- [x] ✅ [Thread saves](src/main/java/applet/ThreadSaves.kt) keep an account-specific checkpoint of up to 100 posts within 32 KiB. Saved offers review or discard of the remainder. Existing copies can gain a folder without replacing their notes or changing X bookmarks.
- [x] ✅ [Synthetic cases](src/test/java/applet/ThreadSaveTest.kt) cover exclusions, missing links, branches, duplicates, proof loss and a failed checkpoint. Page fixtures reject malformed IDs, ads and recommended replies.
- [ ] Verify Save posts from this thread, a subset, creating a folder, stopping and reopening Saved after restart. Check account changes, existing notes and unchanged X bookmarks.

### Import, export and clearing

- [x] ✅ [Import](src/main/java/applet/BookmarkImport.kt) offers No folder or an existing folder. It pages through X bookmarks, counts new and duplicate items, leaves existing copies and notes untouched and keeps partial copies. Stop and Resume use the current screen's progress. The opt-in launch check offers review of the first page without importing.
- [x] ✅ [Export](src/main/java/applet/SavedFiles.kt) offers HTML, CSV and JSON through the system picker. Private notes default to off. [JSON restore](src/main/java/applet/Restore.kt) recreates missing folders by name and skips existing or pending items. The picker checks the owner on return.
- [x] ✅ Clear saved library describes the account's local copies, notes and folders, confirms permanent removal and checks for pending work and a changed revision. X bookmarks stay separate.
- [ ] Verify paging, duplicate counts, pause, resume, partial failure and opt-in launch checks. After leaving the screen, verify a fresh run skips existing copies.
- [ ] Verify each export with and without notes, restore twice and interrupt a partial file. Check missing notes, duplicate folders and owner changes. Test library clearing and conflicts only on disposable data.

## 16. Settings and help

- [x] ✅ [Settings](src/main/java/applet/Settings.kt) searches names, keywords and descriptions. Its main rows show the account handle, initial timeline, appearance and browser. About shows the app version and opens X, site help or Moksha diagnostics and problem reports.
- [x] ✅ Account information, password, security and access, archive download, deactivation and sign-out open X pages. Account information is the entry point for username, phone, email and country.
- [x] ✅ On the emulator, Moksha Settings opened while signed out. It showed WebView selected and explained the missing GeckoView companion. The default appearance was Moksha theme with Classic Light and Classic Dark available.
- [x] ✅ An earlier Samsung check showed Settings and sign-in on the welcome screen. The Dev update for X `10d2bf4` with the Moksha SDK at `b996e3f` matched the installed app's signature and opened Welcome while signed out.
- [x] ✅ On `10d2bf4`, the Samsung phone saved each [appearance choice](src/main/java/applet/Appearance.kt) in turn. The stored value matched Classic Dark, then Classic Light, then Moksha theme.
- [x] ✅ The Samsung phone accepted an in-place update to the signed Dev build of `fd12585`, version code 2. Welcome showed Sign in and Appearance while signed out. The check included no X account actions.
- [x] ✅ The Dev APK for `10d2bf4` included the shared license viewer. The package check for `fd12585` matched the bundled Reader script, trust asset, Zen Maru Gothic weights, IBM Plex Mono and both font licenses to their sources.
- [x] ✅ The 1170 × 2748 [Layoutlib samples](README.md) showed the welcome heading, saved notes and folder controls in the Moksha theme.
- [x] ✅ The [welcome screen](src/main/java/applet/Shell.kt) clips the Waves artwork above the heading. Appearance scrolls with the introduction and sign-in stays at the bottom. The [type styles](src/main/java/applet/Kit.kt) use Zen Maru Gothic for reading and IBM Plex Mono for labels.
- [ ] Open Licenses in Moksha Settings offline. Scroll to the end of each notice and compare it with the bundled text for [Zen Maru Gothic](src/main/assets/licenses/zenmarugothic-OFL.txt) and [IBM Plex Mono](src/main/assets/licenses/ibmplexmono-OFL.txt).
- [ ] Provide a verified app update destination. The browser companion update is separate.
- [ ] Check account labels, identity verification, linked sessions, delegated access, roles and parental controls on X. Add a discoverable route for any supported option missing from Settings.
- [ ] Verify settings search, changes to current values, Back, recovery from connection failure and browser switching with an already compatible companion. Check problem reporting without sharing private data.
- [ ] Check the signed-out Waves cover, sign-in and theme controls at narrow widths and large text sizes. Verify the floating action in every theme.
- [ ] Restart after selecting each of the three themes. Check that Welcome shows the saved selection and uses its colors before sign-in.

## Interaction and library details

[Post actions](#3-post-actions), [media](#6-media-and-articles), [composition](#7-composition-and-drafts) and [local saves](#15-local-saves) track their own controls and limits.

- [x] ✅ [The action journal](src/main/java/applet/Journal.kt) records submissions by owner. [Website evidence](src/page/evidence.ts) distinguishes acceptance from refusal. The app can roll back a rejected toggle or ask the reader to check X when the result is uncertain.
- [ ] Extend Undo to reversible settings, timeline pins, chat pins and individual folder or note edits that lack it. Recheck the owner and current value before reversal. Preserve confirmation for destructive actions.
- [ ] Verify rejected and stale changes show a useful explanation without undoing a later successful change. Check post actions after moving between photos.

## Privacy, notifications and device preferences

- [x] ✅ [Mute and block](src/main/java/applet/Muted.kt) lists accounts and muted words. Words show Home and notification scope, sender filter and expiry. Adding, editing and unmuting words continue on X.
- [x] ✅ Privacy links open X's audience and tagging, post, content, account region, contact and personalization pages. Settings also links to notifications, advanced filters, direct messages, Explore, Sports, Spaces, languages and data usage on X.
- [x] ✅ [Timeline and links](src/main/java/applet/ReadingPreferences.kt) stores Last timeline, For you or Following, the link destination and the source post switch by account. Link options are In this app, In browser and Ask every time. Image description reminders and reduced alerts are also account-specific.
- [x] ✅ [Appearance](src/main/java/applet/Appearance.kt) stores theme, text size, reduced motion and autoplay on this phone. Host tests cover first launch and legacy theme choices. [Accessibility](src/main/java/applet/Display.kt) links to X for more options.
- [ ] Show separate usage for media, local notes, drafts and website storage. Define what freeing space or resetting chat clears before offering either action.
- [ ] Verify protected posts and videos, photo tagging, sensitivity labels and display, location removal, region, blocked accounts, unblocking and muted terms by source, duration and destination.
- [ ] Check the X controls for email and phone discovery, uploading and removing contacts, ad personalization, partner sharing, link history and Grok training. Identify missing destinations.
- [ ] Verify push and email topics, frequency, sender and quality filters, message and call eligibility, read receipts, call address privacy, download networks and upload quality on X.
- [ ] Check tailored trends, Spaces visibility and schedules, contrast, sounds, languages and translation. Verify text size, motion and autoplay locally.
- [ ] Restart on each initial timeline. Test all three link choices, public card excerpts, sensitive cards without excerpts and switching accounts.

## Recovery and decisions

- [x] ✅ The [page adapter](src/page/network.ts) distinguishes rate limits, changed responses and failures. Screens include loading, empty, retry, unavailable post, sign-in and reconnect states. The [posting path](src/main/java/applet/Sending.kt) preserves local text on refusal or uncertainty.
- [ ] Distinguish offline, expired session, locked account and changed-site failures where the app still shows a generic retry. Check slow loads and vanished content against controlled responses.
- [ ] Verify consequential actions with controlled data, including late responses and changes to eligibility. Check whether pending work recovers after an account switch without resending.

## Remaining verification

- [ ] Open Settings and privacy, Accessibility, then Moksha Settings with TalkBack enabled. Check the spoken labels, focus order and focus after closing the dialog.
- [ ] With test data, start a diagnostic recording. Confirm the timer and Stop control stay visible across navigation, then stop and preview the report.
- [ ] Delete the test report and reopen the menu. Confirm the report actions disappear.

### Signed-out startup

Each sample covers one cold launch of a debuggable Dev build on the Samsung phone. Network conditions varied. These samples cannot establish a performance trend or measure when Sign in responds or Home first shows live posts.

- [x] ✅ In the earlier sample, Android reported first display at 2,082 ms and marked 31 of 35 frames as janky over 10 seconds.
- [x] ✅ On `fd12585`, Android reported first display at 2,199 ms and marked 12 of 14 frames as janky in the first 10 seconds.
- [ ] Repeat the same launch on the same phone under comparable network conditions. Separate the first launch after an update from later cold launches. Record the compilation and diagnostics settings, first display, time until sign-in responds and janky frames out of the total over 10 seconds. Measure first live Home content separately.

### Home timeline

- [ ] Restart with a saved timeline and a slow connection. Check the last posts and reading position before and after refresh.
- [ ] Switch test accounts and sign out. Confirm saved posts never appear under another account.
- [ ] Delay a refresh response and undo the refresh. Confirm a late response cannot replace the restored timeline.
- [ ] With test posts, check that a delayed like response preserves the correct heart and count. Delete a test post and confirm it disappears from every tab and stays gone after restart.

### Distribution

- [ ] When verifying Lite for distribution, repeat the menu and recording checks with the shared renderer.

### Host checks

- [x] ✅ An earlier strict TypeScript check covered the page adapter against the workspace SDK and ES2023 libraries.
- [x] ✅ At `fd12585`, the page adapter passed strict TypeScript checks against the workspace SDK. All 22 synthetic page tests and 48 JVM tests passed. The bookmark service passed 90 local checks.

### Interrupted actions

- [ ] Restart with a pending poll and more than 40 unrelated receipts on a fixture. Verify the uncertain vote remains visible until reconciled and cannot be sent twice.
- [ ] Leave a List form while its roster loads. Verify the late result cannot reopen the form or replace the current tab.
- [ ] Compare simultaneous matching chat photos from two controlled clients. If the sender cannot distinguish them, keep the outcome uncertain.
