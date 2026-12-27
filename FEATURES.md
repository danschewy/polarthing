# Feature inventory and scope

The reference was the [Play listing and public screenshots](https://play.google.com/store/apps/details?id=com.j_ware.polarsensorlogger) and the UI resources and manifest of a [mirror download](https://apkpure.net/polar-sensor-logger/com.j_ware.polarsensorlogger/download) retrieved on 27 December 2026. The mirror page displayed an older version during research. The actual APK declared `com.j_ware.polarsensorlogger`, version code 33, version name 0.33, minimum SDK 29 and target 36. Its signature verified locally. Independent confirmation that its signer is the Play signer is pending. The reference package was never run or redistributed. Only original Fieldline code and documented third-party dependencies are in this build.

| Reference feature | Fieldline implementation and limit |
|---|---|
| Nearby sensor discovery and selection | Foreground BLE scan, device names, strength, connect, focused device and add another sensor. No persistent background discovery. |
| Sensor status | Connected state, device identifier, battery, firmware and contact where reported. A missing-data warning appears if the device has gone quiet. |
| HR, RR, HRV | HR notification stream, ordered RR durations in ms, rolling unfiltered RMSSD over up to 60 intervals, independent timing per device. The reference HRV algorithm is unknown. |
| H10 | HR, RR, ECG and acceleration via the public SDK. |
| H7 and H9 | HR and RR when supported by the device and SDK. |
| OH1 and Verity Sense | HR, pulse intervals, raw optical samples and acceleration. Gyroscope and magnetometer on capable sensors. Detection follows the SDK. No device model was physically certified in this review. |
| Optical quality | HR SDK optical quality and skin contact when available, PPI error and flags and all raw optical channels in export. A resource name suggested an SNR plot, but its exposure and algorithm are unknown. No reconstructed SNR is claimed. |
| Settings | SDK mode, rate, range, resolution, channels, remember per device and mode, high rate preference, screen-on and an optional tone for each HR update. Manual settings take precedence over rate preference. |
| Live graphs | Choose a signal, pause the graph, hold scale, overlay sensors, switch portrait or landscape. One selected signal per graph, magnitude for vector data and first channel for PPG. The old stacked layout is replaced by channel tabs. Sample order overlays cannot establish synchrony. |
| Timed events | Paired start and end markers on the monotonic timer with optional note, closed automatically at stop. Marker text stays local unless the session is copied or shared. |
| Save on/off, folders, file review | Private session folders, optional ZIP auto-copy via Android's directory chooser, ZIP sharing and export, per-session deletion. The external text viewer previews up to 10,000 rows or 2 MiB of simple comma or semicolon files. It does not interpret quoted CSV. |
| MQTT | Explicit opt-in JSON over MQTT 3.1.1 with TLS, username/password, server, port, topic and client ID. Port 8883 by default. Local saving can be disabled with a connected broker. The schema is documented in DATA.md. Plaintext brokers and byte-for-byte legacy payload compatibility are outside this build. |
| Historical timestamp issue | Checked 64-bit conversion, per-segment clock, separate saved-file verification and a legacy RR inspector. No original file is modified. |
| Exit | Stop first, disconnect or exit from Settings. The notification supports background control. |

## Reference identity for reproducibility

- Reference APK SHA-256 `ae3cd10d45861ca9bb65f06c6ec6590661807e19ac7775a0f60261776bc051e2`
- Reference signing certificate SHA-256 `60bb9f4a21abc01e90036896cf5491019dbc8cb05850b7aa6f3336b5df633663`

These two identifiers describe only the inspected reference. The new APK has its own independent signing certificate and digest in the separate handoff.

This review identifies visible capabilities. It cannot verify every hidden behavior, file schema, hardware combination, control interaction or whether v0.33 has already corrected the old timestamp bug.
