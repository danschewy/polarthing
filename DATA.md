# Saved files and timing

Sessions use a UTC start time and a random suffix in their folder names. A demo folder ends with `_demo` and its `session.txt` identifies synthetic input. Files are UTF-8. Each session has a metadata note, one semicolon-separated CSV per device and selected stream with samples, optional `events.csv` and a completion summary. D1, D2 and so on are session-local labels. Export creates a ZIP of these files. Sessions missing a completed summary are labelled interrupted.

## Clocks

- `host_unix_ms` comes from the phone's wall clock on packet receipt. It may jump and multiple rows from the same packet share it.
- `elapsed_ms` is monotonic Android elapsed time since recording started, sampled on receipt. Queuing and radio latency still apply.
- `sensor_ns` preserves the device sample field as a decimal integer when present. Polar documents a 2000-01-01 epoch for several raw streams. Firmware can emit zero or an unsynchronized clock. Demo sensor times count from the synthetic source start. No time zone or cross-sensor synchronization is inferred.
- RR `inferred_start_ms` begins at zero and sums preceding accepted whole-ms intervals within one device and segment. A nonpositive duration or a gap longer than ten seconds between RR-bearing callbacks starts a new segment. This conservative rule cannot detect every dropped beat and can split a genuine pause. A disconnect ends recording. The written labels are checked independently by re-reading each completed RR CSV.
- Overlays compare sample order. Different sensors can have different rates, offsets, delays or dropouts. Avoid treating the shared graph axis as a shared time base.

## Signal fields

| File suffix | Contents |
|---|---|
| HR | BPM, corrected BPM, SDK optical quality, skin contact, contact support, RR availability and any bundled RR durations in ms |
| RR | RR duration in ms, segment number and inferred start in ms |
| HRV | Unfiltered RMSSD in ms, window length in intervals and segment number. The first value follows two intervals. |
| ECG | Voltage in µV for H10, additional bioimpedance and status if the SDK supplies the alternative frame type |
| ACC | Three raw axes in mg including gravity |
| GYRO | Three axes in degrees per second |
| MAG | Three axes in gauss. This is an on-body sensor affected by position, orientation and local objects. |
| PPG | Count and comma-separated list of optical channels, including ambient samples when provided |
| PPI | Optical pulse interval and error estimate in ms, BPM, blocker, contact and contact support |
| events | Wall and elapsed times, START or END and a sanitized local label |

The HR stream itself may include RR durations even if a separate RR file is disabled. Graphs show a single optical channel or the vector magnitude. The raw rows keep all components. Selected streams do not guarantee that the hardware emitted every sample.

## Optional forwarding

For an explicitly configured MQTT/TLS broker the app publishes JSON under `<base>/<lowercase stream>` during recording. Each packet includes `clientId`, `sensor`, `synthetic`, `host_unix_ms`, `elapsed_ms`, `stream`, the ordered `columns` and an array of `samples` with `sensor_ns` and string `values`. Lists occupy one comma-separated field. Treat the ID as sensitive if it identifies a participant.

Publishing is QoS 0 with no retained messages. Network drops and a bounded queue can lose packets. There is no replay or acknowledgement guarantee. Event notes are kept out of MQTT. A disconnected broker requires an explicit restart in Settings. Local files are the preferred primary record. No forwarding occurs unless enabled and confirmed. The client stores credentials in memory for the connection.

## Older files

The built-in RR checker is for original files headed `Phone timestamp;RR-interval [ms]`. It checks every relative label against ordinary accumulation and against the historical overflow model. Only an exact file-wide overflow match with a long diagnostic step enables a new CSV. The two original fields are copied and a new elapsed column is appended. Any recovered span remains relative to the first label and cannot establish absolute UTC or restore a gap. Use the normal file viewer for Fieldline's own CSV files.
