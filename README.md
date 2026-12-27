# ember-mobile

Native Android and iOS companion apps for Tirion's **Ember** zero-knowledge family status protocol ([`libember`](https://github.com/tirion-tools/libember) + [`ember-relay`](https://github.com/tirion-tools/ember-relay)).

Watch family devices running **Graphein** or **Hearth** from your phone, with instant (1–2s) urgent email and safety alerts and zero-knowledge privacy.

## How instant zero-knowledge alerts work

1. **Zero-knowledge relay:** Family devices encrypt short status summaries (`AES-256-GCM`) locally via `libember` and upload them to `https://ember.tirion.tools` (or your own `ember-relay`). Email subjects, senders, bodies, URLs, and file paths never leave the device.
2. **Content-free doorbell push:** When a watched device publishes an urgent (`red`) warning, it sends `X-Ember-Urgent: 1`. `ember-relay` fires an empty wake-up signal carrying **only** the opaque 32-hex `mailbox_id`:
   - **Android:** Delivered via **UnifiedPush** (works with `ntfy`, `NextPush`, `Sunup` — zero Google Play Services / zero Firebase required; works on GrapheneOS & F-Droid). The app wakes immediately, fetches `GET /v1/box/<mailbox_id>`, decrypts locally via `libember` + Android Keystore, and posts a high-priority local notification.
   - **iOS:** Delivered via APNs with `mutable-content: 1`. `EmberNotificationService` (`UNNotificationServiceExtension`) intercepts the ping, fetches `GET /v1/box/<mailbox_id>`, decrypts locally via `libember` + App Group Keychain, and displays the real alert text before iOS presents the notification.
3. **Gone cold detection:** Periodic background refresh (`JobScheduler` on Android, `BGAppRefreshTask` on iOS) acts as a fallback and notifies you when a watched device stops checking in past its configured threshold (6h / 24h / 48h).

## Repository layout

- `android/` — Native Android app (`com.tirion.ember`, minSdk 26, targetSdk 35), built directly with Android SDK Build-Tools (`aapt2`, `javac`, `d8`, `zipalign`, `apksigner`) and NDK + Cargo (`libember_ffi`) — zero Gradle/Maven downloads and zero Google Play Services.
- `ios/` — Native SwiftUI iOS app (`tools.tirion.ember`, iOS 16+) + `EmberNotificationService` (`UNNotificationServiceExtension`) + `EmberFFI.xcframework` build script + `project.yml` (XcodeGen).

## Build Android APK

```sh
# Optional: set LIBEMBER_DIR to a local libember checkout, otherwise build.sh fetches pinned v0.1.0
./android/build.sh --abi arm64-v8a
```

Run host JNI + loopback relay integration tests:

```sh
./android/test-host.sh
```

## Build iOS (macOS + Xcode)

```sh
./ios/scripts/build-xcframework.sh
cd ios && xcodegen generate
xcodebuild -project Ember.xcodeproj -scheme EmberApp -destination 'generic/platform=iOS Simulator' build
```

## Security and licence

Report security issues privately as described in [`SECURITY.md`](SECURITY.md). This repository is not accepting pull requests or issues at this time.

MIT ([`LICENSE`](LICENSE)).
