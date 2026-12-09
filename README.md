# Android SMS Gateway

Turn an Android device into a one-way SMS forwarder. Receives SMS on the phone and POSTs each message to your configured destinations. No server→device channel, no USSD, no outbound SMS.

## How it works

### Receiving flow

1. The app receives an incoming SMS.
2. It applies the universal filters (optional) — country-code allow-list and body-length allow-list. Alphanumeric senders (shortcodes) bypass the country filter.
3. It routes the message through two independent paths:

   - **Prefix Rule Webhook** — fires only if the SMS passes the filters *and* its body starts with the prefix of an enabled `PrefixRule`. If multiple rules match, the **longest prefix wins**. Each rule has its own URL and secret, sent verbatim in the `X-Secret` header.
   - **D1 Backup** — fires for **every** received SMS, unconditionally (if enabled). Includes a `device_id` and metadata (`filter_result`, `matched`, `prefix`) so you can see *why* each message was or wasn't routed, and replay historical messages if you add new prefix rules later.

4. Every event is written to the in-RAM **Live Stream** for real-time visibility. The buffer is capped (default 100 entries) and is wiped when the app is killed — it is a UI convenience, not a durable record. D1 is the durable archive.

**Nothing is sent server→device.** There is no WebSocket, no FCM, no inbound command channel. The only outbound SMS the phone can send are ones the user types into their normal SMS UI.

## How to use

- Download APK from the releases page or build from source.
- Build the app with Android Studio (Gradle). No Firebase setup is required. Local build command is PS>./gradlew clean assembleDebug
- Installation from local laptop to mobile via USB cable is possible. Connect USB cable and ensure developer options on mobile are enabled.
- `Android-SMS-Gateway\app\build\outputs\apk\debug> adb install app-debug.apk` (use `adb devices` to check mobile is visible before running this command)
- Configure your prefix rules and (optionally) D1 backup in the app Settings.
- Set the app as the **Default SMS app** in Settings → System so it can receive SMS broadcasts.
- Disable battery optimization for the app in Settings → System, otherwise aggressive OEMs may kill the app and incoming SMS will not be forwarded.

## App Overview

The app provides two tabs:

### 1. Live Stream

Real-time view of SMS activity as it happens on the device: `RECEIVED`, `FILTERED_<reason>`, `NO MATCHING PREFIX`, `ACK [<code>]` / `FAIL [<code>]` for each POST. Buffer is in-RAM only; wiped on app kill.

### 2. Settings

Four configuration menus:

- **Allowed Prefixes** — Configure prefix rules (each with its own webhook URL and `X-Secret`) and the universal filters (country-code allow-list, exact-length list) that gate prefix routing.
- **Auto-Delete** — FIFO cleanup of the phone's SMS inbox: enable/disable, max messages to retain, run interval (1–168 hours), and starting time. Oldest messages are deleted once the cap is exceeded.
- **D1 Backup** — Single webhook URL + secret for archiving *every* received SMS to Cloudflare D1 (requires a Cloudflare Worker that writes to D1). Includes a "Test D1 Connection" button.
- **System** — Default SMS app, battery optimization, Live Log settings (max entries, log-success toggle), Audit Log viewer (user actions like "changed secret", "added prefix rule"), and app info.

## API Documentation

- See the API spec at [Documents/API_Documentation.yaml](Documents/API_Documentation.yaml).

## What gets sent where

| Destination | Receives | Auth | When |
|---|---|---|---|
| **Prefix webhook** (one per rule) | Only SMS that pass filters and match that prefix | `X-Secret` header (per-rule) | On each matching SMS |
| **D1 backup** | Every received SMS, with `filter_result` / `matched` / `prefix` / `device_id` | `X-Secret` header | On each received SMS (if enabled) |

No R2 export, no audit-log upload, no live-log upload. The only thing stored durably off-device is D1. Everything else is on the phone.

## License

Apache License 2.0 — see the `LICENSE` file included with the project.
