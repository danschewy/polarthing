package org.fieldline.rr;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A document viewer and writer demonstration, independent of any sensor or account. */
public final class MainActivity extends Activity {
    private static final int OPEN = 1, EXPORT = 2;
    private static final int LIGHT = 0xfff3f9fa, SOFT = 0xffb0cad3;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private int field, sheet, page, ink, muted, original, sum, line;
    private RrFile report, pendingExport;
    private boolean demo = true, fixed, busy;
    private Uri source;
    private String message = "";

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(0x00000000);
        getWindow().setNavigationBarColor(0x00000000);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        loadDemo(false);
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        render();
    }

    @Override public void onDestroy() {
        worker.shutdown();
        super.onDestroy();
    }

    private void loadDemo(boolean corrected) {
        source = null;
        demo = true;
        fixed = corrected;
        message = "";
        try (InputStream input = getAssets().open("demo-rr.txt")) {
            report = RrFile.read(input);
            if (fixed) report = correctedDemo(report);
        } catch (IOException e) {
            report = null;
            message = "Could not read the demonstration.";
        }
        render();
    }

    // Only the known 32-row synthetic fixture is regenerated. No real dates are inferred.
    private RrFile correctedDemo(RrFile fixture) throws IOException {
        if (fixture.rows() != fixture.points().size()) throw new IOException("Incomplete fixture");
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS", Locale.ROOT);
        LocalDateTime start = LocalDateTime.of(2000, 1, 1, 12, 0);
        StringBuilder text = new StringBuilder("Phone timestamp;RR-interval [ms]\r\n");
        long offset = 0;
        for (RrFile.Point point : fixture.points()) {
            text.append(fmt.format(start.plusNanos(offset))).append(';').append(point.rrMs).append("\r\n");
            offset = RrClock.advanceNanos(offset, point.rrMs);
        }
        return RrFile.read(new ByteArrayInputStream(text.toString().getBytes(StandardCharsets.UTF_8)));
    }

    private void choose(int mode) {
        Intent i = new Intent(mode == OPEN ? Intent.ACTION_OPEN_DOCUMENT : Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.putExtra(Intent.EXTRA_LOCAL_ONLY, true);
        i.setType(mode == OPEN ? "*/*" : "text/csv");
        if (mode == EXPORT) i.putExtra(Intent.EXTRA_TITLE, demo ? "synthetic-rr-elapsed.csv" : "rr-elapsed.csv");
        pendingExport = mode == EXPORT ? report : null;
        try {
            startActivityForResult(i, mode);
        } catch (android.content.ActivityNotFoundException e) {
            message = "No local document picker is available.";
            render();
        }
    }

    @Override protected void onActivityResult(int mode, int code, Intent data) {
        super.onActivityResult(mode, code, data);
        RrFile selected = pendingExport;
        pendingExport = null;
        if (code != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        if (mode == EXPORT && (selected == null || selected != report)) {
            message = "The check was interrupted. Open the source file again before saving.";
            render();
            return;
        }
        if (!"content".equals(uri.getScheme()) || uri.equals(source) && mode == EXPORT) {
            message = "Choose a separate local document.";
            render();
            return;
        }
        if (mode == OPEN) {
            source = uri;
            report = null;
            demo = fixed = false;
        } else if (mode != EXPORT || report == null || !report.canExport()) return;
        final RrFile current = report;
        busy = true;
        message = mode == OPEN ? "Checking each row…" : "Writing a new CSV…";
        render();
        worker.execute(() -> {
            try {
                if (mode == OPEN) {
                    RrFile loaded;
                    try (InputStream in = getContentResolver().openInputStream(uri)) {
                        if (in == null) throw new IOException();
                        loaded = RrFile.read(in);
                    }
                    finishTask(loaded, "");
                } else {
                    try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                        if (out == null) throw new IOException();
                        try (Writer csv = new BufferedWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8))) {
                            current.writeCsv(csv);
                        }
                    }
                    finishTask(current, "CSV saved. Original time labels are unchanged.");
                }
            } catch (IOException | RuntimeException e) {
                String hint = mode == EXPORT ? "Could not finish saving. Discard any partial copy and try again."
                        : "Choose an original two-column RR file of at most 16 MiB.";
                finishTask(current, hint);
            }
        });
    }

    private void finishTask(RrFile file, String status) {
        runOnUiThread(() -> {
            if (isDestroyed() || isFinishing()) return;
            busy = false;
            report = file;
            message = status;
            render();
        });
    }

    private void render() {
        // Keep real documents out of recent-task thumbnails.
        if (demo) getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        boolean night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        field = night ? 0xff0b303c : 0xff0c3846;
        sheet = night ? 0xff152127 : Color.WHITE;
        ink = night ? 0xffe8f0f3 : 0xff12232c;
        muted = night ? 0xffa2b6bf : 0xff4d616c;
        page = night ? 0xff0d1519 : 0xfff1f5f6;
        line = night ? 0xff2c3e47 : 0xffd3dde1;
        original = night ? 0xffe06a3c : 0xffcf4a22;
        sum = night ? 0xff3a9fc2 : 0xff0f7c9e;
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(field);
        scroll.setFillViewport(true);
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        LinearLayout root = stack();
        root.setBackgroundColor(field);
        LinearLayout top = stack(), card = stack();
        top.setPadding(dp(20), dp(18), dp(20), dp(18));
        card.setBackground(round(sheet,20));
        card.setPadding(dp(20),dp(18),dp(20),dp(24));
        add(top, text("RR clock check", 18, LIGHT, true), 0);
        add(top, text(demo ? "SYNTHETIC DEMO   /   " + (fixed ? "64-BIT WRITER" : "LEGACY WRITER")
                        : "LOCAL FILE   /   RR INTERVALS", 12, 0xffffd9a8, true), 16);
        if (report != null) {
            TextView time = text(duration(report.elapsedMs()), 56, LIGHT, false);
            time.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            time.setSingleLine(true);
            time.setAutoSizeTextTypeUniformWithConfiguration(22,56,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            time.setMinHeight(dp(70));
            add(top, time, 2);
            add(top, text("Elapsed time from RR intervals", 14, SOFT, false), 0);
            String head, description;
            int accent = 0xffffc48a;
            switch (report.status()) {
                case OVERFLOW:
                    head = "Labels lose " + seconds(report.deltaMs());
                    description = count(report.informative()) + " long " + (report.informative()==1 ? "interval" : "intervals")
                            + ". Every label matches 32-bit overflow.";
                    break;
                case CONSISTENT:
                    head = "Time labels match";
                    description = "All steps match, including the long intervals.";
                    accent = 0xff8fe0b4;
                    break;
                case MIXED:
                    head = "Time labels differ";
                    description = "Neither rule explains the whole file. Check for gaps or clock changes.";
                    break;
                default:
                    head = "No long step to test";
                    description = "This file cannot reveal the overflow.";
                    accent = SOFT;
            }
            LinearLayout status = stack();
            status.setBackground(round(night ? 0xff144251 : 0xff164a5a,12));
            status.setPadding(dp(14),dp(12),dp(14),dp(12));
            add(status, text(head,19,accent,true),0);
            add(status, text(description,14,LIGHT,false),4);
            add(top,status,16);
        }
        if (!message.isEmpty()) {
            TextView msg = text(message,15,LIGHT,false);
            msg.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            add(top,msg,12);
        }
        if (report != null) {
            LinearLayout stats = new LinearLayout(this);
            metric(stats,"Rows",count(report.rows()));
            metric(stats,"Backward steps",count(report.backward()));
            add(card,stats,0);
            add(card,text("Elapsed time by row",16,ink,true),20);
            ClockPlot chart = new ClockPlot(report);
            chart.setContentDescription("Final printed span " + seconds(report.printedMs())
                    + ". Sum of intervals to last row " + seconds(report.elapsedMs()) + ".");
            card.addView(chart, new LinearLayout.LayoutParams(-1, dp(137)));
            add(card,text(fixed ? "━  RR sum     ┄  Corrected labels" : "━  RR sum     ┄  Original labels",13,muted,false),2);
            if (!report.examples().isEmpty()) {
                RrFile.Example first = report.examples().get(0);
                add(card,text("Row " + count(first.index+1) + "     " + count(first.rrMs) + " ms interval",14,ink,true),16);
                add(card,text("Next label moved " + count(first.stepMs) + " ms.",14,muted,false),2);
            }
        }
        if (!busy) {
            if (demo && report != null) action(card,fixed ? "Show legacy example" : "Try corrected writer",
                    true, v -> loadDemo(!fixed));
            action(card,"Open RR file",!demo || report == null,v -> choose(OPEN));
            if (report != null && report.canExport()) {
                action(card,demo ? "Save demo CSV" : "Save CSV with elapsed time",!demo,v -> choose(EXPORT));
            }
            if (!demo) action(card,"Clear file",false,v -> loadDemo(false));
        }
        add(card,text("Local files only · 16 MiB limit\nThe RR sum ends at the start of the final interval. It cannot restore wall time. CSV copies keep the original private time labels.",13,muted,false),16);
        if (getResources().getConfiguration().screenWidthDp>=720) {
            root.setOrientation(LinearLayout.HORIZONTAL);
            root.addView(top,new LinearLayout.LayoutParams(0,-2,1));
            root.addView(card,new LinearLayout.LayoutParams(0,-2,1));
        } else {
            add(root,top,0);
            add(root,card,0);
        }
        scroll.addView(root);
        setContentView(scroll);
    }


    private final class ClockPlot extends View {
        private final RrFile data;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final PathEffect dashed = new DashPathEffect(new float[]{dp(7),dp(5)},0);
        ClockPlot(RrFile data) { super(MainActivity.this); this.data=data; }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            List<RrFile.Point> rows=data.points();
            long min=0, max=data.elapsedMs();
            for (RrFile.Point row:rows) {
                min=Math.min(min,row.printedMs);
                max=Math.max(max,row.printedMs);
            }
            float w=getWidth()-dp(4), h=getHeight()-dp(24);
            p.setStyle(Paint.Style.STROKE);
            p.setPathEffect(null);
            p.setStrokeWidth(dp(1));
            p.setColor(line);
            for (int i=0;i<5;i++) {
                float y=dp(12)+h*i/4;
                canvas.drawLine(0,y,getWidth(),y,p);
            }
            for (int series=0;series<2;series++) {
                path.reset();
                for (RrFile.Point row:rows) {
                    long yValue=series==0?row.elapsedMs:row.printedMs;
                    float x=dp(2)+w*row.index/(data.rows()-1);
                    float y=dp(12)+h*(max-yValue)/Math.max(1L,max-min);
                    if (row.index==0) path.moveTo(x,y);
                    else path.lineTo(x,y);
                }
                p.setStrokeWidth(dp(series==0?3:2));
                p.setPathEffect(series==0?null:dashed);
                p.setColor(series==0?sum:original);
                canvas.drawPath(path,p);
            }
        }
    }

    private void metric(LinearLayout parent, String key, String value) {
        LinearLayout col=stack();
        add(col,text(key,14,muted,false),0);
        add(col,text(value,25,ink,true),2);
        parent.addView(col,new LinearLayout.LayoutParams(0,-2,1));
    }

    private int dp(int size) { return Math.round(size*getResources().getDisplayMetrics().density); }
    private LinearLayout stack() {
        LinearLayout layout=new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }
    private TextView text(String s,int size,int color,boolean bold) {
        TextView t=new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setTypeface(Typeface.create("sans-serif"+(bold?"-medium":""),Typeface.NORMAL));
        t.setFontFeatureSettings("tnum");
        t.setIncludeFontPadding(false);
        t.setLineSpacing(0,1.1f);
        return t;
    }
    private void add(LinearLayout parent, View v, int margin) {
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);
        params.topMargin=dp(margin);
        parent.addView(v,params);
    }
    private GradientDrawable round(int fill,int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(radius));
        bg.setColor(fill);
        return bg;
    }
    private void action(LinearLayout parent,String name,boolean primary,View.OnClickListener onClick) {
        Button b=new Button(this);
        b.setAllCaps(false);
        b.setText(name);
        b.setTextSize(16);
        b.setTextColor(primary?LIGHT:ink);
        b.setMinHeight(dp(50));
        b.setPadding(dp(12),dp(12),dp(12),dp(12));
        GradientDrawable shape=round(primary?field:page,12);
        if (!primary) shape.setStroke(dp(1),line);
        b.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x444aa8bf),shape,null));
        b.setOnClickListener(onClick);
        add(parent,b,12);
    }
    private static String seconds(long ms) { return String.format(Locale.US,"%,.3f s",ms/1000.0); }
    private static String duration(long ms) {
        return String.format(Locale.US,"%d:%02d:%02d.%03d",ms/3600000,ms/60000%60,ms/1000%60,ms%1000);
    }
    private static String count(long n) { return String.format(Locale.US,"%,d",n); }
}
