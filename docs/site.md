# Which features the X website allows

Problem ID: x-applet
Problem: Build a new X applet from scratch on the Moksha platform
Spirit animal: 🦜 Parrot

These observations come from a signed-in mobile browser on 24 December 2026. The tables record the routes available then. Use the [spec](../SPEC.md) for current intent and the [checklist](../TODO.md) for open questions. A missing control in this sample does not rule out future support.

**Native** means the applet draws the screen. **Site** means the applet opens the website's own page. **Drop** means the control was missing in this sample.

## Reading

| Feature | Website route or operation | Decision |
| --- | --- | --- |
| For you, Following | `/home`; HomeTimeline, HomeLatestTimelineQuery | Native |
| Pinned topics and lists as Home tabs | pinnedTimelinesQuery | Native |
| Manage timelines | Sheet on `/home`: Pinned, Topics, Lists, Communities | Native |
| Post and replies, reply sort (Relevant, Recent, Likes) | TweetDetail | Native |
| Quotes and reposts of a post | `/<handle>/status/<id>/quotes`, tabs Quotes and Reposts | Native |
| Explore: Explore, Trending, News, Sports | `/explore/tabs/{for_you,trending,news,sports}`; explorePageQuery, genericTimelineQuery | Native |
| News story | `/i/trending/<id>` | Native |
| Search: Top, Latest, People, Media, Lists | `/search?q=…&f={live,user,media,list}`; SearchByRawQuery | Native |
| Search filters, Advanced search | `/search-advanced` | Native form that builds the query |
| Notifications: All, Mentions | `/notifications`, `/notifications/mentions`; NotificationsTimeline | Native |
| Bookmarks, bookmark search, Likes | `/i/history`, `/i/history/likes`; BookmarkTimeline, likesQuery | Native |
| Articles inside a post | Post detail | Native, falling back to the site for unknown blocks |
| Following Sort menu | Not found | Drop |
| Vertical video feed, video tab, auto-advance | None | Drop |
| Offline video | None | Drop |
| Spaces page | Only settings | Drop; a Space card opens its site page |

## People

| Feature | Website route or operation | Decision |
| --- | --- | --- |
| Profile: Posts, Replies, Reposts, Media | `/<handle>`, `/with_replies`, `/reposts`, `/media`; UserByScreenName and one timeline operation per tab | Native |
| Profile photo and header | `/<handle>/photo`, `/header_photo` | Native viewer |
| About this account | `/<handle>/about`; AboutAccountQuery | Native |
| Followers, Verified, Followers you know, Following, Affiliates | One route each; followersQuery, verifiedFollowersQuery, userFollowersQuery, followingQuery, affiliatesQuery | Native |
| Edit profile | `/settings/profile` | Native |
| Follow suggestions, Creators for you | `/i/connect_people`; connectQuery | Native |
| Follow, mute, block | Buttons on posts and profiles | Native |

## Acting and writing

| Feature | Website route or operation | Decision |
| --- | --- | --- |
| Like, repost, bookmark, and undoing each | Post buttons | Native |
| Not interested, mute conversation, add to Lists, activity | Post menu | Native |
| Report, Community Note, embed, analytics | Post menu | Site |
| Delete, pin, highlight, change who can reply | Own post menu | Native |
| Explain this post | Post button | Native if the answer can be read; site otherwise |
| Post, reply, quote, thread | `/compose/post` | Native |
| Photos, video, GIF, descriptions, tagging | Composer | Native; the photo editor is the site's |
| Poll, schedule, who can reply | Composer | Native |
| Drafts and scheduled posts | `/compose/post/unsent/drafts`; draftPostsQuery, scheduledPostsQuery | Native |
| Share: copy link, share through Android | Share menu | Native |

## Places

| Feature | Website route or operation | Decision |
| --- | --- | --- |
| Lists: yours, discover, search, one list, create, edit, members | `/<handle>/lists`, `/i/lists/<id>`, `/i/lists/create`; listsManagementQuery | Native |
| Communities: home, explore, topics, one community, join and leave | `/<handle>/communities`, `/communities/explore`, `/i/communities/<id>`; four communities queries | Native |
| Chat | `/i/chat` | X asks for the account holder's recovery PIN |
| Grok | `/i/grok`, which redirects | Site |
| Settings | `/settings` | Native root and applet settings; blocked, muted accounts and muted words native; every other page is the site's |
| Premium, Creator Studio, Business, Ads | Drawer links | Site |
| Article editor | `/compose/articles` | Site |
| Account switching, Log out | `/account/switch`, `/logout` | Site |
| Calls, dock | None | Drop |
