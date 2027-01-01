# X for Android

Read X, write drafts and keep posts with private notes. **Saved** belongs to the signed-in account on this phone. **More** in the post menu reveals **Add to X bookmarks**. This changes the bookmark on X separately. It leaves the local copy and its note alone.

<p>
  <a href="docs/screenshots/saved.png"><img src="docs/screenshots/saved.png" width="238" alt="Saved posts with a private note about a river print and two folders under the printmaking post"></a>
  <a href="docs/screenshots/folders.png"><img src="docs/screenshots/folders.png" width="238" alt="Bookmark folders with colors, post counts and arrows to reorder Print studio and Weekend reading"></a>
  <a href="docs/screenshots/welcome.png"><img src="docs/screenshots/welcome.png" width="238" alt="Welcome screen with Moksha theme selected, Classic Light and Classic Dark options, and Sign in on x.com"></a>
</p>

*These earlier Layoutlib examples use sample data. The current app calls folders categories. Choose a theme after sign-in under Settings, Accessibility and display, Theme. The launch background can appear before that choice loads.*

## Save a post and find it again

1. Tap **Sign in on x.com** and open Home.
2. Hold the Save icon under a post. Pick or create categories, choose **Add a note**, type a reminder and tap **Save note**. Confirm the category selection to store the post.
3. Tap your avatar and open **Saved**. Search for words in the note, the post or the author's name.

Tap an empty Save icon for a one-tap save. **Saved settings** lets you set a usual category, ask for a category every time or offer to add the bookmark on X. Notes stay here unless you include them in an exported file.

- Open an eligible post, expand **More** in its menu and choose **Save the whole thread**. Review the loaded public posts connected by the author's replies. There can be gaps. Select posts and a category, then confirm the count. Review an interrupted save in Saved.
- Hold a saved row or choose **Select more** in its menu. Pick the posts, choose **Change categories** and tap **Done**. Removing a category keeps its posts. Removing a saved copy also removes its note.

## Reading and writing

