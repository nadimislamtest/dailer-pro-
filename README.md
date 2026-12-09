# Smart Dialer Pro — One UI-inspired upgrade

Native Android dialer companion built with Kotlin and Jetpack Compose / Material 3.

## Included in this upgrade

- AMOLED-style dark interface, light mode toggle and selectable accent colors.
- Home, Keypad, Contacts and Recordings bottom navigation.
- Call history filters and grouping of repeated calls by phone number.
- Contact search, Android speech-recognition contact search and T9 keypad matches.
- Functional keypad with long-press backspace, clipboard paste, add-number-to-contacts and SIM account selection.
- Contact detail deep-link to Google Contacts when installed, with Android Contacts fallback.
- Default dialer role request and Telecom InCallService entry point.
- Local spam list and assisted dialing country code.
- Recording library browsing and visible recording-attempt notification.

## Recording and Android limitations

Call recording is not universally available to third-party Android apps. This app attempts only the Android/OEM-authorized VOICE_CALL audio source. It does not fall back to ambient microphone recording, monitor other apps with Accessibility, or claim a recording succeeded when Android blocks audio capture. A successful recorder start does not guarantee both-party audio on every device. Follow local consent laws and test on the target device.

Dual-SIM account selection is provided through Android Telecom phone accounts. Availability and labels depend on the device and carrier. Contact edits, deletion, call-log deletion, import/export, and advanced recording controls depend on provider permissions and are not claimed as implemented in this version.

## Build

GitHub Actions builds both:
- app-debug.apk — standard installable debug build.
- app-release.apk — installable sideload build signed with the Android debug key for convenience. It is NOT a Play Store production signing configuration. Configure a private keystore before publishing.

Core calling, contacts and call history work offline after permissions are granted. Android system-owned screens and role/permission prompts remain controlled by Android.
