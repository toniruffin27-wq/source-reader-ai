# Source AI Reader hardware test checklist — v1.4.0

Status: **not signed off on physical hardware yet**. Do not mark a release as hardware-verified until every box is checked on both tablets.

Target devices:
- Samsung Galaxy Tab A9+ 5G
- Samsung Galaxy Tab S11 (S11)

## Install and build
- [ ] Install the signed release APK on both tablets. Remove any older debug install first.
- [ ] Confirm the package is `ai.sourcereader.app`, version `1.4.0` (versionCode 6), and Android 8.0 or later.
- [ ] Confirm About shows the same version.
- [ ] Confirm no secret, token or GitHub PAT appears in logcat.
- [ ] Confirm the release APK is signed with the shared release certificate (SHA-256 `74e8ddb4…0683`).

## First launch and lock
- [ ] Fresh install opens on the lock screen. Default PIN `0110` unlocks it.
- [ ] Change the PIN to 6 to 12 digits. The old 4-digit PIN stops working.
- [ ] Five wrong PIN tries give a 30-second lock. The lockout stays after restart and grows on later failures.
- [ ] Lock now works from the app and from the lock screen.
- [ ] Unlock works in portrait and landscape on both tablets.

## Reading and voices
- [ ] Studio Eight speaks with airplane mode on from first launch.
- [ ] MUI and KAY download with progress, cancel and delete; SHA-256 check is shown.
- [ ] A corrupted or partial voice download is refused and can be retried.
- [ ] Paste, PDF, EPUB, DOCX, TXT, Markdown, HTML, link, photo and page OCR open or import.
- [ ] Document details show what cleaning removed.
- [ ] Research returns results from the online sources and queues one with a citation.
- [ ] Play, pause, sentence skip, chapter skip, 0.25× to 4× speed, sleep timer and word highlight work.
- [ ] Voice design, cast, pronunciation rules, bookmarks, highlights, notes and clips save and reopen.
- [ ] Export M4A/WAV works and plays in another app.
- [ ] Export library backup to a JSON file and confirm the file contains the library records. Check the restore path on a clean install if available.
- [ ] Home-screen widgets for paste, continue, playback and shelf work after reboot.
- [ ] High contrast, font picker, line spacing and reduced motion settings apply on screen.

## Ecosystem and network
- [ ] Settings → Ecosystem explains the fine-grained PAT. The token is masked after save and can be removed.
- [ ] With a token, a test issue report reaches Source Hub Issues with labels and no document text.
- [ ] With no token or no network, reports stay in the local outbox and retry later.
- [ ] Notification permission can be denied without blocking reading. Alerts work when allowed.
- [ ] Plain HTTP to a LAN or public address is refused. Loopback `127.0.0.1` works for a local test server.
- [ ] Optional voice bridge starts with `node --env-file=.env index.mjs` and `/health` answers.

## Accessibility and tablet layout
- [ ] TalkBack reads lock controls, Home actions and the player bar in a sensible order.
- [ ] Large font and display size do not hide buttons or cut off text.
- [ ] Multi-window and tablet landscape layouts keep all controls usable.
- [ ] Keyboard and S Pen work on fields and list items on the S11.

## Sign-off
- [ ] Both tablets pass every section above.
- [ ] Checklist date and tester name are added to the release notes.