- Swipe between Home timelines. Following can sort the rows loaded so far. Tap **Undo refresh** while available to return to the previous order and reading position. If a pin loses its posts after conflicting replies, reopen the tab or reload Home.
- Searching a loaded timeline stays local. General search can send words to X for suggestions before you submit. Saved searches stay on this phone. In a post draft, tapping the lookup row sends one name or hashtag.
- Save a draft before leaving. Startup can reopen interrupted work. Text still in the keyboard or awaiting storage can be lost. For a reply, choose **Copy and open X**. Check the post, account and audience, then paste into the empty field and finish on X. **Review on X** can prefill a plain text draft without the clipboard when the site confirms the target, audience and empty form. If a check fails, choose whether to copy or return to your draft. Keep the draft if you are unsure whether it went through.
- You can draft a poll and choose who can reply here. Review the choices before leaving. Only the post text is copied. Apply the poll and reply settings on X before posting.
- Start a draft in a joined community or choose one above your text. Review the community before copying your words. Check the destination and publish on X.
- For a single new post, tap the clock to pick a day, time and time zone. **Set** keeps the time in the draft. **Schedule** leads to review. Finish on X and check **Scheduled** for the result.
- Tap the heart to like or unlike. An explicit **Add to X bookmarks** or **Remove from X bookmarks** changes X alone. While X answers, another tap cannot repeat the change. For an uncertain result, open **Not confirmed by X** in Settings and review the post.
- In Chat search, choose **Messages** before typing to search loaded messages and inbox previews on this phone. Tap a message to jump to it. Other filters can send search terms to X for matching chat names.
- Use **Share** for **Copy link**, **Share via…** or several chats. Select the recipients and add a note. **Review in Chat** opens one conversation at a time. Check the recipient, paste the copied text and send on X. Returning asks which chats to keep in your selection.
- Tap the repost icon and choose **Repost** or **Undo repost**. The applet checks that X's menu belongs to that post. If it cannot verify the choice, it offers **Open post** instead. Check an uncertain result under **Not confirmed by X** before trying again.
- On a public profile, a suggested person or a post menu, choose **Follow**. Tap **Following** and confirm to unfollow. The applet checks the person and button before a change. Protected accounts and unverified controls can require a visit to X. Opening a page can affect read status. Returning does not confirm success.
- From a profile menu, choose **Show QR code**, then **Share** or **Scan one**. Choose the original 528 × 528 PNG made by this applet, up to 1 MiB. Check the handle before opening the profile. The file stays on your phone.
- Videos start muted. The speaker can turn sound on. After an interruption, scroll or tap for silent list playback. In the player press Play, then Speaker if needed. An explicitly opened small player can continue across tabs. A download can stay pending until the last permission check. See [known playback issues](TODO.md#1-keep-playback-safe-and-recoverable).

## For developers

[Moksha](https://github.com/nirvanacp/moksha) runs the signed-in website inside the applet. Native Kotlin screens display the timeline, conversations and saved posts. [The manifest](moksha.json) declares the browser context, feeds, actions and local service.

### What a bookmark saves

Local saves belong to the signed-in account. Deleting a category keeps the saved posts. If a save stops partway through, the applet offers to resume it.

- [Bookmark actions](src/main/java/applet/BookmarkActions.kt) separate local filing from a requested [change on X](src/main/java/applet/Actions.kt).
- [Library](src/main/java/applet/Library.kt) checks account ownership and calls the bundled `library` service.
- [The page adapter](src/page/module.ts) supplies data to the [native screens](src/main/java/applet/).

### Home and account changes

[Saved Home](src/main/java/applet/SavedHome.kt) stores a bounded preview of the last settled For you or Following list. Only eligible public posts among the first 20 qualify. The encrypted file stays out of backups and expires within a day. Keep this preview separate from private feeds. Hide private rows and personal marks when account proof lapses.

Undo refresh restores the previous order and the visible occurrence with its offset. Keep the latest content, deletions and confirmed actions. Hold newer arrivals for the next refresh. A late response must respect the current list and generation. Undo never reverses a website action.

See [site observations](docs/site.md) for route availability and [SPEC.md](SPEC.md) for current behavior.

## Build the Dev APK

The Kotlin feeds require a Moksha checkout that includes `Session.observeObjects` from commit `3d0645c3`.

Use a prepared Moksha checkout, Go, JDK 17 and Android SDK 37. Set `ANDROID_HOME` to the SDK and `MOKSHA_HOME` to the platform checkout. Build local packages there with `npm run build:local`.

### Prepare the bookmark service

Clone [Generic bookmarks](https://github.com/moksha-apps/servelet.generic-bookmarks) once into a separate directory. Set `MOKSHA_SERVELETS_DIR` to the repository root containing `bookmarks/`. From the applet root, a fresh setup looks like this.

```sh
export MOKSHA_SERVELETS_DIR="$HOME/moksha-bookmarks"
git clone https://github.com/moksha-apps/servelet.generic-bookmarks.git "$MOKSHA_SERVELETS_DIR"
git -C "$MOKSHA_SERVELETS_DIR" switch --detach 2bfa5dda92df6035be260908bfe0d289071e4949
```

Already have a checkout? Point the variable at a clean worktree at the revision in [the packaging script](tools/service.mjs). If the check fails, compare `git -C "$MOKSHA_SERVELETS_DIR" rev-parse HEAD` with the pin. Keep local service edits in another worktree. The build verifies the source before packaging the module and digest.

### Check and package

Run from this repository root. This applet uses the workspace CLI directly.

```sh
cli="$MOKSHA_HOME/cli/moksha/bin/moksha.mjs"
node "$cli" applet check .
node "$cli" applet prepare .
node tools/service.mjs
node "$cli" applet build .
```

Find the Dev APK in `build/outputs/apk/standalone/developer/`. If Gradle reports a missing or outdated service, rerun the preparation and packaging steps in order. [The Gradle check](build.gradle.kts) compares the embedded module, digest and source revision.

## Contributing

Start with [the contribution guide](CONTRIBUTING.md). See [project instructions](AGENTS.md) for local conventions and [open follow-ups](TODO.md) for work that still needs verification.
