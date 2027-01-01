package com.davenn.glucosebuddy;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** The phone screen: the token, and the same reading the car shows. */
public class MainActivity extends Activity {
    private static final int PAGE = 0xFF0A0A0A, TEXT = 0xFFF0F0F0, MUTED = 0xFFA8A8A8;
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView big, small;
    private EditText token;

    private final Runnable tick = new Runnable() {
        @Override public void run() { refresh(); main.postDelayed(this, 60_000); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(28), dp(20), dp(28));
        big = text(l, "---", 84, Reading.GREY);
        big.setTypeface(Typeface.DEFAULT_BOLD);
        big.setGravity(Gravity.CENTER);
        small = text(l, "", 18, TEXT);
        small.setGravity(Gravity.CENTER);
        text(l, "Read token", 16, TEXT).setPadding(0, dp(36), 0, 0);
        token = new EditText(this);
        token.setTextColor(TEXT);
        token.setHintTextColor(MUTED);
        token.setHint(Api.token(this).isEmpty() ? "The one you use on glucose.html" : "Saved. Type a new one to change it");
        token.setSingleLine(true);
        token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        l.addView(token, new LinearLayout.LayoutParams(-1, dp(52)));
        Button save = new Button(this);
        save.setText("Save and check");
        save.setAllCaps(false);
        save.setMinHeight(dp(48));
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String t = token.getText().toString().trim();
                if (!t.isEmpty()) {
                    Api.setToken(MainActivity.this, t);
                    token.setText("");
                    token.setHint("Saved. Type a new one to change it");
                }
                show();
                refresh();
            }
        });
        l.addView(save, new LinearLayout.LayoutParams(-1, -2));
        text(l, "This is not an alarm. Keep Dexcom\u2019s own alerts turned on.", 15, MUTED).setPadding(0, dp(28), 0, 0);
        text(l, "To see it in the car, turn on Unknown sources in Android Auto\u2019s developer settings. The README has the steps.", 15, MUTED).setPadding(0, dp(10), 0, 0);
        final ScrollView s = new ScrollView(this);
        s.setBackgroundColor(PAGE);
        s.addView(l);
        s.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @SuppressWarnings("deprecation")
            @Override public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                v.setPadding(in.getSystemWindowInsetLeft(), in.getSystemWindowInsetTop(), in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom());
                return in;
            }
        });
        setContentView(s);
    }

    @Override protected void onStart() { super.onStart(); show(); main.post(tick); }

    @Override protected void onStop() { main.removeCallbacks(tick); super.onStop(); }

    private void refresh() {
        new Thread(new Runnable() {
            @Override public void run() {
                Api.refresh(getApplicationContext());
                main.post(new Runnable() { @Override public void run() { show(); } });
            }
        }).start();
    }

    private void show() {
        long now = System.currentTimeMillis();
        Reading r = Api.last();
        String p = Api.problem();
        big.setText(r == null ? "---" : r.big(now));
        big.setTextColor(r == null ? Reading.GREY : r.color(now));
        small.setText(r == null ? (p == null ? "Checking" : p) : p == null ? r.small(now) : r.small(now) + ". " + p);
    }

    private TextView text(LinearLayout l, String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        l.addView(t, new LinearLayout.LayoutParams(-1, -2));
        return t;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
