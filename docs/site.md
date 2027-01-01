# What the applet can read and change on X

A signed-in mobile browser visit on 24 December 2026 established the original route inventory. The bookmark observation below came later. A route can redirect, show different controls or require eligibility. The [product guide](../SPEC.md) describes the current applet. The [checklist](../TODO.md) separates implemented screens, manual steps and unverified outcomes.

## Composer readiness

The [review visit](../src/main/java/applet/Sending.kt) waits for X to draw its field and identify the reply audience after confirming the address and target. These readiness checks read only. A single input still needs all checks in the [composer adapter](../src/page/areas/writing.ts). A failed check keeps the draft and explains which step X did not confirm. The manual route requires a separate tap to copy. On a Dev phone the plain reply form could not prove its audience. Copy and open X reached the matching post with an empty reply field. No reply was submitted.

## Profile QR images

[Scan one](../src/main/java/applet/ProfileScan.kt) reads one temporary Android image grant. It caps input at 1 MiB, checks PNG dimensions before decoding and accepts only the exact black and white export size. The [profile reader](../src/main/java/applet/ProfileCode.kt) checks the margin and every module against a new symbol for the decoded X profile. The picture stays local. The applet drops results after a change of account, proof or screen. Opening the handle requires a separate tap and can resolve to a new owner.

## Bookmark evidence

On **29 December 2026**, a read-only check of one ordinary post found a wrapper marked `data-engagement-action=bookmark` with one direct child button. The button had `aria-pressed=false` and a label with a count and the Bookmark action. The article's links identified one post. The signed-in identity indicators agreed. The button, wrapper and action group carried no post ID.

That sample did not establish the bookmarked state, the write request or response, removal, or the control layout on a quote or video. No press was made in that visit. **Offer to add on X too** only offers a separate button after a local save. A local save never submits a website change.

## Post toggles

The [control reader](../src/page/dom.ts) requires one visible outer article with an exact permalink and no conflicting post ID. The article must own a unique marked action button, directly or through its wrapper. The signed-in owner, action, post, button and pressed state must still agree immediately before input. Missing or conflicting evidence stops the press.

The [page commands](../src/page/commands.ts) match a fresh POST, the same post ID and an explicit result for the requested direction. The operation names come from the applet's website adapter. [Synthetic checks](../src/test/page/engagement.test.mjs) cover these shapes. A Dev phone check confirmed a Like in a separate read of Likes. Other directions and controls still need their own checks.

| Gesture | Operation | Required result |
| --- | --- | --- |
| Like | `FavoriteTweet` | `favorite_tweet` equals `Done` |
| Unlike | `UnfavoriteTweet` or `likeButtonControlUnfavoriteMutation` | `unfavorite_tweet` equals `Done` |
| Add to X bookmarks | `BookmarkAdd` or `CreateBookmark` | `tweet_bookmark_put` equals `Done` |
| Remove from X bookmarks | `BookmarkDelete` or `DeleteBookmark` | `tweet_bookmark_delete` equals `Done` |
| Repost | `CreateRetweet` | The new repost identifies the original post as its source. |
| Undo repost | `retweetButtonUnretweetMutation` or `DeleteRetweet` | The returned source identifies the original post. |

[Repost](../src/page/areas/repost.ts) first opens the marked button's own menu. A single visible menu must name that button, and its item must match the requested direction. A different button, account, document, expired choice or missing marker stops the action. Only the second command can submit it. The live menu and both write responses still need confirmation on an authorized account.

A missing response, a mismatched ID or a mixed error and result leaves the attempt unconfirmed. The applet keeps the receipt and never repeats it. A read of the current button can guide review but cannot identify the request that changed it.

## Public follows

The [follow adapter](../src/page/areas/follow.ts) checks the current handle holder, the person X drew the button for and the relationship in that model. A matching button on the current page avoids opening the profile. A missing button allows a profile lookup before input. Unfollow requires a native confirmation. If X asks again, the visible question must name the same person.

