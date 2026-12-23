package org.f25.settings;

import android.content.Intent;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.Switch;

import java.util.List;

/** The automatic modes: a list with switches, and ready-made ones to start from. */
public class ModesActivity extends CardsActivity {
    @Override
    void build() {
        List<Mode> list = Modes.load(this);
        long now = System.currentTimeMillis();
        boolean shabbat = false;
        if (!list.isEmpty()) card(R.string.modes_mine);
        for (final Mode m : list) {
            shabbat |= m.when == Mode.SHABBAT;
            LinearLayout line = new LinearLayout(this);
            line.setGravity(Gravity.CENTER_VERTICAL);
            String text = Modes.text(this, m) + "\n" + what(m);
            if (Modes.active(this, m, now)) text += " \u00b7 " + getString(R.string.mode_now);
            LinearLayout box = row(m.name, text, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(ModesActivity.this, ModeEditActivity.class).putExtra("id", m.id));
                }
            });
            root.removeView(box);
            line.addView(box, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            Switch s = new Switch(this);
            s.setChecked(m.on);
            s.setContentDescription(m.name);
            s.setPadding(dp(12), 0, 0, 0);
            s.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton v, boolean on) {
                    m.on = on;
                    Modes.put(ModesActivity.this, m);
                    rebuild();
                }
            });
            line.addView(s);
            root.addView(line);
        }

        card(R.string.modes_add);
        if (!shabbat) add(R.string.mode_new_shabbat, R.string.mode_new_shabbat_sum, Mode.SHABBAT);
        add(R.string.mode_new_time, R.string.mode_new_time_sum, Mode.TIME);
        if (!EditionActivity.isBlocked(this, "no_wifi", "no_net")) add(R.string.mode_new_wifi, R.string.mode_new_wifi_sum, Mode.WIFI);
        if (!EditionActivity.isBlocked(this, "no_bluetooth")) add(R.string.mode_new_bluetooth, R.string.mode_new_bluetooth_sum, Mode.BLUETOOTH);

        card(0);
        note(getString(R.string.modes_hint));
    }

    private String what(Mode m) {
        return getResources().getStringArray(R.array.mode_acts)[m.act];
    }

    private void add(int title, int summary, final int when) {
        row(getString(title), getString(summary), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(ModesActivity.this, ModeEditActivity.class).putExtra("when", when));
            }
        });
    }
}
