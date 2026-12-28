# X for Android

Read the timeline, open a conversation and save posts using native Kotlin screens. [Moksha](https://github.com/nirvanacp/moksha) runs the signed-in website inside the applet. [The manifest](moksha.json) declares the browser context, feeds, actions and local service.

## What a bookmark saves

A tap saves the post on X. Add a folder or note and the applet keeps those details and a short excerpt on this device. They belong to the signed-in account. Removing a folder keeps its posts bookmarked. If a save stops partway through, the applet offers to resume it.

- [Bookmark actions](src/main/java/applet/BookmarkActions.kt) coordinate the website action and local filing.
- [Library](src/main/java/applet/Library.kt) checks account ownership and calls the bundled `library` service.
- [The page adapter](src/page/module.ts) supplies data to the [native screens](src/main/java/applet/).

## Home and account changes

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
