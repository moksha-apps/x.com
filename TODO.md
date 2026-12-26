# Remaining verification

- [ ] Open Settings and privacy, Accessibility, then App shortcuts with TalkBack enabled. Check the spoken labels, focus order and focus after closing the dialog.
- [ ] With test data, start a diagnostic recording. Confirm the timer and Stop control stay visible across navigation, then stop and preview the report.
- [ ] Delete the test report and reopen the menu. Confirm the report actions disappear.

## Home timeline

- [ ] Restart with a saved timeline and a slow connection. Check the last posts and reading position before and after refresh.
- [ ] Switch test accounts and sign out. Confirm saved posts never appear under another account.
- [ ] Delay a refresh response and undo the refresh. Confirm a late response cannot replace the restored timeline.
- [ ] With test posts, check that a delayed like response preserves the correct heart and count. Delete a test post and confirm it disappears from every tab and stays gone after restart.

## Distribution

- [ ] When verifying Lite for distribution, repeat the menu and recording checks with the shared renderer.

## Page adapter

- [ ] Check the page adapter with strict TypeScript settings. Resolve the 26 implicit parameter types and one assignment mismatch found during the root migration.
