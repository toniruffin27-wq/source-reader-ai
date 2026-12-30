# Source AI Reader privacy policy

Source AI Reader is a single-user reading app for Kate. It has no accounts, ads, analytics, or tracking.

## Data kept on this device

- Documents, cleaned text, bookmarks, highlights, notes, saved clips, reading positions, pronunciation rules, narrator settings and library backups live in app-private storage.
- Rendered audio is kept in the local audio cache. Its size limit is set in Settings.
- The bundled Studio Eight voice pack is part of the app. Other voice packs are downloaded only when you ask, checked with SHA-256, and stored on the device.
- The GitHub token is optional. If added, it is encrypted with an Android Keystore key (`AES/GCM/NoPadding`), masked in Settings and never written to logs, notifications, settings JSON or issue reports.
- App lock stores a PBKDF2-HMAC-SHA256 hash with a per-install salt, plus failed tries and lockout deadlines. It protects the screen; it does not encrypt the library.

## Network use

The app works offline with the bundled voice. It uses the network only when you do one of these:

- Open a link, page or research source.
- Search OpenAlex, Crossref, Semantic Scholar, arXiv, Europe PMC or Wikipedia, or download a link you paste.
- Download a voice pack or check for an update.
- Send a request to a voice server or language model that you configured in Settings.
- Send a GitHub issue report when you added a token for `toniruffin27-wq/Source-Hub`.

Remote traffic must use HTTPS. Plain HTTP is allowed only for loopback (`127.0.0.1`, `localhost`, `::1`). The app refuses plain HTTP to LAN and public addresses.

The optional voice bridge in `server/` runs on your own machine or server and uses your own settings. The research services and any server you add have their own privacy policies.

## Issue reports and alerts

With a GitHub token, the app can open an `IssueEvent` on Source Hub. Reports contain app version, severity, category, code, a short message and redacted technical detail. They never contain document text, secrets or the GitHub token. With no token or no network, reports stay in a local outbox. Notifications are optional.

## Permissions

- **Internet:** links, research, voice downloads and optional servers.
- **Notifications:** download, playback and issue alerts. Saying no does not block reading.
- **Wake lock and foreground media playback:** keep a reading session and playback controls active.
- **Camera, photos and files:** the app opens the system camera, photo picker or file picker only when you choose content to read or scan. No broad storage permission is requested.

## Deleting data

Uninstall removes the library, notes, saved audio, downloaded voices and settings. Export a library backup from Home or Settings before you uninstall. There is no server account to delete.

## Contact

This is a personal app for Kate. There is no sale or sharing of personal data.
