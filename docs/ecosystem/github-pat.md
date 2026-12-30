# GitHub access for issue reports

Source AI Reader works without GitHub access. Add an optional GitHub fine-grained personal access token (PAT) in **Settings → Ecosystem** to send issue reports to the Source Hub queue.

- Repository access: only `toniruffin27-wq/Source-Hub`.
- Permission: **Issues: Read and write**.
- Do not use a GitHub password.
- The token is encrypted with an Android Keystore key (`AES/GCM/NoPadding`) and is never written to settings JSON, logs, notifications or issue bodies.
- With no token, or while offline, reports stay in a local outbox and retry with backoff (1 minute, 5 minutes, 15 minutes, then 1 hour). A failed send makes one local warning notification per fingerprint.
- Reports never contain document text. The event is `IssueEvent` from [`schemas.json`](schemas.json), posted to `https://api.github.com/repos/toniruffin27-wq/Source-Hub/issues` with labels `issue-event`, `app:source_ai_reader` and `severity:<severity>`.
