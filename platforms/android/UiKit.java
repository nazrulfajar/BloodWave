package com.nazrulfajar.bloodwave;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

final class UiKit {
    static final int CANVAS = 0xff0e0e0e;
    static final int BAR = 0xff19181a;
    static final int SURFACE = 0xff222124;
    static final int CONTROL = 0xff302d31;
    static final int RED = 0xffdc1f3a;
    static final int ACCENT = 0xffff7184;
    static final int TEXT = 0xfffaf8f8;
    static final int SECONDARY = 0xffbdb9bc;
    static final int MUTED = 0xffaaa5a9;
    static final int NAV_ACTIVE = 0xff392027;
    static final int TAB_BG = 0xff252427;
    static final int TAB_ACTIVE = 0xff48252e;
    static final int MINI_BG = 0xff302429;
    static final int LINE = 0x1affffff;

    private UiKit() {}

    static int dp(Context context, int size) {
        return Math.round(size * context.getResources().getDisplayMetrics().density);
    }

    static float dpF(Context context, float size) {
        return size * context.getResources().getDisplayMetrics().density;
    }

    static Typeface font(int weight) {
        if (weight >= 600) return Typeface.create("sans-serif", Typeface.BOLD);
        if (weight >= 500) return Typeface.create("sans-serif-medium", Typeface.NORMAL);
        return Typeface.create("sans-serif", Typeface.NORMAL);
    }

    static GradientDrawable rounded(Context context, int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(color);
        g.setCornerRadius(dp(context, radiusDp));
        return g;
    }

    static GradientDrawable roundedStroke(Context context, int color, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable g = rounded(context, color, radiusDp);
        g.setStroke(Math.max(1, dp(context, strokeDp)), strokeColor);
        return g;
    }

    static GradientDrawable pill(Context context, int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(color);
        g.setCornerRadius(dp(context, 999));
        return g;
    }

    static GradientDrawable pillStroke(Context context, int color, int strokeColor, int strokeDp) {
        GradientDrawable g = pill(context, color);
        g.setStroke(Math.max(1, dp(context, strokeDp)), strokeColor);
        return g;
    }

    static GradientDrawable circleBg(Context context, int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    static GradientDrawable circleStroke(Context context, int color, int strokeColor, int strokeDp) {
        GradientDrawable g = circleBg(context, color);
        g.setStroke(Math.max(1, dp(context, strokeDp)), strokeColor);
        return g;
    }

    static GradientDrawable coverBg(Context context, String name) {
        return coverBg(context, name, 12);
    }

    static GradientDrawable coverBg(Context context, String name, int radiusDp) {
        int[][] palettes = {
            {0xffb23a48, 0xff6e1423},
            {0xff1f6f5b, 0xff0e3a30},
            {0xff5b3a8e, 0xff241536},
            {0xffc96a2b, 0xff6e3410}
        };
        int at = (name == null ? 0 : (name.hashCode() & 0x7fffffff)) % palettes.length;
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, palettes[at]);
        g.setCornerRadius(dp(context, radiusDp));
        return g;
    }

    static String initials(String name) {
        if (name == null || name.trim().isEmpty()) return "B";
        String[] words = name.trim().split("\\s+");
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < words.length && out.length() < 2; i++) {
            if (!words[i].isEmpty()) out.append(Character.toUpperCase(words[i].charAt(0)));
        }
        return out.length() == 0 ? "B" : out.toString();
    }

    static TextView makeCover(Context context, int textSp) {
        TextView v = new TextView(context);
        v.setGravity(Gravity.CENTER);
        v.setTextColor(0xffffffff);
        v.setTypeface(font(700));
        v.setTextSize(textSp);
        v.setMaxLines(1);
        v.setEllipsize(TextUtils.TruncateAt.END);
        return v;
    }

    static TextView tv(Context context, LinearLayout parent, String text, int sp, int color) {
        TextView v = new TextView(context);
        v.setText(text);
        v.setTextSize(sp);
        v.setTextColor(color);
        v.setMaxLines(2);
        v.setEllipsize(TextUtils.TruncateAt.END);
        parent.addView(v, new LinearLayout.LayoutParams(-1, -2));
        return v;
    }

    static TextView label(Context context, String text, float sp, int color, int weight) {
        TextView v = new TextView(context);
        v.setText(text);
        v.setTextSize(sp);
        v.setTextColor(color);
        v.setTypeface(font(weight));
        v.setIncludeFontPadding(false);
        return v;
    }

    static GlyphView glyph(Context context, int kind, int color, int sizeDp) {
        return new GlyphView(context, kind, color);
    }

    static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    static LinearLayout.LayoutParams lp(int w, int h, int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(left, top, right, bottom);
        return p;
    }

    static Button circleButton(Context context, LinearLayout parent, String text, String cd, View.OnClickListener action) {
        Button b = new Button(context);
        b.setText(text);
        b.setTextSize(20);
        b.setTextColor(TEXT);
        b.setAllCaps(false);
        b.setBackground(circleBg(context, CONTROL));
        b.setContentDescription(cd);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(0, 0, 0, 0);
        b.setOnClickListener(action);
        parent.addView(b, new LinearLayout.LayoutParams(dp(context, 48), dp(context, 48)));
        return b;
    }
}
