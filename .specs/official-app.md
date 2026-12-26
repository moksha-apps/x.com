# Official X for Android: inventory

Problem ID: x-applet · Problem: build a new X applet from scratch on the Moksha platform · Spirit animal: 🦜 Parrot

Source: `com.twitter.android` 12.53.0-prod.01 on a Samsung SM-M307F, Android 11, 1080 x 2340 px, 420 dpi, on 24 December 2026.
The account is a free (non-Premium) account with no followers and few follows. Premium-only and region-only surfaces differ for others.

## How to read this

- `x,y w x h` values are dp from the top left of the 411 x 891 dp screen (px / 2.625).
- The phone's system font scale is **0.88**. Measured text heights are therefore smaller than the design. "sp" values are the estimated design size after undoing that scale.
- Tags: **[O]** observed on the phone, **[I]** inferred from what was seen, **[X]** not checked. Text without a tag is observed.
- Screenshots named like `03-drawer-light.png` live in the session's scratchpad `x/` directory (see its `index.md`). They show other people's content and must stay out of every repository.
- A dark pill with four icons at the top left of the screenshots belongs to another app that keeps the screen awake. Ignore it. It hides the avatar and the Back arrow in many shots.

## 1. App chrome

Screenshots: `02-home-top`, `03-drawer-light`, `04-drawer-accounts-sheet`, `06-display-sheet`, `08-drawer-dark`, `09-home-dark`, `11-fab-longpress-dark`, `21h-home-scrolled-small`, `21i-home-scrolled-down`, `21j-home-scrolled-up`.

### System bars
- The app draws edge to edge. Status bar height is 36 dp. Icons are dark in Day and light in Night. No navigation bar is visible (gesture navigation is on and the hint is hidden on this phone).
- When the top bar is collapsed, posts scroll under the status bar behind a translucent white (Day) scrim. The clock stays readable and post text shows faintly through it.

### Bottom bar
- Box 0,835 411 x 56. Hairline on top (Day `#CFD9DE`, Night `#2F3336`). Same background as the page.
- Five icon-only items, each 76 x 56 with 8 dp between them, icon 24 x 24 centred. No labels.

| Order | Accessibility label | Icon | Long press exposed |
| --- | --- | --- | --- |
| 1 | Home | house, **filled** when selected | yes |
| 2 | Explore | magnifier | yes |
| 3 | Grok | circle with a diagonal slash | no |
| 4 | Notifications tab | bell | no |
| 5 | Messages | round speech bubble | yes |

- Selection changes only the glyph: Home, bell and bubble become filled, the magnifier gets heavier, and Grok becomes a white slashed circle on a black rounded square (`180-grok`). There is no pill, tint or label. Icon colour is primary text (`#0F1419` / `#D9D9D9`) in both states.
- Count badge: accent-blue circle with white 11 sp text at the icon's top right. Dot badge: a plain blue dot at the icon's top right, used on Home when new posts are waiting.
- The bar slides out downward when a list scrolls down and returns on any scroll up. This also happens inside Settings lists. Some leaf pages have no bar at all.
- The bar stays visible on pushed pages such as post detail and Settings, with the owning tab still selected. Tapping that selected tab returns straight to its root with the scroll position kept (`84-*`).

### Home top bar
- 56 dp tall at y 36. Avatar 32 dp visible inside a 56 x 56 target at 4,36 ("Show navigation drawer"). X logo centred at 108,36 195 x 56, labelled "Scroll to top". Person-plus icon 24 dp in a 48 dp target at 356,40 ("Find people to follow").
- Tab strip 48 dp tall at y 92, see section 3. Total chrome above content is 140 dp.
- The top bar **and** the tab strip collapse together on scroll down and return together on scroll up.

### Pushed page top bar
- 56 dp. Back arrow 24 dp in a 48 dp target at x 5. Title starts at x 56, about 20 sp, extra bold. Actions sit at the right in 48 dp targets.

### Drawer
- Slides over Home from the left: 360 dp wide, full height, rounded right corners about 16 dp. The rest is dimmed to about 32% black (white becomes `#ADADAD`). Tap outside, swipe or Back closes it.
- Header: avatar 40 dp at 16,60; "More options" (three dots in a circle) at 300,72 24 dp; display name about 22 sp heavy at 16,116; handle 15 sp secondary; then "N Following" and "N Followers" (count bold primary, word secondary), each a separate tap target.
- Divider inset 16 dp at y 203.
- Large rows, 56 dp tall, icon 24 dp at x 16, label 20 sp bold at x 52, in this order: **Profile, Premium, Calls, Communities, History, Lists, Spaces, Creator Studio**. "History" uses the bookmark icon and is where bookmarks live.
- Second divider, then small rows 40 dp tall with 15 sp semibold labels: **Automate work, Settings and privacy, Help Center**.
- Bottom left: a sun icon (Day) or crescent moon (Night), 24 dp, "Display settings". It opens a sheet titled "Dark mode" with radio rows **Off, On, Use device settings** (52 dp rows).
- "More options" opens a floating "Accounts" card with an X at the right, one row per account (40 dp avatar, bold name, handle, green check on the current one) and a full-width grey pill "Add an account".

### Two sheet styles
1. **Edge sheet**: full width, top corners about 28 dp, 32 x 4 dp grey handle. Used for Dark mode, Sort by, Snooze topics.
2. **Floating card**: 8 dp margin on the left, right and bottom, all corners about 28 dp, title 18 sp at 32 dp inset, X at the right, divider, then 56 dp rows. Used for Accounts, Theme, Video autoplay and most settings choices. Night colour is `#141414`.

### Post button
- 56 dp accent circle, white plus, at 339,763: 16 dp from the right edge and 16 dp above the bottom bar, with a shadow in Day. When the bottom bar hides, the button drops to 16 dp above the bottom of the screen.
- **Tap opens the composer at once.** It does not expand.
- **Long press** dims the page heavily and expands a vertical stack of 56 dp circles, 12 dp apart, above the button, top to bottom: **Drafts** (pencil with lines), **GIF library**, **Create a Space** (purple `#7856FF`, the others are page-coloured with a hairline outline). The main button turns into a page-coloured circle with an X labelled "Close".

## 2. Themes

Screenshots: `14b-theme-menu-dark`, `14c-color-menu-dark`, `14d-set-appearance-light`, `15-set-accessibility-dark`, `09-home-dark`, `02-home-top`.

- Settings > Appearance > Theme offers **System, Day, Night**. The drawer offers the same three as "Use device settings / Off / On". **There is no Dim theme any more.** Night is the old "Lights out".
- Settings > Appearance > Color shows "Blue". On a free account tapping it opens a Premium upsell sheet ("Customize your app color", buttons Upgrade and Maybe later).
- Day/Night changes apply at once, with the choice sheet still open.

| Token | Day | Night |
| --- | --- | --- |
| Page background | `#FFFFFF` | `#030303` as captured (likely `#000000` in the design **[I]**) |
| Elevated card / sheet (floating) | `#FFFFFF` | `#141414` |
| Edge sheet | `#FFFFFF` | page colour |
| Primary text (post, name) | `#0F1419` | `#D9D9D9` |
| Strong text (tabs, settings rows, sheet titles) | `#000000` | `#FFFFFF` |
| Secondary text, action icons and counts | `#536471` | `#7C838A` |
| Unselected tab, settings values | `#666666` | `#9A9A9A` |
| Overflow dots on a post | `#A9B1B8` | `#404347` |
| Post divider | `#DBE2E6` | `#242729` |
| Bottom bar line, thread line | `#CFD9DE` | `#2F3336` |
| Tab strip line | `#F2F2F2` | not separable from the page |
| Drawer divider | `#E7ECEE` | similar to post divider |
| Sheet divider | `#E5E5E5` | `#2C2C2C` |
| Secondary button fill | `#F2F2F2` | outline button |
| Accent (post button, links, badges, switches, radio) | `#1D9BF0` | `#1D9BF0` |
| Disabled Post button | fill `#77C3F6` with paler text | fill `#125E91`, text `#A0BFD3` |
| Filled neutral button (Follow) | `#0F1419` with white text **[I]** | `#EFF3F4` with black text |
| Search / text field fill | see search | `#121314` |
| Reply bar fill | see post detail | `#141414` with `#2F3336` outline |
| Switch off | grey outline and knob | track `#141414`, outline and knob `#5B5B5B` |
| Selected radio in a floating card | black/white ring and dot | white ring and dot |
| Selected radio in an edge sheet | accent | accent |
| Destructive text | `#F4212E` | `#F4212E` |
| Space purple | `#7856FF` | `#7856FF` |

### Sampled action colours (Day, `37-bookmarked`, `40-reposted`)

| Token | Value |
| --- | --- |
| Liked heart and count | `#F91880` |
| Reposted icon and count | `#00BA7C` |
| Bookmarked icon | `#1D9BF0` |
| Toast fill | slate, about `#4B5761`, slightly translucent |
| Toast button fill | `#606971`, white text |
| Muted / Blocked state on a profile | red about `#F4212E` |
| Confirm dialog fill (Day) | about `#EFF1F3`, 32 dp corners |

