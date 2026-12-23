package org.f25.settings;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.view.View;
import android.widget.Toast;

/** What a long press on the navigation handle does, and the way to the languages of the translation (f25/translate). */
public class TranslateSettingsActivity extends CardsActivity {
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
        row(getString(R.string.tr_languages), getString(R.string.engine_sum), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent().setClassName("org.f25.translate", "org.f25.translate.PacksActivity"));
                } catch (ActivityNotFoundException e) {
                    Toast.makeText(TranslateSettingsActivity.this, R.string.widget_app_none, Toast.LENGTH_LONG).show();
                }
            }
        });
    }
}
