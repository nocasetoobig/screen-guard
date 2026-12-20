# Screen Guard for Google Voice

Does your screen turn back on during a Google Voice call? If your cheek mutes the call, opens apps or changes the brightness, Screen Guard can help you check what the proximity sensor and display were doing at the time.

**Version 0.1.2 is a diagnostic release for Android 10 and later.** It records sensor and display events. It does not block touches, change the call, record audio or control the screen. This is an independent project with no affiliation with Google.

[**Download Screen Guard 0.1.2 for Android**](https://raw.githubusercontent.com/nocasetoobig/screen-guard/main/downloads/Screen-Guard-0.1.2.apk) · [SHA-256 checksum](downloads/Screen-Guard-0.1.2.apk.sha256)

This APK uses an Android Debug signing certificate for testing. Export any reports you want to keep before switching to a build signed with another key, as Android may require uninstalling this build first.

<p>
  <img src="docs/setup.png" width="270" alt="Setup required with notification access needed and the optional shield off">
  <img src="docs/ready.png" width="270" alt="Ready for calls with both permissions allowed and sensors idle">
</p>

## Set it up once

1. Install Screen Guard and open it. Tap **Start check**. During the 15 seconds, cover and uncover the top of the phone. The label should switch between **Near** and **Far**. During the check, turn the display off with the power button, wait two seconds, then turn it back on and unlock. After the check ends, review the report for the sleep and display cycles. This checks event capture independently of Google Voice.
2. Tap **Notification access**, choose **Open settings** and grant Screen Guard notification access. Android gives notification listeners broad access. Only enable this if you trust the installed build.
3. Return to Screen Guard and check for **Ready for calls**. Leave Google Voice call notifications enabled. You can close Screen Guard and make your next call whenever you normally would.
4. After the call, wait a couple of seconds and reopen Screen Guard. Find the **Google Voice** report and tap its blue download arrow to export a CSV. Choose where to save it.

The notification row shows **Needed** until access is granted. **Allowed** means the permission is in place. If the banner says **Connecting**, Android has yet to connect the listener. The floating shield can stay **Off** without affecting call detection.

Keep the phone in its usual configuration during the call. If you notice an accidental tap, note roughly how long you had been on the call. That helps locate the event in the report. To stop automatic collection, revoke notification access in Android settings.

## Optional floating shield

Tap **Floating shield** and enable **Display over other apps** for Screen Guard in Android settings. Leave this off if you prefer to use the reports alone. Run the sensor check to preview the indicator. The shield uses a small, noninteractive window at the upper right and appears only during a call session or a manual check. It can stay visible if you switch apps mid-call. Some screens may suppress overlays.

| Color | Proximity status |
| --- | --- |
| Blue | Waiting for the first reading |
| Light green | The most recent reading was far |
| Dark green | The most recent reading was near |
| Orange | No reading arrived in the first five seconds. A late reading can still turn it green. |

## Read a report

The filename includes the start time in Unix milliseconds. The first column is elapsed milliseconds from the start of capture. Hardware samples and display callbacks use the same monotonic clock. Samples can arrive out of order. Sort numerically by `elapsed_ms` if needed.

| Event | Meaning |
| --- | --- |
| `device_sleep`, `device_wake` | Android broadcasts for transitions out of and back into interactive mode, recorded at receipt. These events do not identify what caused the wake. |
| `sample_*` | Display state and interactivity at startup, on callbacks, on each proximity change, on sleep and wake, and 350 ms after the last proximity or power event. |
| `summary_sleep_wake`, `summary_dark_on` | End-of-session flags for a sleep followed by a wake and an off or dozing display followed by an on display, respectively. |
| `near`, `far` | Initial proximity and changes. The x column contains the reported distance in cm. Some phones report just two values. |
| `display_on`, `display_off`, `display_doze` | Initial and changed Android display states. Other states are recorded by name. |
| `accel`, `gyro` | Three device axes in m/s² and rad/s respectively, at about 10 samples per second per sensor. |
| `unavailable_*`, `no_*_samples` | Sensor registration failed or no readings arrived. Check background restrictions and sensor availability. |
| `motion_limit` | The report reached 120,000 rows. Motion sampling stopped. Display and proximity changes continue. |
| `end_*` | Why capture stopped. A missing end row indicates an interrupted report. |

The initial display state is a baseline. To investigate a manually darkened screen lighting up at your cheek, compare sleep and wake events, near and far readings, and the reported display state. Android can stay interactive during proximity blanking. Sensor timestamps and callback delivery times differ, so timing alone cannot identify the cause of a wake.

A brief **far → display on → near → display off** sequence during the incident suggests that the phone lost proximity briefly. If the screen turns on while proximity remains near, investigate display handling. Android's reported display state cannot prove that the touchscreen accepted input while the panel was dark. Screen Guard never reads touch events.

## How automatic capture works

Android binds a notification listener after you grant access. It checks existing notifications when Android reconnects and responds to notification changes. There is no polling, boot receiver, permanent foreground service, wake lock or idle sensor sampling.

Android can deliver notifications from many apps. The listener immediately ignores other package names. Only notifications from `com.google.android.apps.googlevoice` qualify. The listener checks the ongoing call style on Android 14 and later, with fallbacks for ongoing call notifications and uncategorized or service notifications marked ongoing with actions in communication mode. Notification changes during connection can briefly overlap. Capture ends 1.5 seconds after the last matching notification disappears. A three-hour timeout limits stale sessions.

Call detection is heuristic. Different Voice versions, carrier calls, disabled notifications, power management and Android background sensor restrictions can cause missing or incomplete reports. Legacy notifications may include dialing or ringing time. If a call is missed, check that access is still enabled and that Google Voice displayed an ongoing call notification.

## Privacy

The optional floating shield requires special permission to draw over other apps. The app requests no network, microphone, contacts, call log, accessibility or storage permissions. Notification text, contact names, numbers and notification keys are never written to reports. The eight newest reports, including sensor checks, stay in the app's private no-backup directory. **Delete saved reports** removes completed reports from the app. Exported copies remain wherever you saved them.

Start times, duration and movement can be sensitive. Review the CSV before sharing it. Avoid posting private call details in public issues.

## Build and test

Use JDK 21, Android SDK Platform 36 and Build Tools 35.0.0. The Gradle wrapper downloads Gradle 8.13 and checks its SHA-256 digest.

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug
```

The tests use Robolectric with Android 15 and 16 (API 35 and 36). The home screen tests render previews in `app/build/screens`. The first test run downloads the simulated Android system. These tests are separate from physical phone testing and battery measurements.

On Windows use `gradlew.bat`. The installable debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. For a smaller unsigned APK, run `./gradlew assembleRelease` and sign it with your own Android signing key.