Only a fresh POST to the matching `friendships/create.json` or `friendships/destroy.json` operation can confirm the change. The request and response must name the same user ID and the response must give the requested following state. Protected accounts, pending requests and unclear buttons stay under user control. Live confirmation of both public operations is still due.

## Text drafts

A read-only control check found a visible dialog with one form-owned textarea on both new post and reply pages. Both target properties were present on the active form and the reply ID matched the requested parent. The reply can omit an author preview. New posts and quotes need a visible Everyone reply control. When X hides that control in a reply, the applet requires a single explicit Everyone marker inside the same form, its parent ID in the address and form, and an explicitly empty quote ID. The person checks the inherited audience before pressing Post. The post action is a button without a dedicated submit marker. It stays under human control.

[Review on X](../src/main/java/applet/Sending.kt) persists the draft and uncertainty before asking X to accept the text. The [page command](../src/page/areas/writing.ts) fills once, only into the same visible empty field, with the verified owner, path, audience and exact target. It rejects conflicting previews and requires the quote preview when quoting. [Fixture checks](../src/test/page/preparation.test.mjs) exercise all three draft types. A short-lived match of the exact field value authorizes a visit for review. It proves no publication. If proof fails, the applet keeps the draft and leaves the clipboard alone. The separate copy option requires another deliberate choice.

## What a website visit does

[The Kotlin switch](../src/main/java/applet/Effects.kt) permits guarded changes to likes, bookmarks, reposts and public follows. The [page module](../src/page/module.ts) checks the owner and [refuses](../src/page/effects.ts) automated posting.

[Website navigation](../src/main/java/applet/WebPage.kt) checks the page after redirects. A requested path can land elsewhere, lack the expected post or person, or belong to a different account. Instructions can fall back to finding an item manually. Check the identity and target before pressing anything. [Recipient and chat name search](../src/main/java/applet/ChatPeople.kt) accepts a result only for the current words and search attempt. X can refresh the suggestions separately after acknowledging the field. [Local message search](../src/main/java/applet/InboxSearch.kt) checks loaded chats against current inbox membership and hides requests. Account or chat changes invalidate the result. The [chat adapter](../src/page/areas/chat.ts) checks the active account, conversation address, displayed conversation and visible message field before copying a message. Even a direct conversation link leaves the reader to find a specific message. A copied message remains on the phone clipboard. Paste and send each message on X. A return can trigger another read. Counts and marks can still be stale. Opening a timeline, alert or chat can affect X's own read state. General search can request suggestions as words are typed.

The embedded browser has no SDK file chooser. Uploads need a capable external browser, which can be signed in differently. The Android file picker for local backups is independent.

## Reading routes

The [route definitions](../src/main/java/applet/Site.kt) and [page readers](../src/page/areas/) describe requests. A path here identifies a destination. It does not certify that a particular control appeared on a live visit.

| Area | Destination or source | What happens |
| --- | --- | --- |
| Home | `/home`, HomeTimeline and HomeLatestTimelineQuery | Read For you and Following. Latest and Trending reorder loaded Following rows locally. |
| Pins | Home tabs and requests for lists, topics and communities | Read attributed rows and keep a local display order. Change site pins on X. |
| Post | TweetDetail and the post page | Read replies, sort, expand branches and inspect hidden replies. X handles moderation. |
| Engagements | Post paths ending in `/quotes` or `/retweets` | Read quotes and reposts. Recent quotes use a latest search by quoted post ID. |
| Articles | Article blocks and separate post responses | Render supported blocks. Open X for content the reader cannot draw. |
| Explore | `/explore/tabs/for_you`, `trending`, `news`, `sports` and `/i/trending/<id>` | Read trends, stories and events. Trend feedback uses X. |
| Search | `/search` and SearchByRawQuery | Build a query here and read Top, Latest, People, Media or Lists. Recent and saved searches are local. |
| Alerts | `/notifications` and `/notifications/mentions` | Read All and Mentions. Derive Verified from available participants. Reduce kinds locally. |
| History | `/i/history` and `/i/history/likes` | Read bookmarks, bookmark search and likes. Import copies into Saved without modifying X. |
| Profiles | Profile, replies, reposts, media, About and relationship pages | Read available tabs, photos, header, followers, following and affiliates. Use X for Highlights and edits. |
| People | `/i/connect_people` | Browse suggestions and creators. Follow a public account where the control is verified. |
| Lists | Profile lists and `/i/lists/<id>` | Browse, search and inspect people. Create, edit, pin and change membership on X. |
| Communities | Profile communities, `/communities/explore` and `/i/communities/<id>` | Read discovery, tabs, rules and people. Draft a post for a chosen community. Join, publish and leave on X. |
| Spaces | Latest search for `filter:spaces` and `/i/spaces/<id>` | Discover some Spaces through posts. X handles listening and hosting. |

