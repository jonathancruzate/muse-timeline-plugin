# Muse Timeline — Device Assistance plugin for Google Maps Timeline export

Built 2026-12-03 at Jonathan's order ("Create a device Assistance plugin apk to do this automatically"), as the automation front end for the `custom.google-maps-timeline` connector built the same day.

## Why it has to work this way

- There is no Timeline API and no app-readable Timeline store. Since Google's Dec 2024 to Jun 2025 migration, Timeline data lives in Google Play services' private storage on the phone. No Android app can read it, regardless of permissions.
- The only way data leaves the phone is the user-facing export: Settings > Location > Location services > Timeline > Export Timeline data (or Google Maps > Your Timeline > Location & privacy settings > Export Timeline data), which writes a JSON file through the system file picker.
- So the plugin automates that export through its own accessibility service, then uploads the file to Muse's VM, where the connector imports it. "Automatic" is real but bounded: the export driver needs an unlocked, interactive screen, so scheduled runs happen on unlock (USER_PRESENT), never while the phone is locked.

## The plugin

- Package `com.jonathancruzate.metamusetimeline`, label **Muse Timeline**, v1.0.0 (code 1), minSdk 29 / targetSdk 35, framework-only raw build (`app/build.sh`, the Duo/Buds pattern), signed with the Muse family keystore (cert SHA-256 `4dcb45fa…7236`, asserted by build guards).
- Build of record: `app/Muse-Timeline-1.0.0.apk`, 50,846 bytes, SHA-256 `1c0332e48565a84727d55626d3976517756bf9d617401b610f3b290f71c0fd33`. Guards passed: 23 app classes in dex, no AndroidX, no LAUNCHER category, family cert match. Badging verified: no launchable activity (plugin drawer rule, Jonathan 2026-11-22: plugins never appear in the app drawer; managed from Device Assistance > Plugins).
- Components:
  - `MainActivity` (OPEN_SETTINGS only): the one-time setup screen (folder grant, accessibility enable, upload URL/token, auto-export toggle) plus status, log tail, and Export / Upload / Sync buttons.
  - `TimelineA11yService`: the export driver. State machine with per-step deadlines; taps only nodes matching the step's candidate labels (Export Timeline data; intermediates More options / Location and privacy settings / Location services / Timeline / Settings, each at most once; Continue/Export; Save in the system picker); then waits for a new, size-stable JSON in the granted folder. Any miss aborts with a typed error (`node_not_found:<step>`, `screen_locked`, `launch_failed`, `export_timeout`, …) plus a sample of visible UI labels for diagnosis. It never taps an unrecognized node.
  - `TimelineService`: foreground service; host command endpoint (signature-level COMMANDS permission) and the auto-export watcher (on unlock, if enabled and due, one export+upload; default interval 3 days, default OFF until Jonathan enables it).
  - `TimelineCommandActivity`: no-UI trampoline with the family command contract ({op, arg, nonce, reply PendingIntent} → {nonce, ok, out, error}). Ops: `timeline_status`, `timeline_export`, `timeline_upload`, `timeline_sync`.
  - `FileProbe`: DocumentsContract scan of the granted folder for Timeline JSON, copy-to-cache with SHA-256.
  - `Uploader`: streams the file to the VM endpoint with token + SHA-256 headers.
  - `BootReceiver`: restarts the service after reboot.
  - All store writes are `commit()` (the Duo plugin's 2026-11-22 apply()-loss lesson).

## The server side (VM, live)

- `timeline-upload-serve.service`: `~/workspace/custom-connectors/custom.google-maps-timeline/server/timeline_upload_server.py` on 127.0.0.1:8799. POST /upload only; token check (constant-time, token at `hidden_files/upload-token.txt`, mode 600, never logged); SHA-256 verification; format validation; save to `hidden_files/incoming/` (600); import via the connector CLI; record `hidden_files/last-upload.json`. GET /health is the only other route.
- `timeline-upload-tunnel.service`: reverse SSH tunnel binding the box tailnet address `100.85.53.70:8799` to the VM port, the da-apk-serve pattern. The plugin's default upload URL is `http://100.85.53.70:8799/upload`; the manifest's network security config permits cleartext to that one address only.
- Verified 2026-12-03: both services active; /health OK locally and through the tunnel address from the box; a synthetic Timeline.json upload with a bad token was rejected (403 bad_token) and with the real token was accepted, SHA-verified, imported by the connector, and answered correctly by `timeline at`. The synthetic data was then wiped (DB, incoming file, status) so no test data pollutes the real history.

## Setup (one time, on the phone)

1. Install the APK (Muse-led when the phone is on the PC ADB lane; otherwise Jonathan taps the APK once).
2. Open Muse Timeline from Device Assistance > Plugins.
3. Grant the export folder: pick the folder you will save Timeline exports into (create one, e.g. `Download/Muse Timeline`, and use that same folder in the export's Save dialog).
4. Enable the accessibility driver: Settings > Accessibility > Muse Timeline export driver > On.
5. Upload token: provisioned by Muse over the PC ADB lane from the VM token file (the DA v1.41 provisioning pattern: read by an operator process directly from the file, typed by ADB, never through chat, argv, or logs), or pasted by Jonathan in the settings screen if he prefers.
6. Optional: turn on auto-export (every 3 days on unlock).

## Known limits / not yet proven

- NOT installed on any phone yet, and no on-device export run has happened. The first live proof is: install on the Fold8/S24+, do the one-time setup, run Sync now, and see the real export land in the connector (`timeline status` shows real coverage).
- Relay routing (`timeline_*` verbs through the DA command channel) needs a TimelineRouter in the DA core, the BudsRouter/DuoRouter pattern. That is a DA core build, not part of this plugin; until it ships, commands reach the plugin via its in-app buttons, its auto-export watcher, and direct family-signed intents.
- Google can change the Settings/Maps UI labels at any time; the driver fails closed with the visible-label sample so the fix is a candidate-list update, not a debugging session.
- Each device keeps its own Timeline: install and set up per device whose history is wanted.
