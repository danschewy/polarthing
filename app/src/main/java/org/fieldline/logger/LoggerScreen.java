package org.fieldline.logger;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.*;
import android.text.*;
import android.util.TypedValue;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.*;

/**
 * The whole Fieldline interface. The host owns sensors, files and permissions and feeds snapshots to
 * {@link #update}. Views are built once per layout and changed in place, so scrolling, focus and the
 * selected graph survive frequent updates.
 */
public final class LoggerScreen {
    private static final int MEASURE = 0, SESSIONS = 1, SETTINGS = 2, ROOT_ID = 0x00F1E1D;
    private static final long ARMED_AFTER = 900; // Ignore a double tap that would start and stop at once.
    private static final String[] PLOT_FIRST = {"ECG", "PPG", "RR", "PPI", "HR", "ACC", "GYRO", "MAG", "HRV"};
    private static final Set<String> CONFIGURABLE = new HashSet<>(Arrays.asList("ECG", "ACC", "PPG", "GYRO", "MAG"));

    private final Activity activity;
    private final ScreenState.Actions actions;
    private final Root root;
    private final Handler main = new Handler(Looper.getMainLooper());
    private ScreenState state = new ScreenState();
    private UiTheme ui;
    private boolean wide, built, icons, fresh = true;

    // Kept across rebuilds
    private int page = MEASURE;
    private String revealed, stream = "", opened = "", connectingTo = "", note = "";
    private boolean picked, overlay, paused, held, formTouched, wasRecording;
    private long recordingChanged;
    private String[] form; // host, port, topic, user, client id. The password is never copied here.

    // Views
    private final View[] pages = new View[3];
    private final TextView[] tabs = new TextView[3];
    private TextView demoStrip, elsewhere, device, battery, heroLabel, hero, heroUnit, status, clockText, clockDetail, stale, saveOff;
    private ImageView clockIcon;
    private LinearLayout metrics, clockRow, sensorChips, notice, live, setup, recordBar, runBar;
    private View sensorScroll;
    private TextView noticeText;
    private Metric mHeart, mRr, mRows, mMarks;
    private Button record, stop, mark, noteButton, scanFirst, scanMore, cancelConnect, disconnect;
    private Nearby nearFirst, nearMore;
    private LinearLayout chips, streamList, sessionList, legend;
    private HorizontalScrollView chipScroll;
    private TextView plotName, plotValue, plotInfo, streamNote, sensorInfo, sensorNote, sessionCount, sessionEmpty;
    private UiPlot plot;
    private Button pauseButton, holdButton, overlayButton;
    private Switch saveData, keepOn, beep, highRate, sdk;
    private TextView settingsNote, folder, mqttStatus, formError;
    private Button chooseFolder, forward;
    private EditText host, port, topic, user, password, client;
    private Dialog dialog;

    public LoggerScreen(Activity a, ScreenState.Actions actions) {
        activity = a;
        this.actions = actions;
        root = new Root(a);
        Configuration c = a.getResources().getConfiguration();
        wide = isWide(c.screenWidthDp, c.screenHeightDp);
        build();
    }

    public View root() { return root; }

    /** Colours for the system bar areas in the host's inset wrapper. */
    public int topColor() { return ui.field; }
    public int bottomColor() { return ui.sheet; }

    /** Opens the list, for example after a recording has been saved. */
    public void showSessions() { go(SESSIONS); }

    public boolean back() {
        if (page == SESSIONS && !opened.isEmpty()) { opened = ""; updateSessions(); return true; }
        if (page != MEASURE) { go(MEASURE); return true; }
        return false;
    }

    public void update(ScreenState s) {
        if (s == null) return;
        ScreenState old = state;
        state = s;
        if (s.recording != wasRecording) {
            wasRecording = s.recording;
            recordingChanged = SystemClock.uptimeMillis();
        }
        if (!s.connecting) connectingTo = "";
        if (!s.recording && dialog != null) dialog.dismiss();
        render();
        if (!fresh) announce(old, s);
        fresh = false;
    }

    /** Only real changes are spoken. Timers, counts and heartbeats are not. */
    private void announce(ScreenState a, ScreenState b) {
        String say = "";
        if (a.connected != b.connected || a.connecting != b.connecting || a.recording != b.recording || a.saving != b.saving) say = b.status;
        if (a.waiting != b.waiting && b.connected) say += b.waiting ? ". No new data" : ". Receiving data";
        if (b.clockWarning && !a.clockWarning) say += ". " + b.clock;
        if (a.markerOpen != b.markerOpen) say += b.markerOpen ? ". Marker started" : ". Marker ended";
        if (!b.notice.isEmpty() && !b.notice.equals(a.notice)) say += ". " + b.notice;
        if (!say.isEmpty()) root.announceForAccessibility(say);
    }

    /* ------------------------------------------------------------------ Structure */

    private static boolean isWide(float w, float h) { return w >= 640 && (w > h || w >= 840); }

