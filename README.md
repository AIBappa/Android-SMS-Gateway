# Android SMS Gateway

Turn an Android device into an SMS gateway.

## How it works

SMS Receiving flow (SMS Webhook)

1. The app receives incoming SMS and (optionally) filters it.
2. It forwards messages to your configured server endpoint(s) as below.
   - Primary Receiver (Stream A): filtered and secured (X-secret) payloads.
   - Backup Receiver (Stream B): raw copy of every received SMS (no filters, no encryption).

## How to use

- Download APK from the releases page or build from source.
- Build the app with Android Studio (Gradle). No Firebase setup is required.
- Configure your server URL(s) in the app Settings.


## App Overview

The app provides two tabs:

### 1. Live Stream
Real-time view of SMS/USSD activity as it happens on the device.

### 2. Settings
Four configuration menus:

- **SMS Webhook** — Configure primary and backup receiver URLs, secrets, network timeout, and SMS filters (country codes, message prefix, message length).
- **Unified & System Logs** — Browse paginated audit logs of user actions and system failure/error logs; share or clear logs.
- **System Settings** — Set as default SMS app, manage inbox auto-delete/retention, configure live stream max entries and POST logging, disable battery optimization.

## API Documentation

- See the API spec at [Documents/API_Documentation.yaml](Documents/API_Documentation.yaml).

## License

Apache License 2.0 — see the `LICENSE` file included with the project.