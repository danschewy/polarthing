# Fieldline for Android

An independent sensor logger and RR timing review build for the maintainer of Polar Sensor Logger. It installs alongside the original app as `org.fieldline.logger`. It uses Polar's public BLE SDK. It has no access to the other app’s private files, device list, signing key or source code. It makes no claim of Polar or original developer endorsement.

**[Download the signed review APK](https://github.com/danschewy/polarthing/releases/download/v1.0.0-review.1/Fieldline-1.0-review.apk)** · [Source and SHA-256 checksums](https://github.com/danschewy/polarthing/releases/tag/v1.0.0-review.1)

This is a prerelease for testing. The APK has been installed and launched on an Android 8 emulator. Physical sensors and a live broker still need testing.

<p>
<img src="screenshots/phone-home.png" width="31%" alt="Connect a sensor or start the demonstration">
<img src="screenshots/phone-live.png" width="31%" alt="Recording a synthetic ECG with a marker open">
<img src="screenshots/phone-settings.png" width="31%" alt="Recording settings">
</p>

The images show the Android app rendered in Robolectric with synthetic examples.

## Try it in a minute

1. Open Fieldline and tap **Start demonstration**. Synthetic data is labelled on every screen. Keep **Save data** on and leave forwarding off.
2. Tap **Start recording**. Watch the ECG, switch graph channels and try **Pause graph**. Capture continues. Start a marker or add a note. Leave the recording running for 20 seconds to exercise long intervals.
3. Tap **Stop**. In **Sessions**, open the new recording, tap **Details** and inspect the RR CSV. Every adjacent start in a segment should differ by the previous RR interval. Try **Save a copy** for a ZIP.
4. In **Settings**, choose **Check an RR file** to open the historical two-column checker. Run **Try corrected writer** to compare the same 32 synthetic rows with the two versions of the arithmetic.

## Use a physical sensor

End the demonstration. Wear or wake a compatible sensor, enable Bluetooth, tap **Scan for sensors**, grant access and select it. Android 8–11 also requires location permission and enabled location services for a foreground scan. Android 12 and newer use nearby device permissions. If prompted on Android 13 or later, notifications allow stop controls to be visible while the app runs in the background.

Wait for the device to announce capabilities. Select the channels to record. Use the channel settings to select the sample rate, resolution, range or channel count the device offers. Try a lower rate if it rejects a combination. SDK mode changes device operation and is available only on supported sensors. Add additional sensors before recording. Use the sensor buttons to focus and set up each device separately. Check that the selected streams show fresh data before starting.

The app runs a connected-device foreground service for a real connection. A notification provides a stop or disconnect action. The service ends a recording on a reported device loss or stream failure. Close the recording before quitting, revoking permissions or disconnecting. Forced process termination, storage exhaustion, Android power management and radio loss can leave partial files. Always check the saved data.

[Feature inventory](FEATURES.md) · [Data format](DATA.md) · [Interface notes](DESIGN.md) · [Tests and limits](VALIDATION.md)

## The writer fix

The clock arithmetic in [RrClock.java](app/src/main/java/org/fieldline/rr/RrClock.java) takes whole milliseconds. Widen the input **before** multiplying. Check the subsequent addition for overflow.

```kotlin
require(rrMs > 0)
val nextNs = Math.addExact(currentNs, Math.multiplyExact(rrMs.toLong(), 1_000_000L))
```

[Signals.kt](app/src/main/java/org/fieldline/logger/Signals.kt) uses this helper for every interval in receipt order. In a start-labelled series, write the current relative start and advance once per interval. With inputs `[2147, 2148, 850]` the correct starts are `[0, 2147, 4295]` ms. The historical signed conversion yields `[0, 2147, 0]` ms. A reliable fix does not require altering the sensor durations or user data.

## Build from this directory

Use JDK 17, Android SDK platform 36, Build Tools 36.0.0 and the included Gradle 8.13 wrapper. Set `ANDROID_HOME` or create an Android Studio `local.properties` with `sdk.dir`. Initial dependency resolution requires internet access to Gradle, Google Maven, Maven Central, the plugin portal and JitPack.

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease
```

The installable development package is under `app/build/outputs/apk/debug/`. The release task produces an unsigned APK under `app/build/outputs/apk/release/`. For a build that can coexist with the supplied review APK, change the application ID first. A locally generated key cannot update the supplied review installation. Back up any test data before uninstalling. To install a local development build on your own test device, Android Studio can run the app directly.

The review binary is independently signed. Both its signer's certificate fingerprint and the SHA-256 digests of the distributed artifacts accompany the handoff. No signing material is included. Generated builds may differ in timestamps, signatures and build environment.

## Privacy and intended use

This is research software for engineering review. It has no diagnostic function. Only record consenting participants. Local recordings are stored in the application's private directory. Uninstalling can delete them. Export, sharing, optional automatic folder copies and optional MQTT forwarding can put private signals and times outside the app. A cloud-backed folder may synchronize copies. Review the selected destinations. No network service or account is required for local capture.

The app includes libraries under their respective licenses. See [notices](THIRD_PARTY.md) before redistribution. The source package is supplied for review and integration discussion.