### Toast ("in-app notification")
- Appears at the **top**, centred, at y 42, over the top bar. It is not a bottom snackbar.
- Slate pill, 16 dp corners, shadow. One line: icon 20 dp, white bold 15 sp message. With an action it grows to 78 dp and shows a full-width lighter pill button under the text.
- It stays about 3 to 5 s (exact time **[X]**). While visible it covers and blocks the top bar buttons beneath it.
- It does not say anything for like or repost. Bookmark, unbookmark, mute, unmute and post sent do show it.

### Confirm dialog
- Centred, 315 dp wide, 32 dp corners, 24 dp padding, page dimmed about 60%. Title 19 sp bold, body 15 sp secondary, two text buttons at the bottom right, both black bold (the destructive one is **not** red).

### Popup menu
- Used by profile "More options" and profile tab chevrons. Grey `#EBEBEB`-like, slightly translucent, 24 dp corners, soft shadow, 48 dp rows, icon 24 dp + 17 sp label, tick at the right of the selected row. It opens on top of its anchor, not below it.

## 3. Home

Screenshots: `02-home-top`, `21h` to `21j`, `22h-foryou-topics-sheet`, `23h-add-tab`, `23i-add-tab-end`, `23j-add-tab-edit`, `24h-after-pill`, `25h-following`, `26h-following-sort`, `27h-topic-tab`, `28-ptr`, `44-lp-home`.

- Tab strip: **For you**, **Following**, pinned timelines, then a fixed "+" ("Add tab") at the right edge, 48 dp wide. The strip scrolls under it. Tabs have about 40 dp of combined side padding around bold 15 to 16 sp text. Selected text is `#000000`, others `#666666`. The indicator is 2 dp, as wide as the whole tab box, black in Day and white in Night (**not blue**).
- A selected tab can gain an icon or chevron, which changes its width: For you shows a chevron after its label, a topic tab shows its topic icon before the label.
- **Swipe** left or right on the list changes tab.
- **For you, tapped while selected**, opens the "Snooze topics" edge sheet: "Select topics to hide for 1 day", a switch per topic (Politics, Sports, Business & Finance, Science & Technology, Entertainment & Arts, Artificial Intelligence, Gaming, Crypto, Videos) and Reset.
- **Following, tapped while selected**, opens the "Sort by" edge sheet: Latest (star icon) and Trending (rocket icon) with accent radios, divider, "Manage timelines" (gear). Latest was selected.
- **"+"** opens the "Timelines" page: search field; **Pinned** with an Edit button; **Topics**, a collapsible list. Each topic row has a 48 dp rounded-square icon, label and a green circled "+" (Pin). Edit mode shows a red minus (Unpin) and a drag handle and the button becomes Done.
- **Pull to refresh** works on every tab. The indicator's look and timing could not be captured with stills **[X]**.
- **New posts pill**: accent pill, 110 x 37, centred just under the tab strip, an up arrow plus three overlapping 24 dp avatars, no text. It appears when new posts load in the background, stays pinned near the top while bars are hidden, and scrolls to the top when tapped.
- **Home tapped while selected** and a tap on the X logo scroll to the top. The Home icon carries a blue dot while newer posts wait.
- **Long press on Home** opens the Accounts card. **Long press on Explore** opens Search with the keyboard already up.
- Pagination is automatic with no visible page control. Returning from a post restores the exact scroll position.
- The feed mixes single posts, two-post conversation groups joined by a thread line, ads, and "Who to follow" carousels.

## 4. Post row

Screenshots: `09-home-dark`, `21i-home-scrolled-down`, `25h-following`, `29-post-menu-other`, `50b-search-top`, `54-profile-other`, `62-profile-collapsed`, `64-profile-replies`, `78-detail-stats-light`.

### Anatomy (Day, text at font scale 0.88)

| Element | Position and size |
| --- | --- |
| Row padding | 12 dp above the header line, left 8, right 12, 1 dp divider full width at the bottom |
| Avatar | 48 circle at x 8. Business and organisation accounts use a **rounded square** (about 6 dp corners) |
| Content column | x 64, width 335 |
| Header line | bold name, badge 14, affiliate badge 12 (rounded square), handle and "· 4h" in secondary. 17 dp tall as rendered, about 16 sp |
| Overflow | three vertical dots at the top right, 44 x 48 target, much paler than other icons |
| Body | starts right under the header (18.6 dp line pitch rendered, about 16 sp / 21 sp), regular weight |
| Media / card / quote | 8 dp under the text, full column width |
| Action row | 44 dp target height, icons 18, counts 13 to 14 sp secondary, 4 dp after the icon |

- When the header is too long the **handle** shrinks with an ellipsis, then the name. The time and the dots always stay.
- Time: "4h", "23h", "5d", "1w" style relative values; minutes as "m" **[I]**; older posts show "19 Nov", and "01 Jul 25" for earlier years.
- Badges: blue tick (Premium), gold tick (business), grey tick (government). Affiliate badge is the organisation's logo.
- Links, @mentions and #hashtags are accent coloured, not underlined. Links show a shortened address without the scheme.
- Long text ends with an inline accent **Show more** on the last line. It opens the post.
- The action order is **Reply, Repost, Like, Grok ("Explain this post with Grok"), Bookmark, Share**. The first three share the left part evenly, the last three sit close together at the right: x 64, 143, 222, 301, 341, 381.
- **There is no view count in the feed row**, only in post detail. Zero counts are hidden. 1,000 and above become "1.1K", "92M".
- Bookmark count shows only in post detail.

### Media
- **Two to four photos are a horizontal carousel, not a grid.** See "Photo carousel" below.
- One photo or video: column width, natural aspect, about 12 dp corners, hairline outline. Very tall media is limited **[I]**.
- "ALT" chip: black rounded label with white bold text at the bottom left. Tap opens a card with an icon, "Image description", the text and a grey "Got it" button (`81-alt-sheet`).
- Video plays muted in place as soon as it is mostly visible. Bottom right: a 24 dp dark circle with the muted speaker (tap to unmute). If the video came from another post, a dark chip at the bottom left shows that account's avatar, name and badge.
- Video thumbnails in lists show a duration chip at the bottom left.
- Link card: image with 12 dp corners, the page title in a dark translucent chip across the bottom of the image, and below it "from domain.com" in 13 sp secondary text. There is no boxed card with a separate title.
- Quote: hairline outline, 12 dp corners, 12 dp padding, 20 dp avatar, one header line, then up to five lines of text cut with "...". If the quoted post has media it becomes a 92 dp square thumbnail at the **left** with the text beside it (`32-engagement-quotes`), with a play glyph for video.

### Row variants
- **Conversation**: 2 dp line (`#CFD9DE`) from the parent's avatar to the reply's avatar, with a 4 dp gap at both ends, and no divider between them.
- **Reply context**: "Replying to @name" in secondary, name in accent, above the body.
- **Pinned**: a 14 dp pin icon right-aligned to the avatar column plus "Pinned" in 13 sp bold secondary, above the header.
- **Ad**: "Ad" replaces the time and sits at the right, just before the dots.
- **Translated**: "Translated from <Language>" with "Show original" above the translated body.
- **Who to follow**: heading, then a horizontal carousel of 370 dp cards: banner, 84 dp avatar overlapping it, name, handle, bio, "N others follow", black Follow pill; accent "Show more" link beneath.

### Photo carousel
Screenshots: `207-grid`, `208-grid`, `209-grid-scrolled`, `210-viewer-multi`, `211-viewer-swiped`.

- All photos of a post share one height and sit side by side in a row that scrolls sideways. Gap about 4 dp, corners about 8 dp, hairline outline.
- The first tile starts at the text column (x 64). The next tile runs to the right screen edge, past the 12 dp margin, so a cut-off photo always hints at more.
- Tile width follows the photo's shape. Seen: landscape 268 x 224, square-like 198 x 248, tall 196 x 288.
- While scrolling, tiles pass under the avatar column to the left screen edge. At the end the last tile's right edge stops about 5 dp short of the text column's right edge.
- There are no dots and no "1/4" counter in the feed. A sideways swipe on the carousel moves the photos and not the page's tab (seen in search results). Whether a further swipe at the end changes tab is **[X]**.
- A tap opens that photo in the viewer. The viewer shows page dots (white and larger for the current one, grey for the others), centred at y 660 above the author row. Swipe sideways to move between photos.
- Closing the viewer after swiping leaves the carousel where it was. It does not follow the photo you ended on.

### Poll in a row
Screenshots: `218-poll-row`. Seen only as the author of a new poll.

- The author sees results at once and cannot vote. Each choice is a 40 dp row with no outline: label at x 82, percentage right-aligned at x 380. With 0% there is no visible bar.
- Under it: "0 vote • 23 hours 59 minutes left" in 13 sp secondary text.
- The voter's view before and after voting, bar colours, the check on your choice and the "Final results" text are **[X]**. No open poll by another person was found, and voting on one cannot be undone.