## Limits on returned data

- [Home attribution](../src/page/areas/feed.ts) uses the selected tab at request time. The first match can be a guess. Early responses can match by visible post IDs. Without a request time, a known mapping can still work, but the reader cannot reconstruct a new selection from timing. Two IDs claiming one tab or one ID claiming two tabs withdraw the affected rows. Revisiting or reselecting a withdrawn tab can trigger a full [Home reload](../src/main/java/applet/Home.kt) if the tab is still active and empty. Reloading clears the in-page mapping. Repeated selection alone cannot guarantee a match.
- [Handle history](../src/page/holders.ts) records ownership, vacancy and reassignment. [Network timing](../src/page/network.ts) falls back to processing time when the request time is missing. A late answer then has weaker ordering evidence. The latest known handle for an ID and a typed handle can lead to different results. A polling delay budget cannot stop an in-progress lookup.
- [Timeline parsing](../src/page/timeline.ts) collects restrictions before choosing a row. It bounds traversal at 4,000 nodes and retains up to 20 associated people in a merged row. Reposter identity can be incomplete. A notice without a matching copy in the answer can leave an earlier card visible.
- [Post parsing](../src/page/post.ts) combines matching copies before granting file access. A missing grant cannot authorize a download. [Native feeds](../src/main/java/applet/Feeds.kt) distinguish public reading, personal marks, text that may be retained and individual files that may be exported. Old saved text does not establish present media permission.
- [Article parsing](../src/page/article.ts) keeps up to four recent answers **per embedded post**. Each embedded post needs its own evidence. Public article text does not establish that every embed can be shown or saved.

## Where the reader finishes

| Task | Applet | Website or browser |
| --- | --- | --- |
| Post actions | Like, unlike, repost, undo or change X bookmarks on verified posts. Follow or unfollow a public account. Copy a link or share through Android. | Vote, request access to a protected account, mute, block, report, request context and manage lists. |
| Own posts | Open the post and relevant menu. | Check eligibility, edit, pin, highlight, change reply rules, delete, inspect analytics or promote. |
| Writing | Prepare text, threads, quotes and replies. Save a poll, intended time or reply settings in a local draft. Transfer or copy the words for review. | Finish on `/compose/post`. Set audience, poll, schedule and labels. Use a capable browser to attach files. |
| Unsent work | Read available entries alongside local drafts. | Check `/compose/post/unsent/drafts` or `/compose/post/unsent/scheduled` before changing a site entry. |
| Chat | Read available inbox, requests, messages and shared items. Keep an explicit local text draft. | Unlock on `/i/chat`. Send, react, change membership or manage the inbox there. Calls and recording need browser support. |
| Grok | Prepare a question or writing prompt. | Follow the `/i/grok` redirect. Send and read answers, limits and history there. |
| Account | Choose a known handle or manage local order and removal. | Switch on `/account/switch` or sign out through `/logout`. X handles authentication and verification. |
| Settings | Search settings, adjust phone choices, inspect available values, muted words and muted or blocked accounts. | Change website preferences and security through `/settings` and its subpages. |
| Paid tools | Open the relevant destination. | X owns Creator Studio, Premium, payments, business, advertising and article publishing. |

The website sample did not establish a vertical video feed, offline video library, universal Spaces directory or call dock. The applet's player can advance through clips in a list and save an explicitly permitted file. Neither depends on a separate site video tab.
