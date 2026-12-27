package org.fieldline.logger;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.os.Build;
import android.text.*;
import android.text.style.*;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;

/** Colours, type and the few controls the app is built from. Independent of the activity theme. */
final class UiTheme {
    static final int MAIN = 0, PLAIN = 1, DARK = 2, QUIET = 3;
    static final Typeface REGULAR = Typeface.create("sans-serif", Typeface.NORMAL),
            MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL),
            LIGHT = Typeface.create("sans-serif-light", Typeface.NORMAL);
    final Context context;
    final boolean dark;
    final int page, sheet, ink, muted, line, soft, field, fieldInk = 0xFFF3F9FA, fieldMuted = 0xFFB0CAD3, fieldLine,
            sum, onSum, danger, ok = 0xFF8FE0B4, warn = 0xFFFFC48A, tag = 0xFFFFD9A8, onTag = 0xFF3B2205;
    private final float density;

    static boolean night(Context c) {
        return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    UiTheme(Context c) {
        context = c;
        density = c.getResources().getDisplayMetrics().density;
        dark = night(c);
        page = dark ? 0xFF0D1519 : 0xFFF1F5F6;
        sheet = dark ? 0xFF152127 : 0xFFFFFFFF;
        ink = dark ? 0xFFE8F0F3 : 0xFF12232C;
        muted = dark ? 0xFFA2B6BF : 0xFF4D616C;
        line = dark ? 0xFF2C3E47 : 0xFFD3DDE1;
        soft = dark ? 0xFF1E2D34 : 0xFFE8EEF0;
        field = dark ? 0xFF0B303C : 0xFF0C3846;
        fieldLine = dark ? 0xFF2B5766 : 0xFF33606F;
        sum = dark ? 0xFF3A9FC2 : 0xFF0F7C9E;
        onSum = dark ? 0xFF07161C : 0xFFFFFFFF;
        danger = dark ? 0xFFFF9C85 : 0xFFB3321B;
    }

    int dp(float v) { return Math.round(v * density); }
    float fontScale() { return context.getResources().getConfiguration().fontScale; }

    TextView text(String value, float sp, int color, Typeface face) {
        TextView t = new TextView(context);
        t.setText(value);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(face);
        t.setFontFeatureSettings("tnum");
        return t;
    }
    TextView body(String value) { return text(value, 16, ink, REGULAR); }
    TextView small(String value) { TextView t = text(value, 14, muted, REGULAR); t.setLineSpacing(dp(2), 1); return t; }
    TextView heading(String value) {
        TextView t = text(value, 20, ink, MEDIUM);
        heading(t);
        return t;
    }
    static void heading(TextView t) { if (Build.VERSION.SDK_INT >= 28) t.setAccessibilityHeading(true); }

    /** Text is only replaced when it differs, which keeps frequent snapshots cheap and TalkBack calm. */
    static void set(TextView t, String value) {
        if (value == null) value = "";
        if (!TextUtils.equals(t.getText(), value)) t.setText(value);
    }
    static void show(View v, boolean visible) {
        int want = visible ? View.VISIBLE : View.GONE;
        if (v.getVisibility() != want) v.setVisibility(want);
    }
    static void enable(View v, boolean enabled) {
        if (v.isEnabled() == enabled) return;
        v.setEnabled(enabled);
        v.setAlpha(enabled ? 1 : .5f);
    }

    GradientDrawable shape(int fill, float radius, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radius));
        if (stroke != 0) g.setStroke(Math.max(1, dp(1)), stroke);
        return g;
    }
    Drawable press(int fill, float radius, int stroke, int over) {
        return new RippleDrawable(ColorStateList.valueOf(over & 0x00FFFFFF | 0x33000000), shape(fill, radius, stroke), shape(Color.WHITE, radius, 0));
    }

    Button button(String label, int style, int icon) {
        Button b = new Centered(context);
        b.setAllCaps(false);
        b.setText(label);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        b.setTypeface(MEDIUM);
        b.setLetterSpacing(0);
        b.setStateListAnimator(null);
        b.setMinWidth(0); b.setMinimumWidth(0);
        b.setMinHeight(dp(52)); b.setMinimumHeight(dp(52));
        b.setPadding(dp(16), dp(10), dp(16), dp(10));
        restyle(b, style, icon);
        return b;
    }
    void restyle(Button b, int style, int icon) {
        int fill = style == MAIN ? sum : style == DARK ? ink : style == QUIET ? Color.TRANSPARENT : sheet;
        int text = style == MAIN ? onSum : style == DARK ? page : ink;
        b.setBackground(press(fill, 12, style == PLAIN ? muted : 0, text));
        b.setTextColor(text);
        // Compound icon plus centred text: the icon sits at the start of the control.
        b.setCompoundDrawablesRelative(icon < 0 ? null : new UiIcon(icon, text, dp(22)), null, null, null);
        b.setCompoundDrawablePadding(icon < 0 ? 0 : dp(8));
        b.setGravity(icon < 0 ? Gravity.CENTER : Gravity.START | Gravity.CENTER_VERTICAL);
    }
    /** Keeps an icon next to its label and centres the two together. */
    private static final class Centered extends Button {
        Centered(Context c) { super(c); }
        @Override protected void onDraw(android.graphics.Canvas c) {
            Layout l = getLayout();
            if (l == null || getCompoundDrawablesRelative()[0] == null) { super.onDraw(c); return; }
            float text = 0;
            for (int i = 0; i < l.getLineCount(); i++) text = Math.max(text, l.getLineWidth(i));
            float spare = Math.max(0, getWidth() - getCompoundPaddingLeft() - getCompoundPaddingRight() - text) / 2;
            int save = c.save();
            c.translate(getLayoutDirection() == LAYOUT_DIRECTION_RTL ? -spare : spare, 0);
            super.onDraw(c);
            c.restoreToCount(save);
        }
    }

    Switch toggle() {
        Switch s = new Switch(context);
        s.setMinHeight(dp(64));
        s.setPadding(0, dp(10), 0, dp(10));
        s.setSwitchPadding(dp(20));
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        s.setTextColor(ink);
        s.setGravity(Gravity.CENTER_VERTICAL);
        s.setShowText(false);
        int[][] states = {{android.R.attr.state_checked}, {}};
        s.setThumbDrawable(thumb());
        s.setTrackDrawable(track());
        s.setThumbTintList(new ColorStateList(states, new int[]{onSum, muted}));
        s.setTrackTintList(new ColorStateList(states, new int[]{sum, line}));
        s.setSwitchMinWidth(dp(52));
        s.setBackground(press(Color.TRANSPARENT, 6, 0, ink));
        return s;
    }
    private Drawable thumb() {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(Color.WHITE);
        g.setSize(dp(28), dp(28));
        g.setStroke(dp(8), Color.TRANSPARENT); // Leaves a margin without optical insets, which would shrink the track.
        return g;
    }
    private Drawable track() {
        GradientDrawable g = shape(Color.WHITE, 14, 0);
        g.setSize(dp(52), dp(28));
        return g;
    }
    /** Title and explanation in one control, so the whole row is one target and one spoken item. */
    void label(TextView v, String title, String detail) {
        String key = title + "\n" + detail;
        if (key.equals(v.getTag())) return;
        v.setTag(key);
        SpannableString s = new SpannableString(detail.isEmpty() ? title : key);
        s.setSpan(new TypefaceSpan("sans-serif-medium"), 0, title.length(), 0);
        if (!detail.isEmpty()) {
            s.setSpan(new RelativeSizeSpan(.875f), title.length(), s.length(), 0);
            s.setSpan(new ForegroundColorSpan(muted), title.length(), s.length(), 0);
        }
        v.setText(s);
    }

    EditText input(int type) {
        EditText e = new EditText(context);
        e.setInputType(type);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        e.setTextColor(ink);
        e.setHintTextColor(muted);
        e.setTypeface(REGULAR);
        e.setMinHeight(dp(52));
        e.setPadding(dp(14), dp(10), dp(14), dp(10));
        StateListDrawable bg = new StateListDrawable();
        GradientDrawable on = shape(sheet, 12, 0);
        on.setStroke(dp(2), sum);
        bg.addState(new int[]{android.R.attr.state_focused}, on);
        bg.addState(new int[]{}, shape(sheet, 12, muted));
        e.setBackground(bg);
        e.setSaveEnabled(false);
        return e;
    }

    LinearLayout column() { return stack(LinearLayout.VERTICAL); }
    LinearLayout row() { LinearLayout l = stack(LinearLayout.HORIZONTAL); l.setBaselineAligned(false); return l; }
    private LinearLayout stack(int way) { LinearLayout l = new LinearLayout(context); l.setOrientation(way); return l; }
    View rule(int color) {
        View v = new View(context);
        v.setBackgroundColor(color);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));
        return v;
    }
    LinearLayout.LayoutParams wide(float top) { return at(-1, -2, 0, top); }
    LinearLayout.LayoutParams share(float weight, float start) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, weight);
        p.setMarginStart(dp(start));
        return p;
    }
    LinearLayout.LayoutParams at(int w, int h, float weight, float top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h, weight);
        p.topMargin = dp(top);
        return p;
    }
}