### Article card
Screenshots: `202-articles`, `203-article-page`, `204-article-down`.

- Card with a hairline outline and rounded corners: cover picture about 5:2 (335 x 133), bold title about 17 sp, then up to four lines of preview ending in "...".
- It opens a full-screen native page with no bottom bar: cover behind the status bar, floating round Back, centred heavy title, author avatar, name and badge, then "@handle · Dec 12 · 3 min read" in secondary. Body text is larger than in posts, with headings, bullets and underlined accent links that carry a small external-link icon.
- The post itself is a sheet at the bottom, the same one the in-app browser uses (section 15).

### Community note
Screenshot: `148-notif-dest` (seen in post detail).

- Card with a hairline outline and rounded corners, 390 dp wide, under the post text.
- Header band `#F7F9F9`: accent people icon and bold "Readers added context they thought people might want to know".
- White body with the note and accent links, a divider, then "Do you find this helpful?" and an outlined "Rate it" pill.
- Under the card, in secondary: "Context is written by people who use X, and appears when rated helpful by others. Find out more."
- How a note looks in a feed row is **[X]**.

### Labels on a row
- Community post: grey people icon and the bold grey community name above the header. "Pinned by Community mods" with a pin works the same way.
- Account labels: a grey mask icon with "Parody account" or "Fan account" on its own line under the name.
- Translation: Grok icon, "Translated from <Language>" and "Show original" on its own line under the name.
- Some rows, ads among them, have no Grok icon. The remaining five icons then spread evenly.
- "Reposted by" header above a row, a sensitive media cover and an animated GIF by someone else were not met during the session **[X]**.

### Overflow menu, someone else's post
Floating card, icon + bold label rows, dividers between groups:
1. Not interested in this post
2. Follow / Unfollow @name · Add/remove from Lists · Mute @name · Block @name
3. Report post · Request Community Note
4. View Post Interactions · View Hidden Replies

### Long presses
- Post text: opens the post like a normal tap. There is no context menu and no text selection in the feed.
- **Repost icon**: opens Post Engagements. **Share icon**: opens the Android share sheet directly. Like and Bookmark: nothing visible happens.

## 5. Actions

Screenshots: `30-repost-sheet` to `43-lp-bookmark`.

| Action | Behaviour |
| --- | --- |
| Like | Heart fills pink and the count turns pink at once. A ring of small multicoloured dots bursts around the heart, extending about 12 dp beyond it. Unlike has no burst. No toast. |
| Repost | Opens a two-row floating card: **Repost**, **Quote**. After choosing Repost the icon and count turn green and the count **rolls vertically** like an odometer (old number up, new number in from below). The same card then reads **Undo Repost**, Quote. No toast. |
| Quote | Opens the composer with the post attached as a quote card. |
| Reply | Opens the reply composer (section 7). |
| Bookmark | Icon fills accent. Toast "Post added to your Bookmarks" with a button "Add to folder". Removing shows "Post removed from your Bookmarks" with no button. |
| Share | Tall floating card starting at y 200: search field; a list of people to message, each with a radio at the right; a bottom strip of 48 dp round targets: Share via..., Copy link, then installed apps (WhatsApp, Instagram Messages, Instagram Stories, Messages). |

- Count changes anywhere (including live updates pushed while a post is open) use the same rolling digits.
- Durations, easing and haptics could not be measured: screen recording was unavailable on the phone during the session and haptics cannot be read **[X]**.

## 6. Post detail

Screenshots: `50-post-detail-loading-replies-dark`, `69-detail-light`, `77-detail-replies`, `78-detail-stats-light`, `79-reply-sort`, `80-show-replies`, `32-engagement-quotes`, `33-engagement-sort`, `34-reposted-by`, `82-inline-reply-focused`.

- Top bar: Back, "Post", Grok icon at the right. It collapses on scroll down along with the bottom bar.
- Author row: avatar 48 at x 8, name + badges, handle on a second line, black **Follow** pill (or **Subscribe** on some accounts that sell subscriptions; the exact rule is **[X]**), dots.
- Body spans the full width from x 8, a step larger than the feed (about 17 to 18 sp). Media also spans 8 to 399.
- Meta line, one line: "1:37 AM • 24 Dec 26 • **519K** Views". An edited post starts with "Last edited".
- Action row, icons 24 dp, evenly spread: Reply, Repost, Like, **Bookmark with count**, Share. Grok is in the top bar here, not in the row.
- Divider, then "Relevant ⌄" at the left and "View quotes ›" at the right, bold secondary 15 sp.
- "Relevant" opens the "Sort replies" card: Most recent, **Most relevant** (default), Most liked.
- Replies use the feed row. A nested chain is joined by the thread line. A cut chain ends in three short dashes under the line and an accent "Show replies" that expands **in place**. Ads appear between replies.
- Loading: post first, then grey circle-and-bar skeleton rows.
- **Post Engagements** page (View quotes, long press on Repost, or View Post Interactions): tabs "Quotes N" and "Reposted by N" with icons on the selected tab, and an up/down arrows button that opens "Sort quotes": Top, Recent. Quotes are normal posts. "Reposted by" rows: avatar 40, name, handle, black Follow pill at the right, two-line bio. **Likes are not listed anywhere**: other people's likes are private.

### Inline reply bar
- Floats over the list as a grey capsule, 395 x 56 at x 8, 8 dp above the bottom bar. When the bottom bar hides, the capsule drops to 8 dp above the screen edge and stays visible.
- Contents: your avatar 32, "Post your reply", Photos, GIF, Expand.
- Focused: it becomes a two-row panel above the keyboard with 28 dp corners and an outline: text with Expand on the first row; Photos, GIF, character ring and a blue **Reply** pill (paler when empty) on the second.

## 7. Composer

Screenshots: `10-composer-dark`, `12-fab-menu-top-item`, `83-reply-composer`, `85-composer-light` to `91-gif`, `92-schedule-time`, `93-content-disclosure`, `94-mention-typeahead`, `95-hashtag-typeahead`, `96-ring-warning`, `97-ring-over`, `98-thread`, `99-discard`, `102-drafts-list` to `105-drafts-delete-dialog`, `106-gif-library-loaded`, `107-gif-attached`, `108-posting-a` to `c`.

### Layout
- Full screen page. Close X, 48 dp target at 5,40. **Post** pill 62 x 36 at 337,45. Disabled it is pale blue `#77C3F6` with paler text. Enabled it is accent with white bold text.
- **Drafts**, accent bold text at 263,45 left of the Post pill. It exists only when the account has at least one draft.
- Avatar 40 dp visible in a 48 dp target at 4,92 ("Switch accounts"). Text field at 56,92, 347 dp wide, about 17 to 18 sp. Placeholder "What’s happening?".
- Two bars sit on top of the keyboard, or at the screen bottom when the keyboard is closed, each 48 dp high with a hairline above:
  1. Audience row: globe and "Everyone can reply" in accent, text at x 48. Undo and Redo arrows at the right, pale when unavailable.
  2. Toolbar: horizontally scrollable strip, 333 dp wide, icons 24 dp in 48 dp targets, all accent. Fixed at the right: the character ring and a filled accent circle with a plus ("Add a post").
- Toolbar order: Photos, Camera, Enhance post (Grok, disabled while the text is empty), Live, GIF, Schedule post, Poll, Turn on Geo Tag (pin), Content disclosure (flag).
- Mentions and hashtags turn accent while you type.
- The keyboard opens with the composer. The first Back closes the keyboard, the second closes the composer.

### Character limit
- Limit 280. The ring is a thin grey circle that fills with accent.
- At 10 characters left the ring is larger, yellow `#FFD400`, and shows the number inside in grey `#888888`. The exact threshold is **[X]** (20 on the web).
- Over the limit the ring disappears and only a red `#F4212E` negative number remains, such as "-8". The characters past the limit get a pale red `#FDD3D5` background. Schedule becomes disabled.
- A pale blue `#E8F5FD` rounded banner appears above the bars: "Upgrade to Premium to write longer posts and Articles." with an accent bold "Upgrade to Premium".
- The **Post pill stays enabled** over the limit. What happens when it is pressed was not tried **[X]**.

### Typeahead
- Typing `@` and letters replaces both bars with a full-width list from about 60 dp below the text to the keyboard, with a hairline on top.
- People rows: 64 dp pitch, avatar 40 at x 12, bold name with verified or lock badge, handle below.
- Hashtag rows: 43 dp pitch, bold text at x 12 with no icon. The first row is what was typed.

### Who can reply
Floating card "Who can reply?" with X. Radio rows, black when selected: Everyone (globe), Verified accounts (badge), Accounts you follow (person with check), Only accounts you mention (@), Accounts you follow and who they follow (people). Black full-width **Apply** button. The choice is not saved until Apply.

