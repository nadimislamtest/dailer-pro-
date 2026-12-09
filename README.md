# Smart Dialer Pro 1.6.0

Native Android dialer built with Kotlin and Jetpack Compose / Material 3.

## 1.6.0 changes

- Call history groups entries by phone number while preserving every individual call record.
- Tap a grouped entry to open its complete recent call timeline, including call direction, missed status, date/time and duration.
- Swipe right on a call group to call back; swipe left to delete the group's call-log entries. Android may require the app to hold the default Phone role and grant call-log permissions before deletion is allowed.
- Missed-call groups display a red missed indicator.
- T9 matching precomputes normalized phone digits and contact-name T9 keys when the contact list loads, rather than rebuilding those values on every keypress.
- Recording Library now reads only the app-private `Android/data/<package>/files/Recordings` directory. It does not scan MediaStore, Downloads, Music, or other apps' recording folders.
- New recordings remain private to this app and are played/deleted inside the app. Android automatically removes app-private files when the app is uninstalled.
- Removed broad shared-audio read permissions because the private Recording Library no longer needs them.

## Call recording limitations

The recorder attempts only Android's `MediaRecorder.AudioSource.VOICE_CALL` source and displays a visible foreground notification. Many retail Android builds deny this source to ordinary third-party applications. Shizuku being connected does not grant the app privileged audio-capture permissions and does not override Android/OEM call-audio policy. No hidden microphone fallback, accessibility abuse, or platform bypass is used. If the source is rejected, the service reports recording unavailable and deletes the failed/empty file. A started recorder is not proof that both call parties are audible; verify on the target handset and follow local consent laws.

## Build

GitHub Actions builds debug and minified/resource-shrunk release APKs. The release APK is signed with the debug key for sideload testing, not Play Store distribution. Configure a private signing key before publishing.


## Version 1.7.0
- Compact keypad layout with a full-width call action and reduced spacing.
- Automatic microphone recording when a call connects, with a visible notification and an in-call Record/Stop control.
- Recording remains device-dependent; the remote caller may not be captured clearly by the microphone.
