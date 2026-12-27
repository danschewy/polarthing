# Fieldline interface notes

The interface uses Android framework views only. `LoggerScreen` receives `ScreenState` snapshots and calls `ScreenState.Actions`. It has no access to sensors, files or the network.

## Structure

- **Measure** shows the current status, graph, selected signals and sensor. The record bar stays in reach at the bottom.
- **Sessions** has one row per recording. A tap opens Details, Share, Save a copy and Delete.
- **Settings** covers recording, signals, files, live forwarding and app information.

From 640 dp wide in landscape, or 840 dp in any orientation, the navigation moves to the side. The field and the graph then sit next to each other.

## Behaviour

- Before recording, the large number is the heart rate. While recording, it is the elapsed time.
- Marker starts at the tap. Note asks for text first. While a marker is open, the same button ends it.
- Start and Stop ignore taps for 0.9 s after the recording state changes, so a double tap cannot start and stop.
- Signals, sensors, sample rates, SDK mode, saving and the copy folder are locked while recording.
- Pause stops the graph only. Hold scale keeps the vertical range. Neither affects the recording.
- When data stops, old readings are dimmed and labelled as old.
- The clock check shows a pass icon only when the host's text reports a match or a verified file.
- Synthetic data keeps its label on every screen.
- The MQTT password field is cleared when forwarding starts. The password is never put in saved state.

## Files

| File | Purpose |
|---|---|
| `LoggerScreen.java` | Screens, navigation, updates |
| `UiTheme.java` | Colours, type, buttons, switches, fields |
| `UiPlot.java` | Live graph |
| `UiIcon.java` | Line icons and the notification icon |

## Colour

All colours are in `UiTheme`, with a light and a dark value each. Up to three sensors get their own graph colour, plus a legend with their names. Further sensors are grey. Orange-red marks deletion and errors, amber marks attention and demonstrations. Every status also has words.

## Text

A snapshot value with a line break or ` · ` uses its first part as the title and the rest as detail. This applies to nearby sensors and sessions.
