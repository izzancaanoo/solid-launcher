package com.solid.launcher;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Panel lateral con una lista de opciones, manejable con mando o táctil. */
final class Sheet extends Dialog {
    private record Row(String label, String value, Runnable run) {}

    /** Intercambia A y B en toda la interfaz. */
    static boolean swap;

    private final List<Row> rows = new ArrayList<>();
    private final String title;
    private int start;

    Sheet(Context c, String title) {
        super(c, R.style.Sheet);
        this.title = title;
    }

    Sheet row(String label, String value, Runnable run) {
        rows.add(new Row(label, value, run));
        return this;
    }

    /** Fila de una lista de selección; el foco empieza en la marcada. */
    Sheet choice(String label, boolean on, Runnable run) {
        if (on) start = rows.size();
        return row(label, on ? "●" : null, run);
    }

    static int key(int code) {
        boolean a = code == KeyEvent.KEYCODE_BUTTON_A, b = code == KeyEvent.KEYCODE_BUTTON_B;
        if (!a && !b) return code;
        return a != swap ? KeyEvent.KEYCODE_DPAD_CENTER : KeyEvent.KEYCODE_BACK;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = key(e.getKeyCode());
        if (k == e.getKeyCode()) return super.dispatchKeyEvent(e);
        if (k == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) cancel();
            return true;
        }
        return super.dispatchKeyEvent(new KeyEvent(e.getDownTime(), e.getEventTime(), e.getAction(), k,
                e.getRepeatCount(), e.getMetaState(), e.getDeviceId(), e.getScanCode(), e.getFlags(), e.getSource()));
    }

    @Override
    public void show() {
        Context c = getContext();
        float dp = c.getResources().getDisplayMetrics().density;
        int pad = (int) (22 * dp);

        LinearLayout panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.BLACK);
        bg.setStroke((int) dp, 0xFF26262B);
        float r = 20 * dp;
        bg.setCornerRadii(new float[]{r, r, 0, 0, 0, 0, r, r});
        panel.setBackground(bg);
        panel.setClickable(true);

        TextView head = new TextView(c);
        head.setText(title);
        head.setTextSize(19);
        head.setTextColor(Color.WHITE);
        head.setTypeface(Typeface.create(Typeface.SANS_SERIF, 600, false));
        head.setMaxLines(2);
        head.setEllipsize(TextUtils.TruncateAt.END);
        head.setPadding(pad, pad, pad, pad / 2);
        panel.addView(head);

        ListView list = new ListView(c);
        list.setDivider(null);
        GradientDrawable selector = new GradientDrawable();
        selector.setColor(0xFF232329);
        selector.setCornerRadius(12 * dp);
        list.setSelector(selector);
        list.setPadding(pad / 2, 0, pad / 2, pad / 2);
        list.setClipToPadding(false);
        list.setVerticalScrollBarEnabled(false);
        list.setCacheColorHint(0);
        list.setAdapter(new BaseAdapter() {
            @Override
            public int getCount() {
                return rows.size();
            }

            @Override
            public Object getItem(int i) {
                return rows.get(i);
            }

            @Override
            public long getItemId(int i) {
                return i;
            }

            @Override
            public View getView(int i, View v, ViewGroup parent) {
                LinearLayout l = (LinearLayout) v;
                if (l == null) {
                    l = new LinearLayout(c);
                    l.setGravity(Gravity.CENTER_VERTICAL);
                    l.setMinimumHeight((int) (46 * dp));
                    l.setPadding(pad / 2, (int) (6 * dp), pad / 2, (int) (6 * dp));
                    TextView a = new TextView(c), b = new TextView(c);
                    a.setTextSize(15);
                    a.setTextColor(0xFFF2F2F5);
                    b.setTextSize(13);
                    b.setTextColor(0xFF8B8B95);
                    b.setGravity(Gravity.END);
                    b.setMaxLines(1);
                    b.setEllipsize(TextUtils.TruncateAt.END);
                    b.setMaxWidth((int) (140 * dp));
                    b.setPadding(pad / 2, 0, 0, 0);
                    l.addView(a, new LinearLayout.LayoutParams(0, -2, 1));
                    l.addView(b);
                }
                Row row = rows.get(i);
                ((TextView) l.getChildAt(0)).setText(row.label);
                ((TextView) l.getChildAt(1)).setText(row.value);
                return l;
            }
        });
        list.setOnItemClickListener((p, v, i, id) -> {
            dismiss();
            rows.get(i).run.run();
        });
        panel.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));

        FrameLayout frame = new FrameLayout(c);
        frame.setOnClickListener(v -> cancel());
        int width = (int) Math.min(350 * dp, c.getResources().getDisplayMetrics().widthPixels * .85f);
        frame.addView(panel, new FrameLayout.LayoutParams(width, -1, Gravity.END));
        setContentView(frame);

        Window w = getWindow();
        w.setBackgroundDrawable(new ColorDrawable(0));
        w.setLayout(-1, -1);
        immersive(w);
        super.show();
        list.requestFocus();
        list.setSelection(start);
    }

    static void immersive(Window w) {
        w.setDecorFitsSystemWindows(false);
        WindowInsetsController ic = w.getDecorView().getWindowInsetsController();
        if (ic == null) return;
        ic.hide(WindowInsets.Type.systemBars());
        ic.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
    }

    static void confirm(Context c, String msg, String yes, Runnable run) {
        new Sheet(c, msg).row("Cancelar", null, () -> {}).row(yes, null, run).show();
    }

    static Sheet closing(Context c, Running.Open o, Runnable run) {
        return new Sheet(c, "¿Cerrar " + o.name() + "? Se pierde lo que no hayas guardado")
                .row("Cancelar", null, () -> {}).row("Cerrar juego", null, run);
    }

    /** Pide un texto. */
    static void ask(Context c, String title, String initial, Consumer<String> done) {
        float dp = c.getResources().getDisplayMetrics().density;
        EditText e = new EditText(c);
        e.setSingleLine();
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        e.setText(initial);
        e.selectAll();
        FrameLayout f = new FrameLayout(c);
        f.setPadding((int) (20 * dp), (int) (8 * dp), (int) (20 * dp), 0);
        f.addView(e);
        AlertDialog d = new AlertDialog.Builder(c, R.style.Ask).setTitle(title).setView(f)
                .setPositiveButton("Aceptar", (x, i) -> done.accept(e.getText().toString().trim()))
                .setNegativeButton("Cancelar", null).create();
        e.setOnEditorActionListener((v, id, ev) -> {
            d.dismiss();
            done.accept(e.getText().toString().trim());
            return true;
        });
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        d.show();
        e.requestFocus();
    }
}
