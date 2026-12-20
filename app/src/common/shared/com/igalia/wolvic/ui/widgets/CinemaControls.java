package com.igalia.wolvic.ui.widgets;

import android.content.Context;
import android.view.LayoutInflater;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.igalia.wolvic.R;
import java.util.function.IntConsumer;

abstract class CinemaControls {
    protected final LinearLayout panel;
    protected final Context context;

    CinemaControls(LinearLayout panel) {
        this.panel = panel;
        context = panel.getContext();
    }

    protected String text(int id) { return context.getString(id); }
    protected int dp(int value) { return Math.round(value * context.getResources().getDisplayMetrics().density); }

    protected TextView label(String value) {
        TextView label = new TextView(context);
        label.setText(value);
        label.setTextColor(context.getColor(R.color.cinema_label));
        label.setTextSize(17);
        label.setGravity(android.view.Gravity.CENTER_VERTICAL);
        panel.addView(label, -1, dp(30));
        return label;
    }

    protected LinearLayout row() {
        LinearLayout row = new LinearLayout(context);
        panel.addView(row, -1, dp(48));
        return row;
    }

    protected Button button(LinearLayout row, String name) {
        Button button = (Button) LayoutInflater.from(context).inflate(R.layout.cinema_preset, row, false);
        button.setText(name);
        row.addView(button);
        return button;
    }

    protected LinearLayout choices(String[] names, int selected, IntConsumer change) {
        LinearLayout row = row();
        for (int i = 0; i < names.length; i++) {
            int value = i;
            button(row, names[i]).setOnClickListener(v -> {
                select(row, value);
                change.accept(value);
            });
        }
        select(row, selected);
        return row;
    }

    protected static void select(LinearLayout row, int value) {
        for (int i = 0; i < row.getChildCount(); i++) row.getChildAt(i).setSelected(i == value);
    }
}
