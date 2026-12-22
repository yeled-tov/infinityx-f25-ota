package org.f25.settings;

import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.DialogInterface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.TimePicker;
import android.widget.Toast;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;

/** One automatic mode: its name, when it is on and what it does. Nothing changes before "save". */
public class ModeEditActivity extends CardsActivity {
    private static final int[] CANDLES = {15, 18, 20, 22, 30, 35, 40};
    private Mode mode;
    private boolean fresh;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        try {
            if (b != null && b.containsKey("mode")) mode = Mode.read(new JSONObject(b.getString("mode")));
        } catch (JSONException ignored) {
        }
        String id = getIntent().getStringExtra("id");
        fresh = id == null;
        if (mode == null) for (Mode m : Modes.load(this)) if (m.id.equals(id)) mode = m;
        if (mode == null) {
            fresh = true;
            mode = new Mode();
            mode.when = getIntent().getIntExtra("when", Mode.TIME);
            if (mode.when == Mode.SHABBAT) {
                mode.name = getString(R.string.mode_name_shabbat);
                mode.act = Mode.TOTAL;
                mode.before = HebrewDay.candles(this);
            } else {
                mode.name = getString(R.string.mode_name_default);
                mode.days = 0x1F;                                  // Sunday to Thursday
            }
        }
        setTitle(mode.name);
        if (mode.when == Mode.WIFI) Conf.request(this, "net_req");      // f25d writes the list of networks
    }

    @Override
    protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        try {
            b.putString("mode", mode.write().toString());
        } catch (JSONException ignored) {
        }
    }

    @Override
    void build() {
        card(R.string.mode_name);
        final EditText name = new EditText(this);
        name.setText(mode.name);
        name.setSingleLine();
        name.setTextColor(primary);
        name.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                mode.name = s.toString().trim();
            }
        });
        root.addView(name);

        card(R.string.mode_when);
        if (mode.when == Mode.TIME) time();
        else if (mode.when == Mode.SHABBAT) shabbat();
        else if (mode.when == Mode.WIFI) wifi();
        else bluetooth();

        card(R.string.mode_what);
        radios(getResources().getStringArray(R.array.mode_acts), mode.act, new Pick() {
            @Override
            public void picked(int which) {
                mode.act = which;
                rebuild();
            }
        });
        note(getResources().getStringArray(R.array.mode_act_hints)[mode.act]);
        if (mode.act == Mode.QUIET) {
            toggle(R.string.mode_starred, R.string.mode_starred_sum, mode.starred, new Switched() {
                @Override
                public void to(boolean on) {
                    mode.starred = on;
                }
            });
            toggle(R.string.mode_repeat, R.string.mode_repeat_sum, mode.repeat, new Switched() {
                @Override
                public void to(boolean on) {
                    mode.repeat = on;
                }
            });
        }

        card(0);
        button(R.string.mode_save, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                save();
            }
        });
        if (!fresh) {
            button(R.string.mode_delete, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Modes.remove(ModeEditActivity.this, mode);
                    finish();
                }
            });
        }
    }

    private void save() {
        int missing = mode.name.isEmpty() ? R.string.mode_need_name
                : mode.when == Mode.TIME && mode.days == 0 ? R.string.mode_need_day
                : mode.when == Mode.TIME && mode.from == mode.to ? R.string.mode_need_time
                : mode.when == Mode.WIFI && mode.target.isEmpty() ? R.string.mode_need_wifi
                : mode.when == Mode.BLUETOOTH && mode.target.isEmpty() ? R.string.mode_need_bluetooth : 0;
        if (missing != 0) {
            Toast.makeText(this, missing, Toast.LENGTH_LONG).show();
            return;
        }
        Modes.put(this, mode);
        finish();
    }

    // ---------------------------------------------------------------- when

    private void time() {
        String[] letters = getResources().getStringArray(R.array.days_letters);
        LinearLayout days = new LinearLayout(this);
        days.setPadding(0, 0, 0, dp(8));
        for (int i = 0; i < 7; i++) {
            final int bit = 1 << i;
            boolean on = (mode.days & bit) != 0;
            TextView t = text(letters[i], 16, true, on ? 0xFFFFFFFF : primary);
            t.setGravity(Gravity.CENTER);
            t.setContentDescription(getResources().getStringArray(R.array.days_short)[i]);
            t.setSelected(on);
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setCornerRadius(dp(20));
            g.setColor(on ? 0xFF3D6FB4 : (accent & 0x00FFFFFF) | 0x22000000);
            t.setBackground(g);
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    mode.days ^= bit;
                    rebuild();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(40), 1);
            lp.setMargins(dp(2), 0, dp(2), 0);
            days.addView(t, lp);
        }
        root.addView(days);
        clock(R.string.mode_from, true);
        clock(R.string.mode_to, false);
        if (mode.to <= mode.from) note(getString(R.string.mode_next_day));
    }

    private void clock(int title, final boolean start) {
        final int m = start ? mode.from : mode.to;
        row(getString(title) + "  " + Modes.clock(m), null, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new TimePickerDialog(ModeEditActivity.this, new TimePickerDialog.OnTimeSetListener() {
                    @Override
                    public void onTimeSet(TimePicker p, int hour, int minute) {
                        if (start) mode.from = hour * 60 + minute;
                        else mode.to = hour * 60 + minute;
                        rebuild();
                    }
                }, m / 60, m % 60, true).show();
            }
        });
    }

    private void shabbat() {
        row(getString(R.string.hebday_city, HebrewDay.cityName(this)), getString(R.string.mode_city_sum),
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        ZmanimActivity.pickCity(ModeEditActivity.this, new Runnable() {
                            @Override
                            public void run() {
                                rebuild();
                            }
                        });
                    }
                });
        final TextView head = text("", 16, false, primary), next = text("", 13, false, secondary);
        root.addView(head);
        SeekBar bar = new SeekBar(this);
        bar.setMax(CANDLES.length - 1);
        int at = 0;
        for (int i = 0; i < CANDLES.length; i++) if (CANDLES[i] <= mode.before) at = i;
        bar.setProgress(at);
        bar.setPadding(dp(12), dp(8), dp(12), dp(8));
        bar.setContentDescription(getString(R.string.mode_candles, mode.before));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (user) mode.before = CANDLES[p];
                showNext(head, next);
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
            }
        });
        root.addView(bar);
        root.addView(text(getString(R.string.mode_end), 16, false, primary));
        radios(new String[]{getString(R.string.mode_end_stars), getString(R.string.mode_end_tam)}, mode.tam ? 1 : 0, new Pick() {
            @Override
            public void picked(int which) {
                mode.tam = which == 1;
                showNext(head, next);
            }
        });
        next.setPadding(0, dp(4), 0, dp(4));
        root.addView(next);
        showNext(head, next);
    }

    private void showNext(TextView head, TextView next) {
        head.setText(getString(R.string.mode_candles, mode.before));
        long[] s = Modes.stretch(this, mode, System.currentTimeMillis());
        next.setText(s == null ? "" : getString(R.string.mode_next, moment(s[0]), moment(s[1])));
    }

    private String moment(long t) {
        return DateFormat.format("EEE d.M", t) + " " + DateFormat.getTimeFormat(this).format(new Date(t));
    }

    private void wifi() {
        row(mode.target.isEmpty() ? getString(R.string.mode_pick_wifi) : mode.targetName,
                getString(R.string.mode_wifi_sum), new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        pickWifi(8);
                    }
                });
    }

    /** the list may still be on its way from f25d */
    private void pickWifi(final int tries) {
        File f = Conf.file(this, "networks");
        final List<String> names = new ArrayList<>();
        if (f.exists()) {
            LinkedHashSet<String> s = new LinkedHashSet<>();
            for (String line : MainActivity.readText(f, 65536).split("\n")) if (!line.trim().isEmpty()) s.add(line);
            names.addAll(s);                                 // the network of the moment comes first
        }
        if (names.isEmpty() && tries > 0) {
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!isDestroyed()) pickWifi(tries - 1);
                }
            }, 400);
            return;
        }
        if (names.isEmpty()) {
            Toast.makeText(this, R.string.mode_no_wifi, Toast.LENGTH_LONG).show();
            return;
        }
        pick(R.string.mode_pick_wifi, names, new Pick() {
            @Override
            public void picked(int which) {
                mode.target = mode.targetName = names.get(which);
                rebuild();
            }
        });
    }

    private void bluetooth() {
        row(mode.target.isEmpty() ? getString(R.string.mode_pick_bluetooth) : mode.targetName,
                getString(R.string.mode_bluetooth_sum), new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        BluetoothManager bm = getSystemService(BluetoothManager.class);
                        BluetoothAdapter a = bm == null ? null : bm.getAdapter();
                        final List<String> names = new ArrayList<>(), addresses = new ArrayList<>();
                        try {
                            if (a != null) {
                                for (BluetoothDevice d : a.getBondedDevices()) {
                                    names.add(d.getName() == null ? d.getAddress() : d.getName());
                                    addresses.add(d.getAddress());
                                }
                            }
                        } catch (SecurityException e) {
                            requestPermissions(new String[]{"android.permission.BLUETOOTH_CONNECT"}, 1);
                            return;
                        }
                        if (names.isEmpty()) {
                            Toast.makeText(ModeEditActivity.this, R.string.mode_no_bluetooth, Toast.LENGTH_LONG).show();
                            return;
                        }
                        pick(R.string.mode_pick_bluetooth, names, new Pick() {
                            @Override
                            public void picked(int which) {
                                mode.target = addresses.get(which);
                                mode.targetName = names.get(which);
                                rebuild();
                            }
                        });
                    }
                });
    }

    private void pick(int title, List<String> names, final Pick pick) {
        new AlertDialog.Builder(this).setTitle(title)
                .setItems(names.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        pick.picked(which);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null).show();
    }
}