    private void build() {
        built = false;
        revealed = null;
        if (host != null) form = readForm();
        ui = new UiTheme(activity);
        root.removeAllViews();
        root.setBackgroundColor(ui.page);

        LinearLayout shell = wide ? ui.row() : ui.column();
        LinearLayout body = ui.column();
        demoStrip = ui.text("Demonstration. Synthetic data, no sensor.", 14, ui.onTag, UiTheme.MEDIUM);
        demoStrip.setBackgroundColor(ui.tag);
        demoStrip.setGravity(Gravity.CENTER);
        demoStrip.setPadding(ui.dp(16), ui.dp(6), ui.dp(16), ui.dp(6));
        body.addView(demoStrip, ui.wide(0));

        FrameLayout stage = new FrameLayout(activity);
        View bar = buildActions();
        pages[MEASURE] = buildMeasure(bar);
        pages[SESSIONS] = buildSessions();
        pages[SETTINGS] = buildSettings();
        for (View p : pages) stage.addView(p, new FrameLayout.LayoutParams(-1, -1));
        body.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));

        body.addView(buildNotice(), ui.wide(0));
        elsewhere = ui.text("", 15, ui.fieldInk, UiTheme.MEDIUM);
        elsewhere.setBackground(ui.press(ui.field, 0, 0, ui.fieldInk));
        elsewhere.setGravity(Gravity.CENTER_VERTICAL);
        elsewhere.setMinHeight(ui.dp(48));
        elsewhere.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), ui.dp(8));
        elsewhere.setCompoundDrawablePadding(ui.dp(10));
        elsewhere.setCompoundDrawablesRelative(new UiIcon(UiIcon.RECORD, ui.warn, ui.dp(20)), null, null, null);
        button(elsewhere);
        elsewhere.setOnClickListener(v -> go(MEASURE));
        body.addView(elsewhere, ui.wide(0));

        View nav = buildNav();
        if (wide) {
            shell.addView(nav, new LinearLayout.LayoutParams(ui.dp(88), -1));
            shell.addView(body, new LinearLayout.LayoutParams(0, -1, 1));
        } else {
            shell.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
            shell.addView(ui.rule(ui.line));
            shell.addView(nav, ui.wide(0));
        }
        root.addView(shell, new FrameLayout.LayoutParams(-1, -1));
        built = true;
        render();
    }

    private View buildNav() {
        LinearLayout nav = wide ? ui.column() : ui.row();
        nav.setBackgroundColor(ui.sheet);
        if (wide) nav.setGravity(Gravity.CENTER_VERTICAL);
        String[] names = {"Measure", "Sessions", "Settings"};
        int[] icons = {UiIcon.MEASURE, UiIcon.SESSIONS, UiIcon.SETTINGS};
        for (int i = 0; i < 3; i++) {
            final int target = i;
            TextView t = ui.text(names[i], 13, ui.muted, UiTheme.MEDIUM);
            t.setGravity(Gravity.CENTER);
            t.setMinHeight(ui.dp(64));
            t.setPadding(ui.dp(4), ui.dp(9), ui.dp(4), ui.dp(9));
            t.setCompoundDrawablePadding(ui.dp(3));
            t.setTag(icons[i]);
            t.setBackground(ui.press(ui.sheet, 0, 0, ui.ink));
            button(t);
            t.setOnClickListener(v -> go(target));
            tabs[i] = t;
            nav.addView(t, wide ? ui.at(-1, -2, 0, 0) : ui.at(0, -2, 1, 0));
        }
        return nav;
    }

    private void go(int target) {
        if (page != target) hideKeyboard();
        page = target;
        render();
    }

    private ScrollView scroller(View content, int color) {
        ScrollView s = new ScrollView(activity);
        s.setFillViewport(true);
        s.setBackgroundColor(color);
        s.setVerticalScrollBarEnabled(true);
        s.addView(content, new FrameLayout.LayoutParams(-1, -2));
        return s;
    }

    private LinearLayout fieldBlock() {
        LinearLayout f = ui.column();
        f.setBackgroundColor(ui.field);
        f.setPadding(ui.dp(20), ui.dp(16), ui.dp(20), ui.dp(20));
        f.setClipToPadding(false);
        return f;
    }
    private LinearLayout sheetBlock() {
        LinearLayout l = ui.column();
        l.setBackgroundColor(ui.sheet);
        l.setPadding(ui.dp(20), ui.dp(20), ui.dp(20), ui.dp(32));
        l.setClipToPadding(false);
        return l;
    }
    private View titled(String title, TextView detail, LinearLayout sheet) {
        LinearLayout all = ui.column(), f = fieldBlock();
        TextView t = ui.text(title, 30, ui.fieldInk, UiTheme.MEDIUM);
        UiTheme.heading(t);
        f.addView(t, ui.wide(8));
        if (detail != null) f.addView(detail, ui.wide(4));
        all.addView(f, ui.wide(0));
        // Long lines are hard to read on tablets.
        FrameLayout hold = new FrameLayout(activity);
        int room = activity.getResources().getConfiguration().screenWidthDp;
        hold.addView(sheet, new FrameLayout.LayoutParams(room > 760 ? ui.dp(680) : -1, -2));
        all.addView(hold, ui.wide(0));
        return scroller(all, ui.sheet);
    }

    /* ------------------------------------------------------------------ Measure */

    private View buildMeasure(View bar) {
        LinearLayout f = fieldBlock();
        LinearLayout top = ui.row();
        device = ui.text("", 16, ui.fieldMuted, UiTheme.REGULAR);
        device.setMaxLines(2);
        battery = ui.text("", 16, ui.fieldMuted, UiTheme.REGULAR);
        top.addView(device, ui.share(1, 0));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, -2);
        bp.setMarginStart(ui.dp(16));
        top.addView(battery, bp);
        f.addView(top, ui.wide(0));

        sensorChips = ui.row();
        HorizontalScrollView hs = strip(sensorChips);
        sensorScroll = hs;
        f.addView(hs, bleed(10));

        heroLabel = ui.text("", 14, ui.fieldMuted, UiTheme.REGULAR);
        f.addView(heroLabel, ui.wide(wide ? 14 : 20));
        LinearLayout line = ui.row();
        line.setBaselineAligned(true);
        hero = ui.text("", 60, ui.fieldInk, UiTheme.LIGHT);
        hero.setLetterSpacing(-.035f);
        hero.setIncludeFontPadding(false);
        hero.setMaxLines(1);
        heroUnit = ui.text("bpm", 18, ui.fieldMuted, UiTheme.REGULAR);
        line.addView(hero);
        LinearLayout.LayoutParams up = new LinearLayout.LayoutParams(-2, -2);
        up.setMarginStart(ui.dp(8));
        line.addView(heroUnit, up);
        f.addView(line, ui.wide(4));
        status = ui.text("", 18, ui.fieldInk, UiTheme.MEDIUM);
        f.addView(status, ui.wide(6));
        stale = ui.text("", 14, ui.warn, UiTheme.REGULAR);
        f.addView(stale, ui.wide(6));
        saveOff = ui.text("Local saving is off. Nothing is written to this phone.", 14, ui.warn, UiTheme.REGULAR);
        f.addView(saveOff, ui.wide(6));

        metrics = ui.row();
        mHeart = new Metric("Heart rate", "bpm");
        mRr = new Metric("Latest RR", "ms");
        mRows = new Metric("Rows", "");
        mMarks = new Metric("Markers", "");
        boolean large = ui.fontScale() > 1.3f;
        if (large) { // Two by two when text is enlarged
            metrics.setOrientation(LinearLayout.VERTICAL);
            LinearLayout a = ui.row(), b = ui.row();
            a.addView(mHeart.view, ui.share(1, 0)); a.addView(mRr.view, ui.share(1, 0));
            b.addView(mRows.view, ui.share(1, 0)); b.addView(mMarks.view, ui.share(1, 0));
            metrics.addView(a, ui.wide(0)); metrics.addView(b, ui.wide(10));
        } else {
            metrics.addView(mHeart.view, ui.share(1.05f, 0));
            metrics.addView(mRr.view, ui.share(1.05f, 0));
            metrics.addView(mRows.view, ui.share(1.05f, 0));
            metrics.addView(mMarks.view, ui.share(.85f, 0));
        }
        f.addView(metrics, ui.wide(18));

        clockRow = ui.row();
        clockIcon = new ImageView(activity);
        clockIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        clockRow.addView(clockIcon, new LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)));
        LinearLayout ct = ui.column();
        clockText = ui.text("", 16, ui.fieldInk, UiTheme.MEDIUM);
        clockDetail = ui.text("", 14, ui.fieldMuted, UiTheme.REGULAR);
        ct.addView(clockText);
        ct.addView(clockDetail);
        clockRow.addView(ct, ui.share(1, 12));
        clockRow.setPadding(0, ui.dp(14), 0, 0);
        View r = ui.rule(ui.fieldLine);
        LinearLayout clockBox = ui.column();
        clockBox.addView(r);
        clockBox.addView(clockRow);
        clockRow = clockBox;
        f.addView(clockBox, ui.wide(16));

        LinearLayout content = ui.column();
        content.setBackgroundColor(ui.sheet);
        content.addView(setup = buildConnect(), ui.wide(0));
        content.addView(live = buildLive(), ui.wide(0));

        LinearLayout out = wide ? ui.row() : ui.column();
        if (wide) {
            LinearLayout left = ui.column();
            left.addView(scroller(f, ui.field), new LinearLayout.LayoutParams(-1, 0, 1));
            left.addView(bar, ui.wide(0));
            out.addView(left, new LinearLayout.LayoutParams(ui.dp(340), -1));
            out.addView(scroller(content, ui.sheet), new LinearLayout.LayoutParams(0, -1, 1));
        } else {
            LinearLayout all = ui.column();
            all.addView(f, ui.wide(0));
            all.addView(content, ui.wide(0));
            out.addView(scroller(all, ui.sheet), new LinearLayout.LayoutParams(-1, 0, 1));
            out.addView(bar, ui.wide(0));
        }
        return out;
    }

    private View buildNotice() {
        notice = ui.row();
        notice.setBackgroundColor(ui.ink);
        notice.setGravity(Gravity.CENTER_VERTICAL);
        notice.setPadding(ui.dp(20), ui.dp(8), ui.dp(8), ui.dp(8));
        noticeText = ui.text("", 15, ui.page, UiTheme.REGULAR);
        notice.addView(noticeText, ui.share(1, 0));
        Button b = ui.button("Dismiss", UiTheme.DARK, -1);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setOnClickListener(v -> actions.dismissNotice());
        notice.addView(b);
        return notice;
    }

    private LinearLayout buildConnect() {
        LinearLayout l = sheetBlock();
        l.addView(ui.heading("Find your sensor"));
        l.addView(ui.small("Put the sensor on so it wakes up, and keep it near the phone. Close other apps that use it."), ui.wide(6));
        scanFirst = ui.button("Scan for sensors", UiTheme.MAIN, UiIcon.SEARCH);
        scanFirst.setOnClickListener(v -> actions.scan());
        l.addView(scanFirst, ui.wide(18));
        nearFirst = new Nearby();
        l.addView(nearFirst.view, ui.wide(14));
        cancelConnect = ui.button("Cancel connection", UiTheme.PLAIN, -1);
        cancelConnect.setOnClickListener(v -> actions.disconnect());
        l.addView(cancelConnect, ui.wide(14));
        l.addView(ui.rule(ui.line), ui.at(-1, Math.max(1, ui.dp(1)), 0, 28));
        l.addView(ui.heading("Try it without a sensor"), ui.wide(22));
        l.addView(ui.small("The demonstration plays synthetic data. It stays labelled while it runs."), ui.wide(6));
        Button d = ui.button("Start demonstration", UiTheme.PLAIN, -1);
        d.setOnClickListener(v -> actions.demo());
        l.addView(d, ui.wide(14));
        return l;
    }

    private HorizontalScrollView strip(LinearLayout inside) {
        HorizontalScrollView h = new HorizontalScrollView(activity);
        h.setHorizontalScrollBarEnabled(false);
        h.setClipToPadding(false);
        h.setPadding(ui.dp(20), 0, ui.dp(12), 0);
        h.addView(inside);
        return h;
    }
    /** Side scrolling rows run to the screen edge, so a cut item reads as more to see. */
    private LinearLayout.LayoutParams bleed(float top) {
        LinearLayout.LayoutParams p = ui.wide(top);
        p.leftMargin = p.rightMargin = -ui.dp(20);
        return p;
    }

    private LinearLayout buildLive() {
        LinearLayout l = sheetBlock();
        l.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(32));
        chips = ui.row();
        chipScroll = strip(chips);
        l.addView(chipScroll, bleed(0));

        LinearLayout head = ui.row();
        head.setBaselineAligned(true);
        plotName = ui.text("", 16, ui.ink, UiTheme.MEDIUM);
        UiTheme.heading(plotName);
        plotValue = ui.text("", 16, ui.ink, UiTheme.MEDIUM);
        plotValue.setGravity(Gravity.END);
        plotValue.setMaxLines(2);
        head.addView(plotName, new LinearLayout.LayoutParams(-2, -2));
        head.addView(plotValue, ui.share(1, 16));
        l.addView(head, ui.wide(12));
        plotInfo = ui.small("");
        l.addView(plotInfo, ui.wide(2));
        plot = new UiPlot(activity, ui);
        plot.hold(held);
        l.addView(plot, ui.at(-1, ui.dp(216), 0, 8));
        legend = ui.column();
        l.addView(legend, ui.wide(6));

        LinearLayout tools = ui.row();
        pauseButton = tool(v -> { paused = !paused; updatePlot(); });
        holdButton = tool(v -> { held = !held; plot.hold(held); updatePlot(); });
        overlayButton = tool(v -> { overlay = !overlay; updatePlot(); });
        tools.addView(pauseButton);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2); p.setMarginStart(ui.dp(8));
        tools.addView(holdButton, p);
        p = new LinearLayout.LayoutParams(-2, -2); p.setMarginStart(ui.dp(8));
        tools.addView(overlayButton, p);
        l.addView(strip(tools), bleed(8));

        l.addView(ui.rule(ui.line), ui.at(-1, Math.max(1, ui.dp(1)), 0, 24));
        l.addView(ui.heading("Signals to record"), ui.wide(22));
        streamNote = ui.small("");
        l.addView(streamNote, ui.wide(4));
        streamList = ui.column();
        l.addView(streamList, ui.wide(6));

        l.addView(ui.rule(ui.line), ui.at(-1, Math.max(1, ui.dp(1)), 0, 20));
        l.addView(ui.heading("Sensor"), ui.wide(22));
        sensorInfo = ui.body("");
        sensorInfo.setLineSpacing(ui.dp(4), 1);
        sensorInfo.setTextIsSelectable(true);
        l.addView(sensorInfo, ui.wide(6));
        sensorNote = ui.small("Stop recording to add or disconnect a sensor.");
        l.addView(sensorNote, ui.wide(8));
        scanMore = ui.button("Add another sensor", UiTheme.PLAIN, UiIcon.SEARCH);
        scanMore.setOnClickListener(v -> actions.scan());
        l.addView(scanMore, ui.wide(14));
        nearMore = new Nearby();
        l.addView(nearMore.view, ui.wide(10));
        disconnect = ui.button("Disconnect", UiTheme.PLAIN, -1);
        disconnect.setOnClickListener(v -> actions.disconnect());
        l.addView(disconnect, ui.wide(10));
        return l;
    }

    private Button tool(View.OnClickListener l) {
        Button b = ui.button("", UiTheme.PLAIN, -1);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setMinHeight(ui.dp(48)); b.setMinimumHeight(ui.dp(48));
        b.setPadding(ui.dp(14), ui.dp(6), ui.dp(14), ui.dp(6));
        b.setOnClickListener(l);
        return b;
    }

    private View buildActions() {
        LinearLayout all = ui.column();
        all.setBackgroundColor(ui.sheet);
        all.addView(ui.rule(ui.line));
        recordBar = ui.column();
        recordBar.setPadding(ui.dp(20), ui.dp(10), ui.dp(20), ui.dp(10));
        record = ui.button("Start recording", UiTheme.MAIN, UiIcon.RECORD);
        record.setOnClickListener(v -> { if (ready()) actions.record(); });
        recordBar.addView(record, ui.wide(0));

        boolean large = ui.fontScale() > 1.3f;
        runBar = ui.row();
        // Three labels need the room more than their icons do on narrow screens or with larger text.
        icons = large || ui.fontScale() <= 1.1f && (wide || activity.getResources().getConfiguration().screenWidthDp >= 350);
        mark = ui.button("Marker", UiTheme.PLAIN, icons ? UiIcon.FLAG : -1);
        mark.setContentDescription("Start marker");
        mark.setOnClickListener(v -> { v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); actions.mark(""); });
        noteButton = ui.button("Note", UiTheme.PLAIN, icons ? UiIcon.NOTE : -1);
        noteButton.setContentDescription("Start a marker with a note");
        noteButton.setOnClickListener(v -> askNote());
        stop = ui.button("Stop", UiTheme.DARK, icons ? UiIcon.STOP : -1);
        stop.setContentDescription("Stop recording");
        stop.setOnClickListener(v -> { if (ready()) actions.record(); });
        for (Button b : new Button[]{mark, noteButton, stop}) { b.setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8)); b.setMaxLines(1); }
        runBar.addView(mark, ui.share(1.2f, 0));
        runBar.addView(noteButton, ui.share(1, 8));
        if (large) {
            recordBar.addView(runBar, ui.wide(0));
            recordBar.addView(stop, ui.wide(8));
        } else {
            runBar.addView(stop, ui.share(1, 8));
            recordBar.addView(runBar, ui.wide(0));
        }
        all.addView(recordBar);
        recordBar = all;
        return all;
    }
    private boolean ready() { return SystemClock.uptimeMillis() - recordingChanged > ARMED_AFTER; }

    private void askNote() {
        if (dialog != null) return;
        final Dialog d = new Dialog(activity);
        dialog = d;
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout l = ui.column();
        l.setBackground(ui.shape(ui.sheet, 20, 0));
        l.setPadding(ui.dp(24), ui.dp(22), ui.dp(24), ui.dp(16));
        l.addView(ui.heading("Marker with a note"));
        TextView hint = ui.small("The marker starts when you tap Start marker. Tap End marker later to close it.");
        l.addView(hint, ui.wide(6));
        TextView name = ui.text("Note", 14, ui.ink, UiTheme.MEDIUM);
        l.addView(name, ui.wide(18));
        final EditText e = ui.input(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(120)});
        e.setText(note);
        e.setSelection(e.length());
        label(name, e);
        l.addView(e, ui.wide(6));
        LinearLayout row = ui.row();
        row.setGravity(Gravity.END);
        Button no = ui.button("Cancel", UiTheme.QUIET, -1), yes = ui.button("Start marker", UiTheme.MAIN, -1);
        no.setOnClickListener(v -> d.dismiss());
        Runnable send = () -> { String text = e.getText().toString().trim(); note = ""; if (state.recording && !state.markerOpen) actions.mark(text); d.dismiss(); };
        yes.setOnClickListener(v -> send.run());
        e.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        e.setOnEditorActionListener((v, id, ev) -> { if (id != android.view.inputmethod.EditorInfo.IME_ACTION_DONE) return false; send.run(); return true; });
        row.addView(no);
        LinearLayout.LayoutParams yp = new LinearLayout.LayoutParams(-2, -2); yp.setMarginStart(ui.dp(8));
        row.addView(yes, yp);
        l.addView(row, ui.wide(20));
        ScrollView s = new ScrollView(activity);
        s.addView(l);
        d.setContentView(s);
        d.setOnDismissListener(x -> { if (dialog == d) dialog = null; });
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        d.show();
        if (w != null) w.setLayout(Math.min(root.getWidth() - ui.dp(32), ui.dp(460)), -2);
        e.requestFocus();
    }

    /* ------------------------------------------------------------------ Sessions and settings */

    private View buildSessions() {
        LinearLayout l = sheetBlock();
        l.setPadding(ui.dp(20), ui.dp(4), ui.dp(20), ui.dp(32));
        sessionEmpty = ui.body("Recordings appear here after you stop them. You can then review, share, save or delete each one.");
        sessionEmpty.setLineSpacing(ui.dp(3), 1);
        l.addView(sessionEmpty, ui.wide(20));
        sessionList = ui.column();
        l.addView(sessionList, ui.wide(0));
        sessionCount = ui.text("", 16, ui.fieldMuted, UiTheme.REGULAR);
        return titled("Sessions", sessionCount, l);
    }

    private void section(LinearLayout l, String title, boolean first) {
        if (!first) l.addView(ui.rule(ui.line), ui.at(-1, Math.max(1, ui.dp(1)), 0, 24));
        l.addView(ui.heading(title), ui.wide(first ? 0 : 24));
    }

    private View buildSettings() {
        LinearLayout l = sheetBlock();
        settingsNote = ui.small("Some settings are locked while recording.");
        l.addView(settingsNote, ui.wide(0));

        section(l, "Recording", true);
        saveData = option(l, "Save data", "Write each recording to this phone", v -> actions.saveData(((Switch) v).isChecked()));
        keepOn = option(l, "Keep screen on", "Uses more battery during long recordings", v -> actions.keepScreenOn(((Switch) v).isChecked()));
        beep = option(l, "Beep", "Sound a short tone with each heart rate update", v -> actions.beep(((Switch) v).isChecked()));

        section(l, "Signals", false);
        highRate = option(l, "Highest sample rate", "Uses more battery and makes larger files", v -> actions.highRate(((Switch) v).isChecked()));
        sdk = option(l, "SDK mode", "Unlocks more rates and ranges on some sensors. Heart rate may be unavailable while it is on.", v -> actions.sdkMode(((Switch) v).isChecked()));

        section(l, "Files", false);
        folder = ui.body("");
        folder.setLineSpacing(ui.dp(2), 1);
        l.addView(folder, ui.wide(8));
        chooseFolder = action(l, "Choose folder", 14, v -> actions.chooseFolder());
        action(l, "Open folder", 8, v -> actions.openFolder());
        action(l, "View a file", 8, v -> actions.viewFile());
        l.addView(ui.small("Check whether the time labels in an RR file agree with its intervals."), ui.wide(20));
        action(l, "Check an RR file", 8, v -> actions.checkRR());

        section(l, "Live forwarding", false);
        l.addView(ui.small("While you record, sends the selected signals to your own MQTT server over TLS. It is off until you start it."), ui.wide(6));
        mqttStatus = ui.text("", 16, ui.ink, UiTheme.MEDIUM);
        l.addView(mqttStatus, ui.wide(12));
        int plain = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        host = entry(l, "Server", plain | InputType.TYPE_TEXT_VARIATION_URI);
        port = entry(l, "Port", InputType.TYPE_CLASS_NUMBER);
        port.setFilters(new InputFilter[]{new InputFilter.LengthFilter(5)});
        topic = entry(l, "Topic", plain);
        client = entry(l, "Client ID (optional)", plain);
        user = entry(l, "Username (optional)", plain);
        password = entry(l, "Password (optional)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        password.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        l.addView(ui.small("The password is not saved. Enter it each time you start."), ui.wide(6));
        fillForm(form != null ? form : fromState());
        TextWatcher touched = new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { if (built && !filling) formTouched = true; }
            public void afterTextChanged(Editable e) { }
        };
        for (EditText e : new EditText[]{host, port, topic, client, user}) e.addTextChangedListener(touched);
        formError = ui.text("", 15, ui.danger, UiTheme.MEDIUM);
        formError.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        formError.setVisibility(View.GONE);
        l.addView(formError, ui.wide(12));
        forward = action(l, "Start forwarding", 16, v -> toggleForwarding());

        section(l, "About", false);
        l.addView(ui.small("Fieldline is an independent app and is not made by a sensor manufacturer. It records sensor data and does not diagnose heart conditions."), ui.wide(6));
        l.addView(ui.small("1.0 review · Polar BLE SDK 6.5.0 © Polar Electro Oy · Eclipse Paho 1.2.5"), ui.wide(10));
        action(l, "Exit Fieldline", 16, v -> actions.exit());
        return titled("Settings", null, l);
    }

    private Switch option(LinearLayout l, String title, String detail, View.OnClickListener click) {
        Switch s = ui.toggle();
        ui.label(s, title, detail);
        s.setOnClickListener(click);
        l.addView(s, ui.wide(4));
        return s;
    }
    private Button action(LinearLayout l, String title, float top, View.OnClickListener click) {
        Button b = ui.button(title, UiTheme.PLAIN, -1);
        b.setOnClickListener(click);
        l.addView(b, ui.wide(top));
        return b;
    }
    private EditText entry(LinearLayout l, String title, int type) {
        TextView t = ui.text(title, 14, ui.ink, UiTheme.MEDIUM);
        EditText e = ui.input(type);
        e.setSingleLine(true);
        // Setting single line replaces the transformation, so restore the masked password.
        if ((type & InputType.TYPE_TEXT_VARIATION_PASSWORD) != 0 && (type & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT)
            e.setTransformationMethod(android.text.method.PasswordTransformationMethod.getInstance());
        label(t, e);
        l.addView(t, ui.wide(14));
        l.addView(e, ui.wide(6));
        return e;
    }
    private static void label(TextView name, EditText e) {
        e.setId(View.generateViewId());
        name.setLabelFor(e.getId());
    }

    private boolean filling;
    private String[] fromState() { return new String[]{state.host, String.valueOf(state.port), state.topic, state.user, state.clientId}; }
    private String[] readForm() { return new String[]{read(host), read(port), read(topic), read(user), read(client)}; }
    private static String read(EditText e) { return e.getText().toString().trim(); }
    private void fillForm(String[] v) {
        filling = true;
        EditText[] e = {host, port, topic, user, client};
        for (int i = 0; i < e.length; i++) if (v[i] != null && !v[i].equals(e[i].getText().toString())) e[i].setText(v[i]);
        filling = false;
    }

    private void toggleForwarding() {
        if (state.forward) {
            actions.broker(false, state.host, state.port, state.topic, state.user, "");
            return;
        }
        String h = read(host), t = read(topic);
        int p = 0;
        try { p = Integer.parseInt(read(port)); } catch (NumberFormatException ignored) { }
        String error = "";
        EditText bad = null;
        if (h.isEmpty() || h.contains("/") || h.contains(" ")) { error = "Enter the server name without https:// or a path."; bad = host; }
        else if (p < 1 || p > 65535) { error = "Enter a port from 1 to 65535."; bad = port; }
        else if (t.isEmpty() || t.contains("#") || t.contains("+")) { error = "Enter a topic without # or +."; bad = topic; }
        UiTheme.set(formError, error);
        UiTheme.show(formError, bad != null);
        if (bad != null) { bad.requestFocus(); return; }
        String secret = password.getText().toString();
        password.setText("");
        formTouched = true; // The host may still ask for confirmation, so keep the entries.
        hideKeyboard();
        actions.clientId(read(client));
        actions.broker(true, h, p, t, read(user), secret);
    }

    /* ------------------------------------------------------------------ Snapshots to views */

    private void render() {
        if (!built) return;
        ScreenState s = state;
        boolean running = s.recording || s.saving, showLive = s.connected || running || s.waiting;
        UiTheme.show(demoStrip, s.demo);
        UiTheme.show(elsewhere, page != MEASURE && s.recording);
        UiTheme.show(notice, !s.notice.isEmpty());
        UiTheme.set(noticeText, s.notice);
        if (page != MEASURE && s.recording) {
            UiTheme.set(elsewhere, "Recording " + time(s.elapsed) + ". Show");
            elsewhere.setContentDescription("Recording. Show measurement");
        }
        for (int i = 0; i < 3; i++) {
            UiTheme.show(pages[i], i == page);
            boolean on = i == page;
            if (tabs[i].isSelected() != on || tabs[i].getCompoundDrawables()[1] == null) {
                int color = on ? ui.sum : ui.muted;
                tabs[i].setSelected(on);
                tabs[i].setTextColor(on ? ui.ink : ui.muted);
                tabs[i].setCompoundDrawables(null, new UiIcon((Integer) tabs[i].getTag(), color, ui.dp(24)), null, null);
            }
        }
        if (page == MEASURE) {
            updateField(running, showLive);
            UiTheme.show(setup, !showLive);
            UiTheme.show(live, showLive);
            if (showLive) updateLive(); else updateConnect();
            updateActions(running, showLive);
        } else if (page == SESSIONS) updateSessions();
        else updateSettings();
    }

    private void updateField(boolean running, boolean showLive) {
        ScreenState s = state;
        UiTheme.set(device, showLive ? s.device.isEmpty() ? "Sensor" : s.device : "Fieldline");
        UiTheme.show(battery, showLive && s.battery >= 0);
        UiTheme.set(battery, "Battery " + s.battery + "%");
        battery.setTextColor(s.battery >= 0 && s.battery <= 15 ? ui.warn : ui.fieldMuted);
        UiTheme.show(sensorScroll, s.sensors.size() > 1);
        if (s.sensors.size() > 1) sync(sensorChips, s.sensors.keySet(), id -> {
            TextView t = chip(true);
            t.setOnClickListener(v -> actions.focus(id));
            return t;
        }, (v, id) -> choose((TextView) v, s.sensors.get(id), id.equals(s.deviceId), true), false);

        UiTheme.show(heroLabel, showLive);
        UiTheme.show(metrics, showLive);
        UiTheme.show(clockRow, showLive);
        UiTheme.set(heroLabel, running ? "Recording time" : "Heart rate");
        UiTheme.show(heroUnit, showLive && !running && s.hr > 0);
        String big = !showLive ? "Record from a heart sensor" : running ? time(s.elapsed) : s.hr > 0 ? String.valueOf(s.hr) : "–";
        float size = !showLive ? 34 : running && big.length() > 7 ? 50 : 60;
        if (hero.getTag() == null || (Float) hero.getTag() != size) {
            hero.setTag(size);
            if (showLive) hero.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size * Math.max(.85f, Math.min(1.2f, ui.fontScale())));
            else hero.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
            hero.setMaxLines(showLive ? 1 : 4);
            hero.setTypeface(showLive ? UiTheme.LIGHT : UiTheme.MEDIUM);
            hero.setLetterSpacing(showLive ? -.035f : -.015f);
        }
        UiTheme.set(hero, big);
        if (running) hero.setContentDescription(spoken(s.elapsed)); else hero.setContentDescription(!showLive ? null : s.hr > 0 ? null : "No reading");
        UiTheme.set(status, s.status);
        UiTheme.show(saveOff, showLive && !s.saveData);
        // Old numbers stay readable but must not pass for live ones.
        UiTheme.show(stale, s.waiting);
        UiTheme.set(stale, s.hr > 0 || s.rr > 0 ? "No new data. These readings are old." : "Waiting for data from the sensor.");
        float now = s.waiting ? .6f : 1;
        if (mRr.view.getAlpha() != now) { mRr.view.setAlpha(now); mHeart.view.setAlpha(now); }
        hero.setAlpha(s.waiting && !running ? .6f : 1);

        UiTheme.show(mHeart.view, running);
        mHeart.set(s.hr > 0 ? n(s.hr) : "–", s.hr > 0);
        mRr.set(s.rr > 0 ? n(s.rr) : "–", s.rr > 0);
        UiTheme.show(mRows.view, running);
        mRows.set(compact(s.rows), true);
        mRows.view.setContentDescription("Rows, " + n(s.rows));
        UiTheme.show(mMarks.view, running);
        mMarks.set(n(s.markers), true);

        int kind = s.clockWarning ? UiIcon.WARN : s.checked > 0 && passed(s.clock) ? UiIcon.OK : UiIcon.CLOCK;
        if (clockIcon.getTag() == null || (Integer) clockIcon.getTag() != kind) {
            clockIcon.setTag(kind);
            clockIcon.setImageDrawable(new UiIcon(kind, kind == UiIcon.WARN ? ui.warn : kind == UiIcon.OK ? ui.ok : ui.fieldMuted, ui.dp(24)));
        }
        UiTheme.set(clockText, s.clock);
        UiTheme.show(clockDetail, s.checked > 0 && s.clockWarning);
        UiTheme.set(clockDetail, n(s.checked) + (s.checked == 1 ? " time step checked" : " time steps checked"));
    }

    /** The pass icon needs a sentence that reports a pass. "Timing off" or a running check keeps the neutral clock. */
    private static boolean passed(String clock) { return clock.contains("match") || clock.contains("verified"); }

    private void updateConnect() {
        ScreenState s = state;
        UiTheme.enable(scanFirst, !s.connecting);
        scanButton(scanFirst, "Scan for sensors", UiTheme.MAIN);
        nearFirst.update();
        UiTheme.show(cancelConnect, s.connecting);
    }
    private void scanButton(Button b, String idle, int style) {
        String text = state.scanning ? "Stop scanning" : idle;
        if (TextUtils.equals(b.getText(), text) && b.getTag() != null) return;
        b.setText(text);
        b.setTag(text);
        ui.restyle(b, state.scanning ? UiTheme.PLAIN : style, UiIcon.SEARCH);
    }

    private void updateActions(boolean running, boolean showLive) {
        ScreenState s = state;
        UiTheme.show(recordBar, showLive);
        UiTheme.show(record, !s.recording);
        UiTheme.show(runBar, s.recording);
        UiTheme.show(stop, s.recording);
        UiTheme.set(record, s.saving ? "Saving recording…" : s.saveData ? "Start recording" : "Start without saving");
        UiTheme.enable(record, !s.saving && s.connected && !s.connecting && !s.selected.isEmpty());
        String text = s.markerOpen ? "End marker" : "Marker";
        if (!TextUtils.equals(mark.getText(), text)) {
            mark.setText(text);
            mark.setContentDescription(s.markerOpen ? "End marker" : "Start marker");
            ui.restyle(mark, s.markerOpen ? UiTheme.MAIN : UiTheme.PLAIN, icons ? UiIcon.FLAG : -1);
        }
        UiTheme.show(noteButton, !s.markerOpen);
    }

    private void updateLive() {
        ScreenState s = state;
        boolean locked = s.recording || s.saving;
        // Keep the reader's graph while its stream exists. Otherwise pick the most telling one.
        Set<String> graphs = new LinkedHashSet<>();
        for (String k : ScreenState.STREAMS) if (s.active.contains(k) || s.selected.contains(k) || s.plots.containsKey(k)) graphs.add(k);
        if (!picked || !graphs.contains(stream) && !s.available.contains(stream)) {
            picked = false;
            String best = "";
            for (String k : PLOT_FIRST) if (graphs.contains(k)) { best = k; break; }
            if (!best.equals(stream)) { stream = best; paused = false; }
        } else if (!stream.isEmpty()) graphs.add(stream);
        UiTheme.show(chipScroll, graphs.size() > 1);
        sync(chips, graphs, k -> {
            TextView t = chip(false);
            t.setOnClickListener(v -> { stream = k; picked = true; paused = false; updateLive(); });
            return t;
        }, (v, k) -> choose((TextView) v, title(k), k.equals(stream), false), false);
        if (!stream.equals(revealed)) {
            revealed = stream;
            chipScroll.post(() -> {
                for (int i = 0; i < chips.getChildCount(); i++) {
                    View v = chips.getChildAt(i);
                    if (v.isSelected()) chipScroll.smoothScrollTo(v.getLeft() - (chipScroll.getWidth() - v.getWidth()) / 2, 0);
                }
            });
        }
        updatePlot();

        Set<String> offered = new LinkedHashSet<>();
        for (String k : ScreenState.STREAMS) if (s.available.contains(k)) offered.add(k);
        UiTheme.set(streamNote, offered.isEmpty() ? "Waiting for the sensor to list its signals." : locked ? "Locked until you stop recording." : s.selected.isEmpty() ? "Choose at least one signal." : "Choose before you start. More signals use more battery.");
        sync(streamList, offered, StreamRow::new, (v, k) -> ((StreamRow) v).update(k, locked), false);

        String info = s.device;
        if (!s.deviceId.isEmpty() && !s.deviceId.equals(s.device)) info += "\nID " + s.deviceId;
        if (!s.firmware.isEmpty()) info += "\nFirmware " + s.firmware;
        if (s.battery >= 0) info += "\nBattery " + s.battery + "%";
        if (s.values.containsKey("QUALITY")) info += "\nOptical quality " + s.values.get("QUALITY") + " / 100 (SDK)";
        if (s.values.containsKey("CONTACT")) info += "\nSkin contact · " + s.values.get("CONTACT");
        UiTheme.set(sensorInfo, info.trim());
        UiTheme.show(sensorNote, locked);
        UiTheme.show(scanMore, !s.demo && !locked);
        scanButton(scanMore, "Add another sensor", UiTheme.PLAIN);
        UiTheme.enable(scanMore, !s.connecting);
        UiTheme.show(nearMore.view, !s.demo && !locked && (s.scanning || s.connecting || !s.nearby.isEmpty()));
        nearMore.update();
        UiTheme.set(disconnect, s.demo ? "End demonstration" : s.connected || s.device.isEmpty() ? "Disconnect" : "Stop waiting for sensor");
        UiTheme.enable(disconnect, !locked);
    }

    private void updatePlot() {
        ScreenState s = state;
        Map<String, float[]> many = everySensor(stream);
        boolean can = many.size() > 1, all = can && overlay;
        UiTheme.show(overlayButton, can);
        flip(overlayButton, all, "All sensors", "All sensors");
        flip(pauseButton, paused, "Pause graph", "Resume graph");
        flip(holdButton, held, "Hold scale", "Scale held");
        UiTheme.set(plotName, stream.isEmpty() ? "No signal selected" : title(stream));
        String config = s.settings.get(stream);
        UiTheme.set(plotInfo, config == null ? "" : config);
        UiTheme.show(plotInfo, config != null && !config.isEmpty());
        if (paused) return;
        String value = s.values.get(stream);
        UiTheme.set(plotValue, value == null || all ? "" : value);
        List<float[]> data = new ArrayList<>();
        List<Integer> tint = new ArrayList<>();
        List<String> names = new ArrayList<>(s.sensors.keySet());
        if (all) for (Map.Entry<String, float[]> e : many.entrySet()) { data.add(e.getValue()); tint.add(color(names.indexOf(e.getKey()))); }
        else { data.add(s.plots.get(stream)); tint.add(color(names.size() < 2 ? 0 : names.indexOf(s.deviceId))); }
        plot.show(stream, unit(stream), data, tint);
        UiTheme.show(legend, all);
        if (all) sync(legend, many.keySet(), id -> {
            TextView t = ui.text("", 14, ui.ink, UiTheme.REGULAR);
            t.setPadding(0, ui.dp(3), 0, ui.dp(3));
            t.setCompoundDrawablePadding(ui.dp(8));
            return t;
        }, (v, id) -> {
            TextView t = (TextView) v;
            String name = s.sensors.get(id);
            UiTheme.set(t, name == null ? id : name);
            int c = color(names.indexOf(id));
            if (t.getTag() != null && (Integer) t.getTag() == c) return;
            t.setTag(c);
            android.graphics.drawable.GradientDrawable key = ui.shape(c, 2, 0);
            key.setBounds(0, 0, ui.dp(18), ui.dp(4));
            t.setCompoundDrawablesRelative(key, null, null, null);
        }, false);
    }
    private int color(int i) {
        int[] c = ui.dark ? new int[]{0xFF3A9FC2, 0xFFC9812B, 0xFFE8F0F3} : new int[]{0xFF0F7C9E, 0xFFB8650A, 0xFF12232C};
        return i < 0 ? c[0] : i < c.length ? c[i] : ui.muted; // Further sensors stay neutral instead of repeating a colour.
    }
    /** Accepts both device to stream and stream to device order. */
    private Map<String, float[]> everySensor(String k) {
        Map<String, float[]> out = new LinkedHashMap<>();
        Map<String, float[]> direct = state.byDevice.get(k);
        if (direct != null) out.putAll(direct);
        else for (Map.Entry<String, Map<String, float[]>> e : state.byDevice.entrySet())
            if (e.getValue() != null && e.getValue().get(k) != null) out.put(e.getKey(), e.getValue().get(k));
        return out;
    }
    private void flip(Button b, boolean on, String off, String text) {
        String want = on ? text : off;
        if (TextUtils.equals(b.getText(), want) && b.isSelected() == on) return;
        b.setText(want);
        b.setSelected(on);
        b.setBackground(ui.press(on ? ui.ink : ui.sheet, 12, on ? ui.ink : ui.line, on ? ui.page : ui.ink));
        b.setTextColor(on ? ui.page : ui.ink);
    }

    private void updateSessions() {
        ScreenState s = state;
        int count = s.sessions.size();
        UiTheme.set(sessionCount, count == 0 ? "No recordings yet" : count == 1 ? "1 recording" : n(count) + " recordings");
        UiTheme.show(sessionEmpty, count == 0);
        if (!s.sessions.containsKey(opened)) opened = "";
        sync(sessionList, s.sessions.keySet(), SessionRow::new, (v, k) -> ((SessionRow) v).update(s.sessions.get(k), k.equals(opened)), true);
    }

    private void updateSettings() {
        ScreenState s = state;
        boolean locked = s.recording || s.saving;
        UiTheme.show(settingsNote, locked);
        check(saveData, s.saveData); check(keepOn, s.keepScreenOn); check(beep, s.beep); check(highRate, s.highRate); check(sdk, s.sdkMode);
        UiTheme.enable(saveData, !locked); UiTheme.enable(highRate, !locked); UiTheme.enable(sdk, !locked); UiTheme.enable(chooseFolder, !locked);
        ui.label(folder, "Storage", s.folder);
        UiTheme.set(mqttStatus, "MQTT · " + s.mqtt);
        UiTheme.set(forward, s.forward ? "Stop forwarding" : "Start forwarding");
        for (EditText e : new EditText[]{host, port, topic, client, user, password}) UiTheme.enable(e, !s.forward);
        if (s.forward) fillForm(fromState());
        else if (!formTouched && !s.clientId.isEmpty() && !client.hasFocus()) fillForm(new String[]{null, null, null, null, s.clientId});
    }
    private static void check(Switch s, boolean on) { if (s.isChecked() != on) s.setChecked(on); }

    /* ------------------------------------------------------------------ Parts */

    private interface Make { View make(String key); }
    private interface Bind { void bind(View v, String key); }

    /** Adds, removes and updates keyed rows without rebuilding. Existing rows only move when order matters. */
    private static void sync(LinearLayout box, Collection<String> keys, Make make, Bind bind, boolean ordered) {
        for (int i = box.getChildCount() - 1; i >= 0; i--) if (!keys.contains((String) box.getChildAt(i).getTag(KEY))) box.removeViewAt(i);
        int at = 0;
        for (String k : keys) {
            View v = null;
            for (int i = 0; i < box.getChildCount(); i++) if (k.equals(box.getChildAt(i).getTag(KEY))) { v = box.getChildAt(i); break; }
            if (v == null) {
                v = make.make(k);
                v.setTag(KEY, k);
                box.addView(v, Math.min(at, box.getChildCount()));
            } else if (ordered && box.indexOfChild(v) != at) {
                box.removeView(v);
                box.addView(v, Math.min(at, box.getChildCount()));
            }
            bind.bind(v, k);
            at++;
        }
    }
    private static final int KEY = 0x7F0F1E1D; // Application range, as setTag requires.

    private TextView chip(boolean onField) {
        TextView t = ui.text("", 15, ui.ink, UiTheme.MEDIUM);
        t.setMinHeight(ui.dp(48));
        t.setGravity(Gravity.CENTER);
        t.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(8));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.setMarginEnd(ui.dp(8));
        t.setLayoutParams(p);
        button(t);
        return t;
    }
    private void choose(TextView t, String text, boolean on, boolean onField) {
        UiTheme.set(t, text);
        if (t.isSelected() == on && t.getTag() != null) return;
        t.setTag(on);
        t.setSelected(on);
        int fill = onField ? on ? ui.fieldInk : ui.field : on ? ui.ink : ui.sheet;
        int ink = onField ? on ? 0xFF0C3846 : ui.fieldInk : on ? ui.page : ui.ink;
        t.setTextColor(ink);
        t.setBackground(ui.press(fill, 12, on ? fill : onField ? ui.fieldLine : ui.line, ink));
    }

    private static void button(View v) {
        v.setClickable(true);
        v.setFocusable(true);
        v.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View h, AccessibilityNodeInfo i) {
                super.onInitializeAccessibilityNodeInfo(h, i);
                i.setClassName(Button.class.getName());
            }
        });
    }

    private final class Metric {
        final LinearLayout view = ui.column();
        private final TextView value, unit;
        Metric(String name, String units) {
            TextView t = ui.text(name, 13, ui.fieldMuted, UiTheme.REGULAR);
            t.setMaxLines(1);
            t.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout r = ui.row();
            r.setBaselineAligned(true);
            value = ui.text("", 22, ui.fieldInk, UiTheme.MEDIUM);
            value.setMaxLines(1);
            unit = ui.text(units, 13, ui.fieldMuted, UiTheme.REGULAR);
            unit.setMaxLines(1);
            r.addView(value);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
            p.setMarginStart(ui.dp(3));
            if (!units.isEmpty()) r.addView(unit, p);
            view.addView(t);
            view.addView(r);
            view.setPaddingRelative(0, 0, ui.dp(8), 0);
        }
        void set(String v, boolean known) { UiTheme.set(value, v); UiTheme.show(unit, known); }
    }

    private final class Nearby {
        final LinearLayout view = ui.column();
        private final LinearLayout list = ui.column();
        private final TextView empty = ui.small("");
        Nearby() { view.addView(empty); view.addView(list); }
        void update() {
            ScreenState s = state;
            Set<String> ids = new LinkedHashSet<>(s.nearby.keySet());
            ids.removeAll(s.sensors.keySet());
            UiTheme.set(empty, s.scanning ? "Looking for sensors…" : "");
            UiTheme.show(empty, ids.isEmpty() && s.scanning);
            // New finds go to the end, so a row never moves under a finger.
            sync(list, ids, id -> {
                TextView t = ui.body("");
                t.setGravity(Gravity.CENTER_VERTICAL);
                t.setMinHeight(ui.dp(68));
                t.setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(10));
                t.setBackground(ui.press(ui.soft, 12, 0, ui.ink));
                t.setLayoutParams(ui.wide(8));
                button(t);
                t.setOnClickListener(v -> { connectingTo = id; actions.connect(id); render(); });
                return t;
            }, (v, id) -> {
                String[] p = parts(s.nearby.get(id));
                boolean busy = s.connecting && id.equals(connectingTo);
                ui.label((TextView) v, p[0], busy ? "Connecting…" : p[1].isEmpty() ? "Tap to connect" : p[1]);
                UiTheme.enable(v, !s.connecting || busy);
                v.setClickable(!s.connecting);
            }, false);
        }
    }

    private final class StreamRow extends FrameLayout {
        private final Switch toggle = ui.toggle();
        private ImageButton setup;
        StreamRow(String k) {
            super(activity);
            toggle.setOnClickListener(v -> actions.toggle(k));
            addView(toggle, new LayoutParams(-1, -2));
            if (CONFIGURABLE.contains(k)) {
                setup = new ImageButton(activity);
                setup.setImageDrawable(new UiIcon(UiIcon.SETTINGS, ui.ink, ui.dp(24)));
                setup.setBackground(ui.press(ui.sheet, 12, 0, ui.ink));
                setup.setContentDescription(title(k) + " settings");
                setup.setOnClickListener(v -> actions.settings(k));
                // Sits in the gap the toggle keeps between its label and its track.
                toggle.setSwitchPadding(ui.dp(72));
                LayoutParams p = new LayoutParams(ui.dp(48), ui.dp(48), Gravity.END | Gravity.CENTER_VERTICAL);
                p.setMarginEnd(ui.dp(64));
                addView(setup, p);
            }
            setLayoutParams(ui.wide(0));
        }
        void update(String k, boolean locked) {
            ScreenState s = state;
            String config = s.settings.get(k);
            boolean on = s.selected.contains(k);
            ui.label(toggle, title(k), on && !s.active.contains(k) ? "Selected, waiting for data" : on && config != null && !config.isEmpty() ? config : describe(k));
            check(toggle, on);
            UiTheme.enable(toggle, !locked);
            if (setup != null) UiTheme.enable(setup, !locked);
        }
    }

    private final class SessionRow extends LinearLayout {
        private final TextView head = ui.body("");
        private final LinearLayout tools = ui.column();
        private Boolean open;
        SessionRow(String k) {
            super(activity);
            setOrientation(VERTICAL);
            head.setMinHeight(ui.dp(76));
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.setLineSpacing(ui.dp(2), 1);
            head.setPadding(0, ui.dp(12), 0, ui.dp(12));
            head.setBackground(ui.press(ui.sheet, 6, 0, ui.ink));
            button(head);
            head.setOnClickListener(v -> { opened = k.equals(opened) ? "" : k; updateSessions(); });
            addView(head, ui.wide(0));
            LinearLayout a = ui.row(), b = ui.row();
            a.addView(small("Details", ui.ink, v -> actions.review(k)), ui.share(1, 0));
            a.addView(small("Share", ui.ink, v -> actions.share(k)), ui.share(1, 8));
            b.addView(small("Save a copy", ui.ink, v -> actions.export(k)), ui.share(1, 0));
            b.addView(small("Delete", ui.danger, v -> actions.remove(k)), ui.share(1, 8));
            tools.addView(a, ui.wide(0));
            tools.addView(b, ui.wide(8));
            tools.setPadding(0, ui.dp(2), 0, ui.dp(18));
            addView(tools, ui.wide(0));
            addView(ui.rule(ui.line));
            setLayoutParams(ui.wide(0));
        }
        private Button small(String t, int color, OnClickListener l) {
            Button b = ui.button(t, UiTheme.PLAIN, -1);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            b.setTextColor(color);
            b.setOnClickListener(l);
            return b;
        }
        void update(String description, boolean show) {
            String[] p = parts(description);
            ui.label(head, p[0], p[1]);
            if (open != null && open == show) return;
            open = show;
            UiTheme.show(tools, show);
            head.setCompoundDrawablesRelative(null, null, new UiIcon(show ? UiIcon.UP : UiIcon.DOWN, ui.muted, ui.dp(24)), null);
            head.setCompoundDrawablePadding(ui.dp(12));
            if (Build.VERSION.SDK_INT >= 30) head.setStateDescription(show ? "Expanded" : "Collapsed");
        }
    }

    /* ------------------------------------------------------------------ Words and numbers */

    /** First line, or the text before the first separator, becomes the title. */
    private static String[] parts(String s) {
        if (s == null) s = "";
        for (String sep : new String[]{"\n", " · "}) {
            int i = s.indexOf(sep);
            if (i > 0) return new String[]{s.substring(0, i).trim(), s.substring(i + sep.length()).trim()};
        }
        return new String[]{s.trim(), ""};
    }
    private static String title(String k) {
        switch (k) {
            case "HR": return "Heart rate";
            case "RR": return "RR intervals";
            case "HRV": return "HRV";
            case "ACC": return "Acceleration";
            case "PPI": return "Pulse intervals";
            case "GYRO": return "Rotation";
            case "MAG": return "Magnetic field";
            default: return k; // ECG and PPG are the familiar names
        }
    }
    private static String describe(String k) {
        switch (k) {
            case "HR": return "Beats per minute";
            case "RR": return "Time between heartbeats";
            case "HRV": return "RMSSD over up to 60 unfiltered RR intervals";
            case "ECG": return "Electrical signal of the heart";
            case "ACC": return "Movement on three axes";
            case "PPG": return "Optical pulse signal";
            case "PPI": return "Time between optical pulses";
            case "GYRO": return "Turning speed on three axes";
            case "MAG": return "Compass signal on three axes";
            default: return "";
        }
    }
    private static String unit(String k) {
        switch (k) {
            case "HR": return "bpm";
            case "RR": case "PPI": case "HRV": return "ms";
            case "ECG": return "µV";
            case "ACC": return "mg, magnitude";
            case "GYRO": return "°/s, magnitude";
            case "MAG": return "G, magnitude";
            case "PPG": return "raw, first channel";
            default: return "";
        }
    }
    private static String n(long v) { return String.format(Locale.getDefault(), "%,d", v); }
    private static String compact(long v) {
        return v < 100000 ? n(v) : v < 10000000 ? String.format(Locale.getDefault(), v < 1000000 ? "%.0fk" : "%.2fM", v < 1000000 ? v / 1e3 : v / 1e6) : String.format(Locale.getDefault(), "%.1fM", v / 1e6);
    }
    private static String time(long ms) {
        long s = Math.max(0, ms) / 1000;
        return s < 3600 ? String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60) : String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60);
    }
    private static String spoken(long ms) {
        long s = Math.max(0, ms) / 1000, h = s / 3600, m = s / 60 % 60;
        return (h > 0 ? h + (h == 1 ? " hour " : " hours ") : "") + (h > 0 || m > 0 ? m + (m == 1 ? " minute " : " minutes ") : "") + s % 60 + (s % 60 == 1 ? " second" : " seconds");
    }

    private void hideKeyboard() {
        View f = root.findFocus();
        if (!(f instanceof EditText)) return;
        InputMethodManager m = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (m != null) m.hideSoftInputFromWindow(f.getWindowToken(), 0);
        f.clearFocus();
    }

    /** Rebuilds when the window crosses the two pane width or the night setting changes, and keeps the place. */
    private final class Root extends FrameLayout {
        Root(Context c) { super(c); setId(ROOT_ID); setFocusableInTouchMode(true); }
        @Override protected void onDetachedFromWindow() { if (dialog != null) dialog.dismiss(); super.onDetachedFromWindow(); }
        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            float d = getResources().getDisplayMetrics().density;
            // Width only: an open keyboard changes the height and must not switch layouts.
            boolean next = w == ow ? wide : isWide(w / d, h / d);
            if (next != wide) { wide = next; main.post(LoggerScreen.this::build); }
        }
        @Override protected void onConfigurationChanged(Configuration c) {
            super.onConfigurationChanged(c);
            if (ui.dark != UiTheme.night(activity)) main.post(LoggerScreen.this::build);
        }
        @Override protected Parcelable onSaveInstanceState() {
            Bundle b = new Bundle();
            b.putParcelable("view", super.onSaveInstanceState());
            b.putInt("page", page);
            b.putString("stream", stream);
            b.putBoolean("picked", picked);
            b.putBoolean("overlay", overlay);
            b.putString("opened", opened);
            if (formTouched) b.putStringArray("form", readForm());
            return b;
        }
        @Override protected void onRestoreInstanceState(Parcelable p) {
            if (!(p instanceof Bundle)) { super.onRestoreInstanceState(p); return; }
            Bundle b = (Bundle) p;
            super.onRestoreInstanceState(b.getParcelable("view"));
            page = b.getInt("page");
            stream = b.getString("stream", "");
            picked = b.getBoolean("picked");
            overlay = b.getBoolean("overlay");
            opened = b.getString("opened", "");
            String[] f = b.getStringArray("form");
            if (f != null) { formTouched = true; fillForm(f); }
            render();
        }
    }
}
