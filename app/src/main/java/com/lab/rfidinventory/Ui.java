package com.lab.rfidinventory;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Clean programmatic Material UI helpers optimized for Android 6.0 UHF handhelds.
 */
public final class Ui {

    public static final int COLOR_BG = 0xFFF3F6FA;
    public static final int COLOR_CARD = 0xFFFFFFFF;
    public static final int COLOR_PRIMARY = 0xFF1D4ED8;
    public static final int COLOR_SUCCESS = 0xFF15803D;
    public static final int COLOR_WARN = 0xFFB45309;
    public static final int COLOR_DANGER = 0xFFB91C1C;
    public static final int COLOR_MUTED = 0xFF475569;
    public static final int COLOR_TEXT = 0xFF0F172A;
    public static final int COLOR_BORDER = 0xFFCBD5E1;

    private Ui() {}

    public static int dp(Activity a, int dp) {
        return Math.round(dp * a.getResources().getDisplayMetrics().density);
    }

    public static LinearLayout page(Activity a, String title) {
        a.setTitle(title);
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(COLOR_BG);
        int pad = dp(a, 12);
        root.setPadding(pad, pad, pad, pad);
        return root;
    }

    public static ScrollView wrapScroll(Activity a, View child) {
        ScrollView sv = new ScrollView(a);
        sv.setBackgroundColor(COLOR_BG);
        sv.setFillViewport(true);
        sv.addView(child);
        return sv;
    }

    public static LinearLayout card(Activity a) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COLOR_CARD);
        bg.setCornerRadius(dp(a, 10));
        bg.setStroke(dp(a, 1), 0xFFE2E8F0);
        box.setBackground(bg);
        int p = dp(a, 12);
        box.setPadding(p, p, p, p);
        return box;
    }

    public static TextView heading(Activity a, String text) {
        TextView tv = new TextView(a);
        tv.setText(text);
        tv.setTextSize(17);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(COLOR_TEXT);
        return tv;
    }

    public static TextView label(Activity a, String text) {
        TextView tv = new TextView(a);
        tv.setText(text);
        tv.setTextSize(14);
        tv.setTextColor(COLOR_MUTED);
        return tv;
    }

    public static TextView valueText(Activity a, String text) {
        TextView tv = new TextView(a);
        tv.setText(text);
        tv.setTextSize(15);
        tv.setTextColor(COLOR_TEXT);
        return tv;
    }

    public static Button button(Activity a, String text) {
        return styledButton(a, text, COLOR_PRIMARY, Color.WHITE);
    }

    public static Button secondaryButton(Activity a, String text) {
        return styledButton(a, text, 0xFFE2E8F0, COLOR_TEXT);
    }

    public static Button successButton(Activity a, String text) {
        return styledButton(a, text, COLOR_SUCCESS, Color.WHITE);
    }

    public static Button warnButton(Activity a, String text) {
        return styledButton(a, text, COLOR_WARN, Color.WHITE);
    }

    public static Button dangerButton(Activity a, String text) {
        return styledButton(a, text, COLOR_DANGER, Color.WHITE);
    }

    public static Button styledButton(Activity a, String text, int bgColor, int fgColor) {
        Button b = new Button(a);
        b.setText(text);
        b.setTextSize(16);
        b.setAllCaps(false);
        b.setTextColor(fgColor);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(dp(a, 8));
        b.setBackground(bg);
        b.setMinimumHeight(dp(a, 46));
        int px = dp(a, 12);
        int py = dp(a, 8);
        b.setPadding(px, py, px, py);
        return b;
    }

    public static EditText input(Activity a, String hint) {
        EditText et = new EditText(a);
        et.setHint(hint);
        et.setTextSize(16);
        et.setTextColor(COLOR_TEXT);
        et.setHintTextColor(0xFF94A3B8);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(a, 6));
        bg.setStroke(dp(a, 1), COLOR_BORDER);
        et.setBackground(bg);
        int p = dp(a, 10);
        et.setPadding(p, p, p, p);
        et.setSingleLine(true);
        return et;
    }

    public static EditText noSoftInput(Activity a, String hint) {
        EditText et = input(a, hint);
        et.setInputType(InputType.TYPE_NULL);
        et.setShowSoftInputOnFocus(false);
        return et;
    }

    public static LinearLayout row(Activity a) {
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    public static void add(Activity a, LinearLayout parent, View child) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(a, 8);
        parent.addView(child, lp);
    }

    public static void addRowChild(Activity a, LinearLayout row, View child, float weight, int rightMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                weight > 0 ? 0 : ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                weight
        );
        lp.rightMargin = dp(a, rightMarginDp);
        row.addView(child, lp);
    }

    /**
     * Compact on-screen numeric/CAS keypad so handheld users never need the slow system IME.
     */
    public static GridLayout casKeypad(Activity a, final EditText target, final Runnable onDone) {
        GridLayout grid = new GridLayout(a);
        grid.setColumnCount(4);
        String[] keys = {"1", "2", "3", "⌫", "4", "5", "6", "-", "7", "8", "9", "清空", "0", "00", "查CAS", "完成"};
        for (final String k : keys) {
            Button btn = new Button(a);
            btn.setText(k);
            btn.setTextSize(15);
            btn.setAllCaps(false);
            btn.setTypeface(Typeface.DEFAULT_BOLD);
            int bgCol = 0xFFE2E8F0;
            int fgCol = COLOR_TEXT;
            if ("查CAS".equals(k) || "完成".equals(k)) {
                bgCol = COLOR_PRIMARY;
                fgCol = Color.WHITE;
            } else if ("⌫".equals(k) || "清空".equals(k)) {
                bgCol = 0xFFFEE2E2;
                fgCol = COLOR_DANGER;
            }
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(bgCol);
            bg.setCornerRadius(dp(a, 6));
            btn.setBackground(bg);
            btn.setTextColor(fgCol);
            btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    String cur = target.getText() == null ? "" : target.getText().toString();
                    if ("⌫".equals(k)) {
                        if (cur.length() > 0) target.setText(cur.substring(0, cur.length() - 1));
                    } else if ("清空".equals(k)) {
                        target.setText("");
                    } else if ("查CAS".equals(k) || "完成".equals(k)) {
                        String fmt = CodingCatalog.formatCas(cur);
                        target.setText(fmt);
                        target.setSelection(fmt.length());
                        if (onDone != null) onDone.run();
                        return;
                    } else {
                        target.setText(cur + k);
                    }
                    target.setSelection(target.getText().length());
                }
            });
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = 0;
            lp.height = dp(a, 42);
            lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            int m = dp(a, 3);
            lp.setMargins(m, m, m, m);
            grid.addView(btn, lp);
        }
        return grid;
    }

    public static void toast(final Activity a, final String msg) {
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(a, msg, Toast.LENGTH_SHORT).show();
            }
        });
    }
}
