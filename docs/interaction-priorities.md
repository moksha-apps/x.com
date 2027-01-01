# X interaction priorities

This list ranks all 131 journeys in the December 28 design. Frequency is an estimate based on repeated actions in a session. Within each group, work that keeps a common action in the applet comes first. Keep working steps as regression checks. The [delivery checklist](../TODO.md) tracks implementation separately.

For each action, check the account and destination before acting. On return, check the result and the original reading position. Preserve unfinished work if the outcome is uncertain.

## What the phone comparison showed

The native Android app and the Dev applet showed the same signed-in account. Both offered Unfollow, Lists, Mute, Block and Report in a post's menu. In each app, Reply opened a focused empty editor with the submit button disabled. Back dismissed the keyboard first, then returned to Home. The applet's editor sent GIF, poll, scheduling and reply permissions to X.

The applet kept the visible posts and Following selection after visits to a profile and Explore. The profile showed a loading message across two observations before its Following button appeared. The automation tool took about 0.9 seconds to report a settled warm switch to Explore and 1.9 seconds to return Home. These timings include the tool's checks and do not measure rendering or first content. This pass made no account changes. It did not open the native repost chooser or submit any forms.

## Delivery order

1. Keep links to supported X destinations inside the applet. A search link should retain its words and filter. A list or community link should still work with tracking parameters. Check the host, preserve the external link preference and return to the originating row with Back.
2. Bind Repost and Undo to one post and the menu opened by its own button. Confirm the requested direction and the original post in X's response. Show a pending state on every copy and prevent a second tap from repeating the request.
3. Use the same follow state on posts, suggested people and profiles. Check the numeric account ID and the exact control before changing anything. Ask before unfollowing. Leave ambiguous states for review on X.
4. Check the first profile visit and the return to Home. Use known details only while the account and profile still match. Avoid loading the same page twice. Compare the same actions on the Dev build.
5. Keep replies, quotes and posts editable when review or submission fails. Verify the target, audience and send control before enabling a website write. Preserve a draft through Back and interruption.

For each change, run the existing checks and package the default Dev build. Confirm a successful write independently or keep the unresolved action available for review. Never repeat an uncertain request automatically.

## P0. Everyday actions and safe return

| Flow | User goal |
| --- | --- |
| 3.2 | Repost |
| 3.3 | Undo a repost |
| 3.7 | Follow the author from a post |
| 11.1 | Follow someone |
| 11.2 | Unfollow someone |
| 4.3 | Reply in place |
| 7.1 | Write and send a post |
| 7.8 | Quote a post |
| 7.9 | Reply on a full page |
| 3.1 | Like or unlike a post |
| 3.5 | Copy a link or share outside the applet |
| 15.1 | Save a post |
| 2.1 | Read and move between timelines |
| 4.1 | Open a post and read the replies |
| 4.2 | Read a thread |
| 6.3 | Watch a video |
| 8.3 | Search X |
| 9.1 | Read notifications |
| 10.8 | Send a message |
| 7.13 | Leave the composer and keep a draft |
| 1.1 | Sign in for the first time |

## P1. Frequent choices and corrections

| Flow | User goal |
| --- | --- |
| 2.7 | Follow suggested people |
| 8.8 | Find people to follow |
| 2.6 | Vote in a poll |
| 3.4 | Send a post in Chat |
| 3.6 | Say you're not interested |
| 3.8 | Mute an account |
| 3.9 | Block an account |
| 3.10 | Report a post, ad or account |
| 6.1 | Look at photos |
| 6.2 | Save or reuse a photo |
| 6.4 | Open a link and keep the post |
| 6.6 | Read an article |
| 7.2 | Mention someone or add a topic |
| 7.4 | Add photos or video |
| 7.7 | Write a thread |
| 7.14 | Open or delete drafts |
| 8.1 | Browse what's happening |
| 8.4 | Filter results |
| 8.7 | Search one person's posts |
| 9.2 | See fewer of one kind |
| 10.2 | Filter and tidy the inbox |
| 10.4 | Search chats |
| 10.6 | Start a chat |
| 10.10 | React to, reply to or manage a message |
| 11.7 | See followers and following |
| 11.8 | Look back at liked posts |
| 15.2 | Save to categories |
| 15.4 | Open and browse the library |
| 15.11 | Remove a post from saved |
| 15.14 | Search saved posts |
| 1.3 | Switch account |
| 1.6 | Sign out, and sign in again |
| 2.2 | Change the order of Following |
| 2.8 | See a sensitive photo or the original language |
| 4.4 | See who quoted or reposted |
| 5.6 | Delete a post |

