# Verification record

## Before handoff

The Gradle release build and release lint checks completed. Nine tests passed with no skips. The four application tests use Android 15 Robolectric with native graphics. They exercise the real activity, the recording service and the labelled synthetic stream. They do not emulate the radio.

- Three end-to-end UI scenarios run at 408 × 864 dp, 320 × 640 dp and 864 × 408 dp with the last in night mode. They enter the demo, start capture, create and end a marker, stop capture, read the RR CSV and verify the completion summary. The full layouts also visit Sessions and Settings.
- One test checks the MQTT JSON fields, invalid destinations and file preview handling.
- Five core tests cover the arithmetic from 1 to 65,535 ms, multiple wraps, gaps, checked addition, rolling RMSSD, two independent device files, ZIP contents, forced read-back failure and synthetic rows from all nine data channels.

The synthetic examples serve only as software test fixtures. No participant recordings are in the distribution.

The independently signed release APK passed Android SDK signature verification (v2 and v3) and alignment checks. Installation and a cold launch succeeded on an Android 8.0 x86-64 emulator with software CPU emulation. The system UI briefly became unresponsive during startup. The Fieldline home screen was confirmed through Android's UI hierarchy. This is a startup check only.

A fresh extraction of the source passed the same nine tests and release checks. All 635 unsigned APK entries matched the signed review APK byte for byte after excluding the signing metadata added by the signer.

## Evidence for the historical bug

In Stephen Karl Larroque's 2021–2022 H10 project on Figshare, sets [3](https://doi.org/10.6084/m9.figshare.14964043.v1), [4](https://doi.org/10.6084/m9.figshare.16778962.v1), [5](https://doi.org/10.6084/m9.figshare.19142060.v1), [6](https://doi.org/10.6084/m9.figshare.19382376.v1) and [7](https://doi.org/10.6084/m9.figshare.20081294.v1), the underlying Java checker was previously compared against a separate NumPy calculation. These are aggregate results from one continuing public research series, credited under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).

All 131,418 diagnostic steps out of 34,117,380 transitions in 1,377 files matched a signed 32-bit conversion within 1 ms. The full cumulative signed model matched exactly in 743 informative files. There were 633 files without a diagnostic step. A separate one-hour jump prevented export in the one mixed file. These deterministic checks do not identify the original source line or app version. A 2,148 ms duration becomes −2,146,967,296 ns under the historical conversion. Each wrap loses 4.294967296 seconds. No inference about cardiac physiology follows from this arithmetic.

## Next checks with hardware

1. Inject `[2147, 2148, 850]` into the production writer on a test build, in one packet and in separate packets. With start-of-interval labels, expect offsets `[0, 2147, 4295]` ms. Confirm the current version and first fixed release if already addressed.
2. On each supported device validate the advertised channels, rates, units, clock offsets and raw packets against the SDK. Check one and multiple sensors, including different device models and simultaneous high rates.
3. Exercise screen-off operation, permission denial, Bluetooth loss, SDK mode changes, reconnection, full storage, folder revocation and interrupted exports. Compare ZIP row counts with the producer and inspect segment boundaries.
4. Use a private test MQTT/TLS broker. Validate certificate and hostname rejection, authorization failure, topic, schema, consent, loss and restart. Compare subscriber counts with the local files. The app is designed for local saving by default.
5. Check on a current physical Android device, with accessibility features and real phone power management. Review dependencies, privacy and distribution requirements before wider use.

Live hardware, device support, broker interoperability, sustained background behavior and the current original app's timestamp behavior remain unverified.
