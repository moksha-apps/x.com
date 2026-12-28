# X for Android

Save a post with a private note, then find it later by searching for your own words. **Saved** keeps your folders and notes on this phone for the signed-in account. **Bookmark on X** is a separate action.

<p>
  <a href="docs/screenshots/saved.png"><img src="docs/screenshots/saved.png" width="238" alt="Saved posts with a private note about a river print and two folders under the printmaking post"></a>
  <a href="docs/screenshots/folders.png"><img src="docs/screenshots/folders.png" width="238" alt="Bookmark folders with colors, post counts and arrows to reorder Print studio and Weekend reading"></a>
  <a href="docs/screenshots/welcome.png"><img src="docs/screenshots/welcome.png" width="238" alt="Welcome screen with Moksha theme selected, Classic Light and Classic Dark options, and Sign in on x.com"></a>
</p>

*Android Layoutlib rendered these app screens in the Moksha theme using sample data. Tap an image to see it full size.*

## Save a post and find it again

1. Tap **Sign in on x.com**. Find a post you want to keep on your Home timeline.
2. Hold the bookmark icon under a post. Choose one or more folders, add a note like "Try this with the river print" and tap **Done**.
3. On Home, tap your avatar and open **Saved and likes**. On the **Saved** tab, search for "river print" to find the post, even if those words only appear in your note.

A tap on an empty bookmark icon saves the post on this phone. For public posts, the local copy can include a text excerpt and a link. It leaves out video. To choose a folder every time, turn on **Ask where to save** in **Save preferences**.

## Organize a thread or a group of posts

- In a post's menu, choose **Save posts from this thread** when available. You can review the author's public posts linked by direct replies. Only loaded posts appear, so the list can have gaps. Pick the posts and a folder, then tap **Save selected**. If the save stops, open **Saved**, choose **All** and review the unfinished selection.
- To file several loaded posts together, open a saved post's menu and choose **Select several**. Pick the posts, tap **Edit selected** and choose a folder. Tap **Undo** to take just the newly added posts out of that folder.

## Get back to your place on Home

If a refresh moves you past a post you were reading, tap **Undo refresh** before the button disappears. This restores the previous order and reading position without undoing any likes.

## For developers

[Moksha](https://github.com/nirvanacp/moksha) runs the signed-in website inside the applet. Native Kotlin screens display the timeline, conversations and saved posts. [The manifest](moksha.json) declares the browser context, feeds, actions and local service.

### What a bookmark saves

Local saves belong to the signed-in account. Deleting a folder keeps the saved posts. If a save stops partway through, the applet offers to resume it.

- [Bookmark actions](src/main/java/applet/BookmarkActions.kt) coordinate the website action and local filing.
- [Library](src/main/java/applet/Library.kt) checks account ownership and calls the bundled `library` service.
- [The page adapter](src/page/module.ts) supplies data to the [native screens](src/main/java/applet/).

### Home and account changes

[Saved Home](src/main/java/applet/SavedHome.kt) stores a bounded preview of the last settled For you or Following list. Only eligible public posts among the first 20 qualify. The encrypted file stays out of backups and expires within a day. Keep this preview separate from private feeds. A pending Like can change the displayed heart, but it must wait for a matching owner and fresh target before dispatch. Discard pending taps on account mismatch.

Undo refresh restores the previous order and the visible occurrence with its offset. Keep the latest content, deletions and confirmed actions. Hold newer arrivals for the next refresh. A late response must respect the current list and generation. Undo never reverses a website action.

See [site observations](docs/site.md) for route availability and [SPEC.md](SPEC.md) for the intended journeys.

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
