package org.f25.settings;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.DialogInterface;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Map;

/** What a long press on the navigation handle does, and the engine that translates without internet. */
public class TranslateSettingsActivity extends CardsActivity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView state;
    private boolean installed;

    @Override
    void build() {
        card(R.string.hold_title);
        radios(getResources().getStringArray(R.array.hold_actions), Conf.get(this, "hold_action", 0), new Pick() {
            @Override
            public void picked(int which) {
                Conf.set(TranslateSettingsActivity.this, "hold_action", which);
            }
        });
        note(getString(R.string.hold_hint));

        card(R.string.engine_title);
        installed = Translator.installed(this);
        state = text("", 15, true, primary);
        root.addView(state);
        note(getString(installed ? R.string.engine_ready_sum : R.string.engine_sum));
        if (installed) {
            button(R.string.tr_languages, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        startActivity(Translator.languages());
                    } catch (ActivityNotFoundException e) {
                        Toast.makeText(TranslateSettingsActivity.this, R.string.widget_app_none, Toast.LENGTH_LONG).show();
                    }
                }
            });
        } else {
            button(R.string.engine_install, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    new AlertDialog.Builder(TranslateSettingsActivity.this).setTitle(R.string.engine_install)
                            .setMessage(R.string.engine_ask)
                            .setPositiveButton(R.string.engine_yes, new DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(DialogInterface d, int w) {
                                    Conf.request(TranslateSettingsActivity.this, "translator_req");
                                }
                            })
                            .setNegativeButton(android.R.string.cancel, null).show();
                }
            });
        }
        show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(poll);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(poll);
        super.onPause();
    }

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            if (installed != Translator.installed(TranslateSettingsActivity.this)) rebuild();
            else show();
            handler.postDelayed(this, 1000);
        }
    };

    private void show() {
        Map<String, String> m = MainActivity.readKv(Conf.file(this, "translator"));
        String phase = m.containsKey("phase") ? m.get("phase") : "";
        if (installed) state.setText(R.string.engine_ready);
        else if (phase.equals("downloading")) state.setText(getString(R.string.engine_downloading, m.get("pct")));
        else if (phase.equals("installing")) state.setText(R.string.engine_installing);
        else if (phase.equals("error_download")) state.setText(R.string.engine_error_download);
        else if (phase.startsWith("error")) state.setText(R.string.engine_error);
        else state.setText(R.string.engine_none);
    }
}
