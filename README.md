# Muse Timeline

> **RETIRED on 2026-12-04.** This plugin was scrapped at Jonathan's order and is no longer installed or maintained. Its fixed-label export driver proved brittle against Google's current Timeline UI (final live run failed `node_not_found:find_export`). Timeline exports are now done by a Device Assistance driven automation: an agent walks the on-device export flow with DA screen control, screenshot-guided, pulls the file over ADB, and imports it into the Google Maps Timeline connector. Do not install these builds.

A Device Assistance plugin (`com.jonathancruzate.metamusetimeline`) that automates Google Maps Timeline exports on the phone and uploads them to Muse's VM, where the Google Maps Timeline connector imports them.

There is no Timeline API and no app-readable Timeline store: since Google's 2024 to 2025 migration, Timeline data lives in Google Play services' private storage. The only way data leaves the phone is the user-facing export, so the plugin drives that export through its own accessibility service, then uploads the resulting JSON for import. Scheduled runs happen on unlock, never while the phone is locked.

## Components

- `MainActivity`: the one-time setup screen (folder grant, accessibility enable, upload URL/token, auto-export toggle) plus status and Export / Upload / Sync actions. Opened from Device Assistance, never from the app drawer.
- `TimelineA11yService`: the export driver. A state machine with per-step deadlines that taps only nodes matching each step's candidate labels; any miss aborts with a typed error.
- `TimelineService`: foreground service; host command endpoint (signature-level COMMANDS permission) and the auto-export watcher.
- `TimelineCommandActivity`: no-UI trampoline with the family command contract. Ops: `timeline_status`, `timeline_export`, `timeline_upload`, `timeline_sync`.
- `FileProbe`: DocumentsContract scan of the granted folder for Timeline JSON, copy-to-cache with SHA-256.
- `Uploader`: streams the export file to the VM endpoint with token and SHA-256 headers.
- `BootReceiver`: restarts the service after reboot.

## Build

Framework-only raw build (javac/d8/aapt2, no AndroidX), the same pattern as the other Muse plugins:

```
app/build.sh
```

Signed with the Muse family keystore, shared with Muse Device Assistance; the build asserts the family certificate before signing. minSdk 29, targetSdk 35.

Full design notes: [DESIGN.md](DESIGN.md).
