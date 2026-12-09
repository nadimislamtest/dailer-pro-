# Smart Dialer Pro 1.8.0

Native Android dialer built with Kotlin and Jetpack Compose / Material 3.

## 1.8.0 changes
- Redesigned AMOLED keypad with a SIM selector, wide rounded number keys, large green call button and a compact number display.
- Cached T9/contact indexes remain memoized while digits change; contact reads continue on the IO dispatcher.
- Requests runtime permissions for contacts, call history, calling, SIM information, microphone recording and notifications when the app first opens.
- Opens Android's official Default Phone App role prompt after the initial permission request.
- Removed Shizuku SDK, provider, setup UI and unused accessibility-based call monitor. Call recording uses the microphone and does not require Shizuku or Wireless Debugging.
- Removed unused write-contact and write-call-log permissions.

## Call recording limitations
Recording uses the phone microphone and shows an ongoing notification. The remote caller may be quiet or absent when the phone is held to the ear; speaker mode may improve pickup. The app does not capture audio secretly or hide recording status. Follow local consent laws.

## Build
GitHub Actions builds debug and minified/resource-shrunk release APKs. The release APK is signed with the debug key for sideload testing, not Play Store distribution. Configure a private signing key before publishing.