## P2. Occasional tasks and preferences

| Flow | User goal |
| --- | --- |
| 2.3 | Pin a topic or list to Home |
| 2.4 | Reorder or unpin timelines |
| 2.5 | Snooze topics |
| 3.11 | Put someone on lists |
| 4.5 | Read hidden replies |
| 4.6 | Ask Grok about a post |
| 5.1 | Edit a post |
| 5.2 | Pin a post to your profile |
| 5.3 | Change who can reply after posting |
| 5.4 | See how a post is doing |
| 5.5 | Hide a reply, or act on the person |
| 7.3 | Post from another account |
| 7.5 | Add a GIF |
| 7.6 | Add a poll |
| 7.11 | Schedule a post |
| 8.2 | Tune a trend |
| 8.5 | Save or share a search |
| 8.6 | Clear recent searches |
| 9.3 | Allow alerts on the phone |
| 10.1 | Unlock chat |
| 10.3 | Delete a chat |
| 10.5 | Answer a message request |
| 10.7 | Make a group |
| 10.9 | Send a voice message |
| 10.11 | Delete a message |
| 10.12 | Change a chat's settings |
| 10.13 | See what was shared in a chat |
| 11.3 | Get alerts for one account |
| 11.4 | Look at a blocked account, or unblock it |
| 11.5 | Edit your profile |
| 11.6 | Share a profile or its QR code |
| 12.1 | Make a list |
| 12.2 | Find and follow a list |
| 12.4 | Change who is on a list |
| 13.1 | Find a community |
| 13.2 | Join a community |
| 13.3 | Post in a community |
| 13.5 | Listen to a Space |
| 14.1 | Ask Grok |
| 15.3 | Make a category while saving |
| 15.5 | Make a category in the library |
| 15.6 | Rename or recolour a category |
| 15.10 | Change one saved post |
| 15.12 | Work on several posts at once |
| 15.13 | Open a saved post that X no longer has |
| 15.15 | Bring over X bookmarks |
| 16.1 | Find and change a setting |
| 16.3 | Protect your posts |
| 16.4 | Mute a word |
| 16.5 | Unmute or unblock someone |
| 16.7 | Free up space |
| 16.8 | Report a problem with the applet |
| 1.2 | Add another account |
| 1.5 | Remove an account from this phone |

## P3. Specialized or provider-managed tasks

| Flow | User goal |
| --- | --- |
| 1.4 | Reorder accounts and set switching rules |
| 1.7 | Unlock an account X has locked |
| 4.7 | Rate a community note |
| 6.5 | Use a page's options |
| 7.10 | Add a place, a label or Grok's help |
| 7.12 | Change a scheduled post |
| 10.14 | Manage a group |
| 10.15 | Make a call |
| 12.3 | Pin a list to Home |
| 12.5 | Edit or delete a list |
| 13.4 | Leave, pin or share a community |
| 13.6 | Start a Space |
| 14.2 | Return to a past chat |
| 15.7 | Reorder categories |
| 15.8 | Move everything to another category |
| 15.9 | Delete a category |
| 15.16 | Save a copy as a file |
| 15.17 | Delete everything saved |
| 16.2 | Change your username |
| 16.6 | Take back contacts sent to X |
