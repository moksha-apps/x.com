# X for Android

## Working agreements

- Start with [README](README.md) and [Contributing](CONTRIBUTING.md). Follow the pinned MStack guide when available, otherwise use the matching Moksha checkout’s `mstack/START.md`. Keep site decisions here.
- Keep website bookmark state separate from local folders and notes. Check account ownership before showing saved data. Preserve the prompt to resume an interrupted action.
- Leave `main` untouched. Normally start a short task branch from `origin/develop` in a separate Git worktree and open a PR into `develop`. Work directly on `develop` only for a small change the maintainer explicitly requests there. Ask before publishing unless the request already covers it. Never force-push.
- Run the smallest relevant check and report what you could not verify. Keep credentials, session data and personal content out of Git. Use synthetic data for writes.
- Add concrete follow-ups to [TODO.md](TODO.md) with enough context to resume and a clear way to tell when each is done. Update existing entries before adding duplicates.
