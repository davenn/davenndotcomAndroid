package com.davenn.travelbuddy;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The few pieces every screen is built from. */
final class Ui {
    static final int PAGE = 0xFF0A0A0A, CARD = 0xFF191919, TEXT = 0xFFF0F0F0, MUTED = 0xFFA8A8A8, ACCENT = 0xFF7DB0FF;

    private Ui() {}

    static int dp(Activity a, int v) { return Math.round(v * a.getResources().getDisplayMetrics().density); }

    static LinearLayout column(Activity a, int pad) {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(a, pad), dp(a, pad), dp(a, pad), dp(a, pad));
        return l;
    }

    static LinearLayout card(Activity a, LinearLayout parent) {
        LinearLayout l = column(a, 16);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(CARD);
        bg.setCornerRadius(dp(a, 14));
        l.setBackground(bg);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(a, 12);
        parent.addView(l, p);
        return l;
    }

    static TextView text(Activity a, LinearLayout parent, String s, int sp, int color) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setPadding(0, dp(a, 2), 0, dp(a, 2));
        if (sp >= 18) t.setTypeface(Typeface.DEFAULT_BOLD);
        parent.addView(t);
        return t;
    }

    static Button button(Activity a, LinearLayout parent, String s, View.OnClickListener l) {
        Button b = new Button(a);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setMinHeight(dp(a, 48));
        b.setOnClickListener(l);
        parent.addView(b, new LinearLayout.LayoutParams(-1, -2));
        return b;
    }

    static void fitScreen(View v) {
        v.setBackgroundColor(PAGE);
        v.setOnApplyWindowInsetsListener((w, in) -> {
            Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            w.setPadding(i.left, i.top, i.right, i.bottom);
            return WindowInsets.CONSUMED;
        });
    }
}