### Threads
- The plus adds a second post under the first, joined by a thread line. The inactive post is drawn at about half opacity.
- The new post says "Add another post" and has an X at the right to delete it. The Post pill becomes **Post all** (81 dp wide).
- The ring, Undo and Redo belong to the focused post. Schedule is disabled for threads.

### Media and GIFs
- **Photos opens the Android system file picker**, not a gallery made by X, on this Android 11 phone. No storage permission was requested. Newer Android versions probably show the system photo picker **[I]**.
- GIF opens a page with Back and a "Search for GIFs" field. Below is a two-column masonry grid of animated GIFs with 8 dp gaps and 8 dp corners. Cells show tinted placeholders until they load. A tap on a GIF returns to the composer, and the GIF appears about a second later.
- Attached media: full column width (347 dp at x 56), original aspect ratio, 12 dp corners, a dark circular X at the top right, a "GIF" chip at the bottom left and a dark "+ALT" pill at the bottom right. "Tag people" in accent sits below.
- With media attached the placeholder becomes "Add a comment...", Post is enabled without text, and Poll is disabled.
- Camera, Live, cropping, multi-photo arrangement and the ALT editor were not opened **[X]**. They need camera access or personal photos.

### Poll
- The placeholder becomes "Ask a question...". A bordered rounded card holds two rows, "Choice 1" and "Choice 2", each with a 48 dp image button and an outlined field. A grey X removes the poll and an accent plus adds a choice.
- Below a divider: "Poll length" and "1 day" in accent. It opens "Set length" with three wheels, Days, Hours and Min, and a black **Set** button.
- All other toolbar items except Enhance post and the thread plus are disabled while a poll exists. Post stays disabled until both choices have text.
- The focused choice field has an accent outline and shows the characters left in pale grey ("21" after four letters, so the limit is 25).
- Screenshots: `215-poll-filled`, `216-poll-posted`. How many choices can be added was not tested **[X]** (4 on the web).

### Schedule
- Floating card "Schedule post", then "December 2026 ›" with previous and next month arrows, a Sunday-first grid of 48 dp cells, past days pale and disabled, the selected day white on a black circle, and a black **Next** button.
- Second step "Pick a time" with a Back chevron and X (system Back also returns to the calendar): "Your post will be sent on Dec 24, 2026 at 12:44 PM.", wheels for hour, minute and AM/PM, the time zone name, and a black **Set schedule** button. The default is one hour from now.

### Content disclosure
Floating card "Content disclosures" with two switches, both off by default, and a black **Done** button.
- Paid Partnership: "Let others know this post promotes a brand or business."
- Made with AI: "Let others know this post contains synthetically-generated content."

### Closing and drafts
- An empty composer closes with no question. With content: dialog "Save post?", "You can save this to send later from your Drafts.", buttons **Delete** and **Save**. There is no Cancel button. System Back on the dialog is **[X]**.
- Drafts page: tabs **Saved** (icon when selected) and **Scheduled**, and Edit at the top right. Rows show up to four lines of text and a relative age. A thread is stored as one row per post, including the empty one. A row that failed to sync shows an orange `#FF7A00` warning: "This draft has not been saved to the server".
- Edit shows square checkboxes, "Select all" and "Cancel". After selecting: "Deselect all" and "Delete". Dialog "Discard unsent posts", "This can't be undone and you'll lose your unsent posts.", Cancel and a **red** Delete.
- Empty: "No Drafts", "Your drafts will appear here".

### Sending
- Post closes the composer at once and returns to the page beneath. The keyboard fades out over the feed.
- A dark toast at the top says "Your post was sent" with a check icon and a full-width **View post** button. The post is not inserted at the top of For you.

### Reply composer
- The parent post is drawn above in short form: avatar, name, handle, time, full text, and an 80 dp square thumbnail at the right if it has media. A thread line joins it to your avatar.
- "Replying to @name" is tappable. Placeholder "Post your reply". The pill says **Reply**.
- The toolbar has no Live and no thread plus, and there is no audience row.

### Own post
- Feed row menu, a floating card: Pin to profile · Content disclosure · Delete post · Change who can reply · Request Community Note · Edit with Premium · divider · View Post Interactions · View Hidden Replies.
- Own detail shows a small black **Boost** pill where Follow would be. The first visit opens a Boost promotion card with "Boost now" and "Maybe Later".
- Delete dialog: "Delete post?", "This can’t be undone and it will be removed from your profile, the timeline of any accounts that follow you, and from search results.", Cancel and Delete, **both black**. Deleting from detail returns to the previous page and the row is gone. Whether a toast follows is **[X]**.

## 8. Media viewer and video

### Photo viewer
Screenshots: `60-photo-viewer-chrome-hidden-dark`, `70-photo-viewer`, `71-photo-viewer-menu`, `72-photo-zoom`, `73-photo-drag-zoomed`, `74-photo-unzoomed`, `75-photo-lp`, `76-after-dismiss`, `81-alt-sheet`.

- Black full screen, photo fitted to the width and centred. Back and vertical dots are white icons on 40 dp dark circles (48 dp targets) at 16,40 and 347,40.
- Bottom overlay, from top to bottom: avatar 40 with name, badge and handle, and a dark Follow pill; two lines of post text; dark action pills about 90 x 38 for Reply, Repost and Like with counts, and round ones for Bookmark and Share; a dark inline reply capsule at y 827.
- Dots menu: Load in 4K, Save.
- Single tap hides or shows all controls and the status bar.
- Double tap zooms to about 2x at the touched point and hides the controls. Dragging pans. Another double tap resets the zoom, and the controls stay hidden.
- Long press opens a sheet: Post Photo, Copy Photo, Save Photo, Share.
- Swipe down dismisses to the exact place in the list.
- The ALT chip on a photo opens a sheet titled "Image description" with the text and a "Got it" button.

### Video player
Screenshots: `123-video-player`, `124-video-tap`, `125-video-speed`, `126-video-menu`, `127-video-quality`, `128-video-next`, `129-video-fullscreen`, `130-video-longpress`, `132-video-docked`, `133-landscape-controls`.

- A tap on a feed video opens the player, black, with sound on. In the feed the same video plays muted.
- Landscape videos are fitted to the width and centred at mid-screen. Vertical videos fill the screen behind the controls and the status bar.
- Overlay from the bottom up:
  - Control row at y 847: Pause or Play, remaining time with a minus sign ("-1:38"), then at the right speed ("1x"), Mute, Full-screen (landscape videos only) and Dock.
  - Full-width progress line above it at about y 835, white for played, grey for buffered.
  - Action pills, 48 dp targets at y 772: Reply, Repost and Like 91 dp wide with counts, Bookmark and Share round.
  - Two lines of post text, avatar 40, name, handle, dark Follow pill. There is no inline reply bar here.
- Back and dots circles are placed as in the photo viewer.
- A single tap hides or shows every control. Playback continues and the status bar stays.
- **Swipe up goes to the next video**, a vertical feed. Auto-advance moves on by itself at the end **[I]** (it is a menu switch, on by default).
- **Speed cycles on tap**: 1x, 1.25x, 1.5x, 2x, then 1x. The choice is remembered for later videos.
- Dots menu: speed segments 0.5x, 1x, 1.25x, 1.5x, 2x (black selected pill); Quality "Auto (1080p)" ›; Captions switch; Auto-advance switch; Go to Post; Add to Offline; Not interested in this; Report post.
- Quality is a second step in the same card: Back chevron, Auto, 1080p, 720p, 360p, 240p, black radios. System Back returns to the first step.
- **Full-screen** forces landscape with the controls hidden. A tap shows them rearranged: one dark pill at the top right with speed, Mute, exit full screen, Dock and dots; author and text at the bottom left; action pills at the bottom right; Play, progress and time on the last row. Back returns to portrait and keeps playing.
- **Dock** closes the player and shows a floating window over the app, 182 dp wide for a vertical video, 12 dp corners, starting at the top left. It has Expand at the top left, Close at the top right, back 10 s, Pause and forward 10 s in the middle, and a resize corner at the bottom right. Dragging it was not tried **[X]**.
- A 0.9 s long press and a double tap did not like the post or change the speed label. Whether double tap seeks is **[X]**.

## 9. Profile

Screenshots: `54-profile-other` to `68-profile-photos`, `109-own-profile`, `115-edit-profile` to `122-own-posts-menu`.

