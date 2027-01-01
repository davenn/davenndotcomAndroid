package com.davenn.travelbuddy;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Insets;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The few pieces every screen is built from, in the davenn.com look: the black bar, Syne headings, DM Mono text and
 * bordered boxes. Colors live in res/values and res/values-night, so the app follows the phone's light or dark setting.
 */
final class Ui {
    static final int TEXT = R.color.text, MUTED = R.color.muted, ACCENT = R.color.accent;

    private Ui() {}

    static int dp(Activity a, int v) { return Math.round(v * a.getResources().getDisplayMetrics().density); }

    static LinearLayout column(Activity a, int pad) {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(a, pad), dp(a, pad), dp(a, pad), dp(a, pad));
        return l;
    }

    private static GradientDrawable box(Activity a, int fill, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(a.getColor(fill));
        d.setCornerRadius(dp(a, radius));
        d.setStroke(Math.max(1, dp(a, 1)), a.getColor(R.color.border));
        return d;
    }

    private static RippleDrawable pressable(Activity a, GradientDrawable d) {
        return new RippleDrawable(ColorStateList.valueOf(0x33808080), d, null);
    }

    static LinearLayout card(Activity a, LinearLayout parent) {
        LinearLayout l = column(a, 14);
        l.setBackground(box(a, R.color.surface, 14));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(a, 10);
        parent.addView(l, p);
        return l;
    }

    /** A card that opens something when tapped. */
    static void tappable(Activity a, LinearLayout card, View.OnClickListener l) {
        card.setBackground(pressable(a, box(a, R.color.surface, 14)));
        card.setOnClickListener(l);
    }

    /** 18 and up is a heading. */
    static TextView text(Activity a, LinearLayout parent, String s, int sp, int color) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(a.getColor(color));
        t.setPadding(0, dp(a, 2), 0, dp(a, 2));
        t.setTypeface(a.getResources().getFont(sp >= 24 ? R.font.syne_extrabold : sp >= 18 ? R.font.syne_bold : R.font.dm_mono));
        if (sp < 18) t.setLineSpacing(0, 1.15f);
        parent.addView(t);
        return t;
    }

    static Button button(Activity a, LinearLayout parent, String s, View.OnClickListener l) {
        return button(a, parent, s, R.color.surface2, R.color.text, l);
    }

    /** The one main button on a screen or card. */
    static Button go(Activity a, LinearLayout parent, String s, View.OnClickListener l) {
        return button(a, parent, s, R.color.accent, R.color.accent_ink, l);
    }

    private static Button button(Activity a, LinearLayout parent, String s, int fill, int ink, View.OnClickListener l) {
        Button b = new Button(a);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTypeface(a.getResources().getFont(R.font.dm_mono_medium));
        b.setTextColor(a.getColor(ink));
        b.setBackground(pressable(a, box(a, fill, 11)));
        b.setStateListAnimator(null);
        b.setMinHeight(dp(a, 48));
        b.setPadding(dp(a, 14), dp(a, 8), dp(a, 14), dp(a, 8));
        b.setOnClickListener(l);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(a, 8);
        parent.addView(b, p);
        return b;
    }

    /** The whole screen: the site's black bar with its logo, then body. */
    static View screen(Activity a, View body) {
        LinearLayout root = column(a, 0);
        root.setBackgroundColor(a.getColor(R.color.bar));
        TextView logo = new TextView(a);
        SpannableString s = new SpannableString("davenndotcom");
        s.setSpan(new ForegroundColorSpan(0xFFFFFFFF), 0, 6, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        logo.setText(s);
        logo.setTextColor(0x8CFFFFFF);
        logo.setTextSize(14);
        logo.setTypeface(a.getResources().getFont(R.font.dm_mono_medium));
        logo.setGravity(Gravity.CENTER_VERTICAL);
        logo.setPadding(dp(a, 16), 0, dp(a, 16), 0);
        root.addView(logo, new LinearLayout.LayoutParams(-1, dp(a, 52)));
        FrameLayout page = new FrameLayout(a);
        page.setBackgroundColor(a.getColor(R.color.page));
        page.addView(body, new FrameLayout.LayoutParams(-1, -1));
        root.addView(page, new LinearLayout.LayoutParams(-1, 0, 1));
        root.setOnApplyWindowInsetsListener((w, in) -> {
            Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            root.setPadding(i.left, i.top, i.right, 0);
            page.setPadding(0, 0, 0, i.bottom);
            return WindowInsets.CONSUMED;
        });
        return root;
    }
}