### Header
- Banner 0 to 165 dp, edge to edge under the status bar, with a dark gradient at the top. Without a banner it is plain `#CFD9DE`-like grey.
- Controls float on it as dark translucent 40 dp circles: Back at the left; More options, Ask Grok and Search posts at the right.
- Avatar 80 dp at 13,153, overlapping the banner, with a white ring. Organisations have a rounded square avatar.
- Name about 22 sp heavy at y 262 on your own profile (248 on others'), with badge. Handle, bio, then icon + text facts that wrap: category, location, link (accent), born, "Joined Month Year ›". Then "**N** Following  **N** Followers". Then "Followed by A, B and C" with three overlapping avatars on others' profiles.
- Tapping the avatar opens it full width in the black viewer with only Back and dots.

| | Yours | Someone else's |
| --- | --- | --- |
| Beside the name | "Get verified" outlined pill | nothing |
| Beside the avatar | nothing | round outlined Share; also a Notify bell when you follow |
| Two equal pills, 40 dp high | Share, Edit profile (both outlined) | Message (outlined), **Follow** (black) or Following (outlined) |
| More options | Drafts, Lists you're on | Add/remove from Lists, View Lists, Lists they're on, Mute, Block, Report |
| Tabs | Posts, Replies, Reposts | Posts, Affiliates (organisations), Replies, Reposts, Videos |

### Tabs
- **Only the selected tab shows a label.** The others are icons only. The selected one shows icon, bold label and, when it has a menu, a chevron. Black indicator the full width of the tab.
- Posts menu: Posts, Highlights. Videos menu: Videos, Photos, Livestreams. The menu is a translucent popup with a check on the current row, opened by tapping the selected tab.
- Long strips scroll and fade at the right edge.
- On Posts, your own threads appear as rows joined by the thread line.
- Videos tab is a list: 168 x 94 thumbnail with 12 dp corners and a duration chip at the left, bold two-line title and "1.2M views · 1d" at the right. Vertical videos are letterboxed on pale grey. Photos shows normal post rows.
- **There is no Likes tab**, including on your own profile.

### Collapse
On scroll the header shrinks to a 96 dp strip: blurred, dimmed banner; Back; name with a small subtitle such as "74.6K posts"; dots; and a white Follow pill. The tabs pin beneath at y 96. The bottom bar hides.

### Follow, mute, block
- Follow acts at once with no dialog or toast. A bell appears.
- Following opens a dialog: "Unfollow <name>?", "Their posts will no longer show up in your home timeline. You can still view their profile, unless their posts are protected.", Cancel, Unfollow.
- Bell opens "Don’t miss a thing": All Posts, All Posts & Replies, Only live video, Off, each with a description and an accent radio.
- Mute: "Mute @name", "You won’t see posts from @name or get notifications about them. They won’t know they’ve been muted.", Cancel, "Yes, I’m sure". Toast "You muted @name" with Undo. A red outlined speaker button appears by the avatar and unmutes at once.
- Block: "They will be able to see your public posts, but will no longer be able to engage with them. @name will also not be able to follow or message you, and you will not see notifications from them." The pills become one red filled **Blocked** pill. The list is replaced by "@name is blocked", "Are you sure you want to view these posts? Viewing posts won’t unblock @name", and accent "View posts".
- Unblock: "They will be able to follow you and engage with your posts. (If the account is protected they'll have to re-request to follow)", Cancel, Unblock.

### Following and followers
- One page, scrollable text tabs: Followers you know, Followers, Following, Subscribers, Subscriptions. The selected tab gains an icon. Title is the profile's name. Person-plus at the top right.
- Rows: avatar 40 at 12, bold name, badge, handle, 92 x 32 pill at the right (outlined Following, black Follow), bio up to two lines at x 60, hairline between rows.
- Empty: large heavy "Looking for followers?" with "When someone follows this account, they’ll show up here. Posting and interacting with others helps boost followers."

### About the account
"Joined ..." opens "About your account" (or the other person's): 96 dp avatar, name, handle, then icon rows Date joined, Account based in (with a shield icon when relevant), Connected via, and a black **Get Verified** button. Gear at the top right on your own.

### Edit profile
Full page with text buttons Cancel and **Done** (disabled until a change). Banner and avatar have a camera-plus overlay. Divided rows with a bold label at x 10 and an accent value at x 96: Name, Bio (82 dp tall), Location ⌄, Website, Birth date ⌄, Work. Empty values are grey "Add your ...". Nothing was edited.

## 10. Search and Explore

Screenshots: `46-lp-explore`, `47-typeahead`, `48-search-filters`, `49-filter-*`, `50b-search-top`, `51-search-people`, `52-search-media`, `53-search-lists`.

### Search screen
- Reached by the field on Explore or by a long press on the Explore tab. Rounded grey field, filters (sliders) icon, text button "Cancel".
- "Recent" heading with a black round X that clears all. Recent accounts are a horizontal row of avatars with name and handle. Recent queries are bold rows with an accent up-left arrow that fills the field.
- Typeahead: up to three bold suggestions with the arrow (48 dp pitch), a divider, then account rows (avatar 40, 72 dp pitch).
- A tap on the field on a results page returns here with the whole query selected.

### Results
- Back, field with the query, filters icon. Tabs: Top, Latest, People, Media, Lists. The selected tab gains an icon. The post button is present.
- Top, Latest and Media are normal post rows. **Media is not a grid.** Ads appear in results.
- People: rows as in the followers list with a black Follow pill. Lists: 48 dp rounded-square cover, bold name, "· N members", three small avatars and "N followers including @name", and a black round plus to subscribe.

### Filters card
From (Anyone, People you follow, Verified accounts, Custom) · Date posted (All time, Past hour, 24 hours, week, month, year) · Language (searchable list) · Post activity (minimum Likes, Replies, Reposts) · Contains (Any, Videos, Images, Links, Broadcasts, Spaces) · Exclude replies switch, off · Hide blocked and muted accounts switch, on. Buttons Reset (grey) and Search (black). Each row opens a second step with a Back chevron, accent radios and a full-width Search.

Active operators appear inside the search field as dark grey chips, each with an X ("from", "Images", "Poll", "min likes").

No results (`201-polls`): heavy title 'No results for "..."', then in secondary: "Try searching for something else, or check your Search settings to see if they're protecting you from potentially sensitive content." with "Search settings" in accent.

On scroll the search field collapses and the result tabs stay pinned at the top.

Searches opened from a link into the app are not added to Recent. A long press on a recent item asks "Clear <name> from your history?" with Cancel and Clear (`140-recent-longpress`).

### Explore tab
Screenshots: `134-explore`, `135-explore-down`, `137-explore-trending`, `138-explore-news`, `139-explore-sports`, `141-news-story`, `142-trend-menu`.

- Top bar: avatar, a rounded grey search field about 290 dp wide, gear ("Explore Settings"). Tapping the field opens the search screen.
- Tabs, 48 dp high from y 96: Explore, Trending, News, Sports. The selected tab gains an icon, except Explore, which shows text only.
- **Scrolling down hides the search bar and the bottom bar, but the tab strip stays pinned under the status bar.** Home hides both. The post button drops lower at the same time.

| Tab | Content, top to bottom |
| --- | --- |
| Explore | Promoted hero video, full width, 232 dp tall, with mute and dots circles, white bold title, subtitle and "Promoted by ..." with an arrow icon. "Today's news" heading. News rows. Trends. Then normal posts |
| Trending | Rounded photo banner "Global Trending / The most popular posts" with an outlined Explore pill. A promoted trend. "Trending today" heading, then numbered trends |
| News | News rows, then a "Trending" heading with numbered trends |
| Sports | News rows only |

- News row, about 118 dp pitch: bold title of up to two lines at x 12 (294 dp wide), under it three overlapping mini avatars and grey "Trending now · Category · N posts", and a 78 dp rounded square picture at the right. Hairline between rows.
- Trend row: grey "1 • Entertainment · Trending" (the number only in ranked lists), bold name, grey "15.6K posts", grey vertical dots at the right. A promoted trend swaps the count for the arrow icon and "Promoted by ...".
- Trend dots open a sheet of plain text rows without icons, 51 dp pitch: The associated content is not relevant, This trend is spam, This trend is abusive or harmful, Not interested in this, This trend is a duplicate, This trend is harmful or spammy. None was chosen.
- A trend opens the results page for its name [inferred]. A news row opens the story page.

### News story page
Back and share icons only, no title. Heavy title of about 22 sp, a summary cut after five lines with accent "Show more" on its own line, then a grey note: "This story is a summary of posts on X and may evolve over time. Grok can make mistakes, verify its outputs." Below it are two equal tabs, Top and Latest, with normal post rows. The bottom bar stays.

## 11. Notifications

Screenshots: `143-notifications`, `144-notif-menu`, `145-notif-mentions`, `146-notif-verified`, `147-notif-gear`, `148-notif-dest`, `149-notif-after`.

- Top bar: avatar, centred bold "Notifications", gear. The gear opens a "Notifications" page with Filters and Preferences (section 14).
- Three tabs from x 8, each about 132 dp wide and 48 dp high: All (bell), Mentions (at sign), Verified (outlined badge). Only the selected tab shows its icon. The indicator is as wide as the tab.
- The bottom tab carries an accent count badge with white text. Opening the tab clears it. Home's own badge is a plain dot.

### Row
Only recommendation rows existed on this account, so likes, reposts, follows, mentions, replies and grouped rows are **not observed**.

- Icon column: a purple four-point star `#794BC4`, 24 dp, centred at x 32. Content starts at x 56.
- 32 dp avatar on its own line, then bold name with grey "· 2h", then the post text in grey, up to four lines ending in an ellipsis. Links in the text are grey, not accent.
- Grey vertical dots at x 385. Their sheet has one row, "See less often", with a thumbs-down icon.
- Unread rows have a `#E8F5FD` background across the full width. After leaving the tab and returning, the background is white.
- Hairline between rows. The list simply ends, with no footer.
- A tap opens the post detail inside this tab. The Notifications tab stays selected and Back returns to the list.

### Empty states
Left aligned at x 24, heavy title of about 26 sp, grey text.

| Tab | Title | Text |
| --- | --- | --- |
| Mentions | Join the conversation | When someone on X mentions you in a post or reply, you’ll find it here. |
| Verified | Nothing to see here — yet | Likes, mentions, reposts, and a whole lot more — when it comes from a verified account, you’ll find it here. Learn more. Not verified? Subscribe now to get a verified account and join other people in quality conversations. Then a black Subscribe pill, 115 x 44 |

## 12. Chat (messages)

Screenshots: `150-chat-longpress` to `179-chat-inbox-after`. The feature is called **Chat** in the title. No passcode prompt appeared. The account could message itself, so the sending tests used that conversation only.

Chat uses its own visual style. Controls are floating white pills with soft shadows. Popups are translucent grey (`#ECECEC` over white, content faintly visible through them) with large corners of about 22 dp and black 24 dp icons. Sheets are cards inset 8 dp from the screen edges.

### Inbox
- Top bar: avatar, centred "Chat", and an outlined pill "All ⌄" at the right, 60 x 32. Hairline below.
- Search field: full width less 16 dp each side, 44 dp high, `#F2F2F2` with a thin border, icon and text **centred**.
- Conversation rows, 80 dp: 56 dp avatar at x 16, bold name and badge at x 88, grey one-line preview, grey time at the top right. No dividers.
- "Suggested" heading with a grey "Snooze" button. First row "Find friends on X / Sync your contacts to see who's on X" with a black Sync pill, then people with a reason ("You interact a lot on X", "You follow them") and a grey-blue Chat pill `#CFD9DE`, 64 x 36.
- Floating button: same accent circle, with a chat bubble and plus.
- Filter popup: All (check mark), Unread, Direct, Groups, divider, Requests, Settings, divider, Mark all as read.
- Long press on a row: Mark as unread, Mute conversation, Pin conversation, Archive conversation, Delete conversation (red).
- A long press on the Chat bottom tab opens chat search with the keyboard up.

### Chat search
Back, rounded field, two tabs "Conversations (N)" and "Messages". Before typing it lists recent conversations. The first Back closes the keyboard, the second closes the page.

### Requests
Title "Message Requests" with a text button "Other". Grey banner "Choose who can send you message requests." with a gear and "Change Settings". Empty: grey-blue circle of 80 dp with an envelope icon, "No message requests", "You don't have any message requests from accounts in your network". "Other" was not opened.

### New message
- Text button Cancel, title "New message", rounded grey "To:" field with the hint "Name, handle, or number", keyboard up. Then "Create a group" (group icon in a grey-blue circle, chevron), then people on a 64 dp pitch. A tap on a person opens the conversation at once.
- Create a group: Cancel, title with the grey subtitle "Add members", **Done** (disabled), a Search field, a Group Name field with a pencil, then people. No group was created.

### Conversation
- No bar. A round white Back button (48 dp) and a white "···" pill (56 x 40) float over the messages. Between them is a 44 dp avatar with a white name pill overlapping its bottom edge. **The bottom tab bar stays visible.**
- Messages sit at the bottom. Above the first one: "Joined <date>", "N Followers" and a grey-blue "View profile" pill.
- Time separators are centred and grey: "Tue, Dec 15 at 3:14 AM", "Today 12:02 PM". System line: "This conversation is now end-to-end encrypted".
- Bubbles are full pills 35 dp high for one line, 16 dp from the screen edge, with no tail. Own `#1D9BF0` with white text, theirs `#F2F2F2` with black text. No avatars in a one-to-one chat.
- Status under the last own message only, small and grey: "Sending", then "Seen". The message appears at once, before the server confirms.
- Composer: a round white plus button, then a white bordered pill field of 327 x 44 with the hint "Message" and a microphone. With text the microphone becomes an accent circle with a white up arrow.
- Plus popup, opening upwards, icons in grey circles: Meet, Files, GIFs, Camera, Photos. None was opened.
- More popup: Video, Call, Conversation info, Search.

### Long press on a message
An inset card with two rows of round emoji buttons: 🎉 🔥 🤠 💯 👍 🤔 and 😭 ❤️ 😂 👎 😢 plus a "+" button. Then rows on a 56 dp pitch. **The emoji order changes with use**: after one ❤️ it moved to first place. The reaction already given has a grey ring.

| Message | Rows |
| --- | --- |
| Theirs | Reply, Forward, Pin, Copy, Ask Grok, Info, Select, Delete for me (red), Report message (red) |
| Own, recent | Reply, Forward, Pin, Edit message, Copy, Ask Grok, Info, Select, Delete for me (red) |
| Own, older and sent before encryption | Reply, Forward, Copy, Info, Select, Delete for me (red) |

Whether age or encryption removes Edit, Pin and Ask Grok was not established. "Delete for everyone" did not appear in a conversation with oneself.

- Reaction: a small pill in the bubble's colour with a white outline, overlapping the bottom right of the bubble. The row grows by 17 dp.
- Reply: the field grows to 109 dp and shows a grey tile with a reply arrow, bold "Replying to yourself" (or the person), the quoted text and a round X. The sent reply has a small bold line "↩ Replied to you", the quoted text in an outlined bubble, then the reply bubble.
- Edit: the plus button disappears and the composer widens to 379 dp with a header row "✎ Edit message" and an X. No edit was sent.
- Select: a check circle appears at the left of each message (black with a white check when selected). The top shows a round X, a pill "1 selected" and a red trash pill.
- Delete: an inset card with a red trash icon, an X, "Delete 2 messages?", "These messages will be deleted for you on all your devices.", Cancel (`#F2F2F2`) and Delete for me (`#F4212E`), both pills. An emptied conversation leaves the inbox.
- Swipe to reply, double tap to react, typing indicators and voice notes were not tried.

### Conversation info
Back and "···". 84 dp avatar, bold name, grey handle. Three round buttons with labels: Profile, Call, Video. Rows: Media, Links, Docs (chevron); Disappearing messages (Off, dots); Block screenshots (switch); Mute notifications (switch); Background (None, dots); Safety Number (Unverified, dots). The menu: Set nickname, Search, Archive, Block messages, Report user (red), Clear conversation (red), Delete conversation (red).

## 13. Drawer entries and Grok

Screenshots: `165-drawer`, `180-grok` to `206-grid`, `213-find-people`.

### Find people to follow (person-plus on Home)
- Pushed page titled "Follow", bottom bar kept. Text tabs: Topics, You may know, Suggested.
- Topics: a row of chips (News, Sports, Business & Finance, Technology...). The chosen chip is accent-filled, the others outlined.
- Then groups: bold group name, a black pill that follows the whole group at once ("Follow 18"), a grey description, and a sideways row of 64 dp avatars with name, badge and handle.
- Nobody was followed here. The other two tabs were not opened **[X]**.

### Grok tab
- Native bar: avatar, centred "Grok", history clock and new-conversation icon. The content is a web page that first shows grey fill and a spinner.
- On this account it stops at a question: "One Grok, everywhere", "Link your account to keep your chats in sync across X and Grok.", a black Continue, and an underlined "Keep accounts separate". Either answer is a lasting account choice, so neither was tapped and the chat behind it is **[X]**.

### Premium
Full-screen web paywall with an X and a spinner. Plans Plus, Premium and Super. Nothing was tapped.

### Calls
- Pushed page with no bottom bar. Back, tabs "Schedule" and "Calls" in the top bar, and a calendar icon "Jump to date".
- Schedule: "Today" with a red line and dot, then an outlined card "No upcoming calls", "Scheduled calls and calendar invites with a video link show up here.", with a grey-blue Schedule pill and a black Meet now pill.
- Accent floating button "New call". No call was made.

### Communities
- Behaves like a root page: avatar at the left, title "Communities" left-aligned at x 57, search icon. The bottom bar shows with **no tab selected**.
- Tabs: Home (house icon, chevron) and Explore (magnifier).
- Home, empty: "It's quiet around here — for now", "Looks like your Communities don't have any posts yet. When they do, you'll see them here."
- Tapping Home while selected opens a "Timeline options" card: Sort (Trending, New) and View (My posts, My replies).
- Explore: topic chips. The chosen chip turns black, moves first with an arrow to go back, and is followed by its subtopics. Below are posts with a community header.
- Community page: banner behind the status bar, dark round Back, search and dots, heavy name, "N members", round Grok and share buttons, black "Ask to join" pill, description. Tabs New (chevron), Media, About. Pinned post first. None was joined, so member states are **[X]**.

### History (bookmarks and likes)
- Title "History". Tabs Bookmarks and Likes, where only the selected one shows its label. Right icon: search on Bookmarks, info on Likes.
- Normal post rows. Your likes are found only here.
- No folder row and no Premium upsell were seen. "Add to folder" exists only as the button in the bookmark toast, and it was not tapped **[X]**.

### Lists
- Back, "Search for Lists" field, dots with one row "Lists you're on". Accent floating button with a list-plus icon.
- "Discover new Lists": 81 dp rows with a 48 dp rounded cover, bold name, "· N members", three small avatars with "N followers including @name", and a black round plus. Accent "Show more".
- "Your Lists", empty: "You haven't created or followed any Lists. When you do, they'll show up here."
- List page: banner, round share and dots, centred heavy name, description, owner row, "N Members  N Followers", black Follow pill, then posts.
- Create: "Create your List", "Step 1 of 2", grey 137 dp banner with a camera icon, Name, Description, a Private switch ("When you make a List private, only you can see it."), and a Create pill at the bottom right, disabled until named. None was created, so step 2 is **[X]**.

### Spaces
- Root-like page: avatar, "Search for a Space" field, bottom bar, purple `#7856FF` floating button with a microphone and plus.
- "Happening Now", "Spaces going on right now": cards with a gradient from `#2E42FF` to `#9762FA` and a darker lower part. Moving bars and LIVE, title, listener avatars with "N listening", then the host's avatar, name, "Host" chip and bio.
- "Get these in your calendar", "People you follow will be tuning in": 80 dp purple tile, purple time, title, "N going", and a bell-plus.
- Loading: grey-blue rounded cards with bars. No Space was joined, so the room and mini player are **[X]**.

### Creator Studio
Web page with a centred native title and no bottom bar. Programs: Original Content Rewards and Subscriptions, both "Ineligible" here. Tools: Analytics, Creator Academy. Support: Contact support, Learn more.

### Others
- **Automate work** leaves X and opens a separate installed app, Grok Bot. This was not expected. It was left at once with nothing tapped.
- **Help Center** was not opened, because it could launch another app **[X]**.
- **Jobs** has no entry in the drawer, the bottom bar or Settings on this account.

## 14. Settings and privacy

Screenshots: `13-settings-root-dark` to `25-set-spaces`, `220-set-location-info` to `225-set-content-languages`.

### Look
- Root: Back, title, a "Search settings" field, then rows on a 56 dp pitch: icon 20 dp at x 26, label 16 sp at x 64, optional grey value, chevron.
- A row with a chevron opens a page. A row with **three grey dots** opens a floating card on the same page. A row with a switch acts at once.
- Cards with several switches end in a full-width black **Done** pill. Choice cards have black radios.
- Footer: version, and "New version available" with "Update" when there is one. The list fades at the bottom edge.
- Switch 52 x 32: accent with a white knob when on, grey outline with a grey knob when off.
- Some pages are web pages inside the native frame. They show an X logo, a spinning arc and "Loading..." and look slightly different: Apps and sessions, Delegate, Your X data, Content languages, Subscription.

### Tree
The page order is the app's.

1. **Account** (value: handle) > Your account
   - Account information: Username, Phone, Email, Country, Tags (Automation; Parody, commentary and fan account), Log out (red)
   - Change your password · Download an archive · Deactivate your account (none opened)
2. **Security and access**
   - Security: Two-factor authentication, ID verification, Additional password protection (none opened)
   - Apps and sessions (web)
   - Connected accounts: each provider with Connected and Disconnect
   - Delegate (web): switch to allow invites, Accounts delegated to you, Members you've delegated
   - Parental Controls: introduction and "Get started"
3. **Privacy and safety**
   - Audience and tagging: Protect your posts, Protect your videos, Photo tagging (Anyone)
   - Your posts: switch to mark your media as sensitive
   - Content you see: Sensitive media ("Display media that may contain sensitive content"), Explore settings
   - Mute and block: Blocked accounts, Muted accounts, Muted words (with "Add muted word"), Muted notifications
   - Discoverability and contacts: found by email, by phone, sync contacts, Remove all contacts
   - About your account: Account based in, location display, proxy notice, Report a problem
   - Data sharing and personalization: Ads preferences, Inferred identity, Location information (places you've been, approximate location, Explore settings), Data sharing with business partners (extra sharing, YouTube inline playback), Grok & Third-party Collaborators, Link sharing, Your X data (web: Account, Account history, Apps, devices & information, Account activity, Interests and ads data, Download archive)
   - Privacy center · Privacy policy · Contact us
4. **Notifications**
   - Filters: Quality filter; Muted notifications from people you don't follow, who don't follow you, with a new account, with a default photo, without a confirmed email, without a confirmed phone
   - Push: Posts from people you follow; Mentions and replies, Reposts, Likes (menus); Photo tags; New followers; Contact joins X; Direct Messages; Message reactions; Recommendations; Broadcasts & Spaces; Other live broadcasts; News; Sports; First look at new features; Crisis and emergency alerts; Ads campaigns
   - Email: master switch, then groups for your activity, your network and X
5. **Subscription**: web paywall
6. **Timeline**: Open external links ("With in-app web browser", "With external browser"); With context switch, on ("Show the post alongside the linked page.")
7. **Chat**
   - Notifications: Enable push notifications for Chat only
   - Message requests: Allow requests from (Everyone)
   - Audio and video calls: enable switch, Always relay calls, Allow calls from (People you follow)
   - Change passcode (not opened)
   - Data usage: Photos, Videos, Documents (Wi-Fi & Cellular), Upload Quality (Standard)
   - Storage: Keep media (30 days), sizes per type, Clear Media, Reset Chat
   - Chat history: Download all chats, Choose chats, Archived chats
   - Privacy features: Send read receipts · Home screen widget · Troubleshooting: Enable Debug Logs
8. **Explore**: Show me funny Grok stories, Show me local content, Explore Locations, Sports, Add X News Highlights widget
9. **Spaces**: Show Spaces to followers, Manage scheduled Spaces
10. **Accessibility**: a sample post with a five-stop font size slider (middle by default), Reduce motion (off), Video autoplay (Mobile data & Wi-Fi, Wi-Fi only, Never), Sound effects in Spaces (on), Accessibility at X
11. **Appearance**: "Manage your color and background. These settings affect all the X accounts on this device.", Theme, Color
12. **Languages**: Content languages (web list, English names with native names, Done at the top right)

Muted accounts, empty: "Muted accounts", "Posts from muted accounts won't show up in your Home timeline. Mute accounts directly from their profile or post."

## 15. System behaviour

### Back
- Back first closes the keyboard, then a sheet or dialog, then the page. In a two-step card it returns to the first step.
- Back on a drawer page returns to the page the drawer was opened from. Back on Home leaves the app.
- A tap on the selected bottom tab from a pushed page goes straight to that tab's root.
- Returning to a list restores its position exactly.

### Links in
`https://x.com/<handle>` and `https://x.com/search?q=...` open natively. The search text and tabs are filled in. Other link types and links that start the app from closed are **[X]**.

### In-app browser
Screenshots: `189-inapp-browser` to `192-browser-post-expanded`.

- Full-screen web page under the status bar, with no top bar and no bottom tab bar.
- Controls float near the bottom: round white X, a pill with the domain and dots (Open in browser, Copy link), Reader mode, Refresh.
- Beneath sits a rounded sheet with the post that held the link: drag handle, author, Follow, dots, two lines of text, action row with counts. This is the "With context" setting.
- Scrolling the page shrinks the sheet to its action row and hides Refresh. Dragging the handle brings it back. Dragging it fully open was not achieved **[X]**.
- System Back closes the browser and returns to the same place in the list, whatever page is showing **[I]**.

### Links out
Share via... opens the Android share sheet with the subject "X". The shared text is presumably the post's link **[I]**.

### Loading, empty and error
- **Post skeleton** (`223-set-muted-accounts`): no shimmer visible in a still. Fill `#F7F8F9` on white. 48 dp avatar circle, two header bars, two to four text bars of falling width, sometimes a 334 x 197 media block with 12 dp corners, and **four** action dots evenly spaced. Hairlines between rows are already in place.
- Spinner: a single dark arc about 24 to 32 dp, centred, for pages and web views.
- Empty pages: heavy title of about 26 sp, left-aligned at x 24, grey sentence under it, no illustration. Chat, Calls and Requests use their own cards.
- Image placeholders are flat tinted blocks.
- **Offline and error states were not seen [X].** Showing them needs airplane mode or Wi-Fi off, which are phone settings outside this session's permission.

### Rotation
The phone was held upright and could not be turned. While X was in front, Android reported a portrait request, so the app is probably portrait only **[I]**. The exception is a landscape video in full screen, which was seen forcing landscape.

### Motion and haptics
Recording was unavailable. Every duration, easing curve and haptic is **[X]**. Stills caught rolling digits on counts and the burst on Like. The slide directions of sheets, the drawer and the bars are **[I]**.

## 16. The 15 most common journeys

1. **Read the feed.** Open X > Home, For you > scroll (bars hide) > scroll up a little (bars return) > next pages load alone.
2. **See new posts.** Blue dot on Home or the accent pill with avatars > tap either > list jumps to the top with new posts.
3. **Open a post and its replies.** Tap the row > post detail > scroll > "Show replies" expands in place > Back restores the feed position.
4. **Like, bookmark.** Tap the heart: pink, burst, count rolls. Tap the bookmark: accent, toast with "Add to folder". Tap again to undo.
5. **Repost or quote.** Tap Repost > card > Repost (green, count rolls) or Quote (composer with the post attached) > tap again > Undo Repost.
6. **Reply.** Post detail > floating reply bar > type > Reply. Or the Reply icon in the feed > reply composer.
7. **Write a post.** Floating button > type > Post > composer closes > toast "Your post was sent" > View post.
8. **Watch videos.** Video plays muted in the feed > tap for the player with sound > swipe up for the next > Back.
9. **Look at photos.** Swipe the carousel or tap a photo > viewer with dots > swipe sideways, double tap to zoom > swipe down to close.
10. **Search.** Explore tab > field > type > suggestion or keyboard Search > Top, Latest, People, Media, Lists > filters icon to narrow.
11. **Check trends.** Explore tab > Explore, Trending, News, Sports > tap a story or trend > posts.
12. **Visit a profile and follow.** Tap an avatar or name > profile > Follow > bell to choose alerts > tabs for Posts, Replies, Videos.
13. **Check notifications.** Bell with a badge > All, Mentions, Verified > tap a row > post detail inside that tab.
14. **Send a message.** Chat tab > conversation > type > accent arrow > "Sending", then "Seen". Or the floating button > New message > person.
15. **Find saved posts.** Avatar > drawer > History > Bookmarks or Likes > tap a post.

## 17. Screen map

| Screen | Reached from | Leads to |
| --- | --- | --- |
| Home | app start, Home tab | post detail, profile, viewer, player, composer, drawer, Timelines, Follow page |
| Snooze topics / Sort by | tapping the selected Home tab | Manage timelines |
| Timelines | "+" on Home, Manage timelines | pin, unpin, reorder |
| Follow page | person-plus on Home | profile |
| Drawer | avatar on any root page (an edge swipe was not tried **[X]**) | everything in section 13, Settings, Accounts card, Dark mode sheet |
| Accounts card | drawer dots, long press on Home | add or switch account |
| Post detail | any post row, notification, link | engagements, profile, viewer, reply composer, Grok |
| Post Engagements | View quotes, long press on Repost, View Post Interactions | quotes, profiles |
| Composer | floating button, Quote, Reply, Expand on the reply bar | Drafts, GIFs, schedule, audience, poll, disclosure |
| Drafts | composer, long press on the floating button | composer |
| Photo viewer | any photo, avatar on a profile | menu, share, reply |
| Video player | any video | next video, full screen, docked window, Go to Post |
| Profile | avatar, name, mention, link, drawer | follow lists, edit profile, about, search posts, message |
| Following / followers | counts on a profile | profiles |
| Explore | Explore tab | search, news story, trend results, Explore settings |
| Search | field on Explore, long press on Explore | results, profile |
| Search results | search, hashtag, trend, link | posts, people, lists, filters card |
| News story | Explore cards | posts about it |
| Notifications | bell tab | post detail, notification settings |
| Chat inbox | bubble tab | conversation, requests, chat search, chat settings, new message |
| Conversation | inbox, Message on a profile | conversation info, calls, attachments |
| Grok | Grok tab, Grok icon on posts and profiles | web content |
| History | drawer | posts |
| Lists > List page | drawer, profile menu | posts, members, create List |
| Communities > Community page | drawer, community name on a post **[I]** | posts, about |
| Spaces | drawer | a Space room **[X]** |
| Calls | drawer | schedule, new call |
| Article page | article card | profile, browser |
| In-app browser | link or link card | external browser, reply, repost, like |
| Settings tree | drawer | section 14 |
| Creator Studio, Premium | drawer | web pages |

## 18. Feature ranking

The ranking is a judgement from where the app places each feature **[I]**. It is not usage data.

| Feature | Rank |
| --- | --- |
| For you and Following, pagination, refresh, scroll restore | core |
| Post row with text, photos, video, quotes, link cards | core |
| Post detail and replies | core |
| Like, repost, quote, reply, bookmark, share | core |
| Composer with text, audience, photos | core |
| Profile, follow and unfollow | core |
| Search with Top, Latest, People | core |
| Notifications, badges | core |
| Photo viewer, video player | core |
| Day and Night theme | core |
| Trending and news in Explore | daily |
| Chat inbox and conversation | daily |
| Vertical swipe to the next video | daily |
| New posts pill, dot on Home | daily |
| Bookmarks and Likes in History | daily |
| Mentions typeahead, GIFs, drafts | daily |
| In-app browser | daily |
| Translation, community notes, polls | daily |
| Mute, block, report, not interested | daily |
| Long press on Repost, Share, tabs | daily |
| Pinned timelines, Lists | rare |
| Threads, schedule, poll creation | rare |
| Search filters, engagement pages | rare |
| Edit profile, account switching | rare |
| Communities, Spaces, Articles | rare |
| Grok chat, Premium, Creator Studio, Calls | rare |
| Docked video, offline video, 4K load, Reader mode | rare |
| Most of Settings | rare |

## 19. Catches

Layout
- **Several photos are a sideways carousel, not a 2 x 2 grid.** The row runs to the screen edge.
- The Media tab in search and Photos on a profile are normal post rows, not grids.
- The link card title sits inside the picture. "from domain.com" is below it.
- The view count is missing in feed rows and present in post detail. Bookmark counts work the same way.
- Bookmark sits in the row between Grok and Share. Grok moves to the top bar in post detail.
- Tab indicators are black or white and as wide as the whole tab. They are not blue and not text width.
- There is no Dim theme.
- Profile tabs show a label only when selected. So do several other tab strips.
- The reply bar floats above the bottom bar, so post detail has three layers at the bottom: list, capsule, bar.
- The floating button moves down 56 dp when the bar hides. A tap where it used to be then hits something else.
- Business avatars are rounded squares, in rows as well as on profiles.

Behaviour
- Toasts come from the top and block taps on the top bar.
- Like and repost show no toast. Bookmark does.
- Tapping the selected tab does different things: scrolls up on the bottom bar, opens a card on For you, Following, Communities Home and profile tabs.
- Home collapses its tab strip with the top bar. Explore, search results and profiles keep their tabs pinned.
- The Post pill stays enabled past the character limit.
- A thread saved as a draft becomes one row per post.
- "Save post?" offers only Delete and Save, with no Cancel.
- "Delete" is black in the delete-post dialog and red in the drafts dialog.
- A new post is not added to the top of For you.
- Playback speed is remembered for later videos.
- Zooming a photo hides the controls, and they stay hidden after zooming out.
- Closing the viewer after a swipe does not move the carousel.
- In the player a horizontal video needs the full-screen button for landscape.

Content
- Other people's likes cannot be seen anywhere. Your own are under History, not on your profile.
- Bookmarks are called History in the drawer, yet the toast says Bookmarks.
- Your own new poll shows results and no buttons.
- An ad has "Ad" where the time belongs. In post detail it sits beside the Follow pill.
- The Subscribe pill can replace Follow in post detail.

Chat
- Chat looks like a different app: floating controls, translucent popups, no top bar in a conversation, and the bottom bar stays.
- The quick reaction order changes with use.

Leaving the app
- Automate work opens another app.
- Photos in the composer opens the Android file picker on Android 11.

## 20. Not covered

| Item | Reason |
| --- | --- |
| Durations, easing, haptics | no screen recording, haptics cannot be read |
| Offline and error states | needs phone settings outside this session |
| Rotation of normal pages | the phone could not be turned |
| Likes, reposts, follows, replies and mentions in Notifications | the account has none |
| Voter's view of a poll, "Reposted by" row, sensitive cover | none met, and a vote cannot be undone |
| Grok conversations | needs a lasting account link choice |
| Password, two-factor, ID verification, passcode, deactivate, disconnect | account safety rules |
| Camera, Live, photo cropping, ALT editor | needs camera or personal photos |
| Joining a Space or Community, creating a List, calls, voice notes | would involve other people |
| Bookmark folders, Premium features | not opened, or not available on a free account |

## Home after a break and after a refresh

Seen in 12.54.3 on the same phone, 26 December 2026.

- **[O]** Coming back after about a minute keeps the place. New posts wait behind a pill at the top.
- **[O]** After the process ended, opening the app online starts at the top with new posts. The place is lost.
- **[O]** Pulling to refresh replaces the list. Nothing offers the old one back.
- **[O]** The first opening after a long break showed older posts first, with a "Scroll to top" pill.
- **[X]** Opening the app without a connection.
