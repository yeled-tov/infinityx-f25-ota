package org.f25.settings;

import android.Manifest;
import android.app.AlertDialog;
import android.content.ContentProviderOperation;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.OperationApplicationException;
import android.content.SyncAdapterType;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.RemoteException;
import android.provider.ContactsContract;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.telephony.PhoneNumberUtils;
import android.telephony.TelephonyManager;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ProgressBar;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * "The numbers of the contacts": all of them with the prefix of the country, or all without it, and written alike. Every
 * change is shown before it is made, and the last round can be taken back. Nothing leaves the phone.
 */
public class ContactsFixActivity extends CardsActivity {
    private static final int SHOWN = 150, BATCH = 100;

    private static final class Change {
        long id, raw;
        int type;
        String name, was, now, label;                    // now = null: this number is there twice, it goes
        boolean chosen = true;
    }

    private static final Numbers.Lib LIB = new Numbers.Lib() {
        @Override
        public String e164(String number, String country) {
            return PhoneNumberUtils.formatNumberToE164(number, country);
        }

        @Override
        public String pretty(String number, String country) {
            return PhoneNumberUtils.formatNumber(number, country);
        }
    };

    private final Handler handler = new Handler(Looper.getMainLooper());
    private String country;
    private List<Change> found;                          // null = not looked yet
    private int total, round;
    private boolean busy;
    private String said;                                 // what the last action did

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        country = homeCountry();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (allowed() && found == null && !busy) look();
    }

    @Override
    protected void onDestroy() {
        round++;
        super.onDestroy();
    }

    private boolean allowed() {
        return checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.WRITE_CONTACTS) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        if (allowed()) look();
        else say(getString(R.string.cf_denied));
    }

    /** the country of the SIM, of the network, of the language; Israel when none of them says */
    private String homeCountry() {
        int saved = Conf.get(this, "contacts_country", 0);
        if (saved > 0) return "" + (char) (saved / 256) + (char) (saved % 256);
        TelephonyManager t = (TelephonyManager) getSystemService(TELEPHONY_SERVICE);
        for (String c : new String[]{t == null ? "" : t.getSimCountryIso(), t == null ? "" : t.getNetworkCountryIso(), Locale.getDefault().getCountry()})
            if (c != null && c.matches("[A-Za-z]{2}")) return c.toUpperCase(Locale.ROOT);
        return "IL";
    }

    private boolean prefix() {
        return Conf.get(this, "contacts_prefix", 0) == 1;
    }

    private int lookOf() {
        return Conf.get(this, "contacts_look", Numbers.AS_IT_IS);
    }

    private boolean twice() {
        return Conf.get(this, "contacts_twice", 0) == 1;
    }

    // ---------------------------------------------------------------- work, away from the screen

    private void look() {
        final int mine = ++round;
        final String where = country;
        final boolean prefix = prefix(), twice = twice();
        final int style = lookOf();
        busy = true;
        rebuild();
        new Thread(() -> {
            final List<Change> list = new ArrayList<>();
            final int n = read(list, where, prefix, style, twice);
            handler.post(() -> {
                if (mine != round) return;
                busy = false;
                found = list;
                total = n;
                rebuild();
            });
        }).start();
    }

    /** contacts that belong to an app like WhatsApp are only its own copy: Android does not let others change them */
    private static Set<String> readOnly() {
        Set<String> all = new HashSet<>();
        for (SyncAdapterType t : ContentResolver.getSyncAdapterTypes())
            if (ContactsContract.AUTHORITY.equals(t.authority) && !t.supportsUploading()) all.add(t.accountType);
        return all;
    }

    private int read(List<Change> list, String where, boolean prefix, int style, boolean twice) {
        int n = 0;
        Set<String> locked = readOnly(), seen = new HashSet<>();
        String[] columns = {Phone._ID, Phone.RAW_CONTACT_ID, Phone.NUMBER, Phone.TYPE, Phone.LABEL, Phone.DISPLAY_NAME, ContactsContract.RawContacts.ACCOUNT_TYPE};
        // the number that is dialled by default comes first, so that of two equal ones it is the one that stays
        try (Cursor c = getContentResolver().query(Phone.CONTENT_URI, columns, null, null,
                Phone.DISPLAY_NAME + " COLLATE LOCALIZED, " + Phone.RAW_CONTACT_ID + ", " + Phone.IS_PRIMARY + " DESC, " + Phone._ID)) {
            while (c != null && c.moveToNext()) {
                String number = c.getString(2);
                if (TextUtils.isEmpty(number) || locked.contains(c.getString(6))) continue;
                n++;
                Change x = new Change();
                x.id = c.getLong(0);
                x.raw = c.getLong(1);
                x.was = number;
                x.type = c.getInt(3);
                x.label = c.getString(4);
                x.name = c.getString(5);
                String key = Numbers.key(number, where, LIB);
                boolean again = !seen.add(x.raw + " " + (key == null ? Numbers.unmarked(number) : key));
                if (!twice || !again) {
                    x.now = Numbers.fix(number, where, prefix, style, LIB);
                    if (x.now == null) continue;
                }
                list.add(x);
            }
        } catch (RuntimeException e) {
            android.util.Log.w("F25", "contacts", e);
        }
        return n;
    }

    private interface Work {
        int run() throws RemoteException, OperationApplicationException, IOException, JSONException;
    }

    private void work(final Work what, final int done) {
        final int mine = ++round;
        busy = true;
        rebuild();
        new Thread(() -> {
            String s;
            try {
                s = getString(done, what.run());
            } catch (RemoteException | OperationApplicationException | IOException | JSONException | RuntimeException e) {
                android.util.Log.w("F25", "contacts", e);
                s = getString(R.string.cf_failed);
            }
            final String text = s;
            handler.post(() -> {
                if (mine != round) return;
                busy = false;
                found = null;
                say(text);
                look();
            });
        }).start();
    }

    private void say(String s) {
        said = s;
        rebuild();
    }

    private void apply(ArrayList<ContentProviderOperation> all) throws RemoteException, OperationApplicationException {
        for (int i = 0; i < all.size(); i += BATCH)
            getContentResolver().applyBatch(ContactsContract.AUTHORITY, new ArrayList<>(all.subList(i, Math.min(all.size(), i + BATCH))));
    }

    /** what the last round changed; not in the storage that is readable before the phone is unlocked */
    private File undoFile() {
        return new File(createCredentialProtectedStorageContext().getFilesDir(), "contacts-undo.json");
    }

    private int fix(List<Change> list) throws RemoteException, OperationApplicationException, IOException, JSONException {
        JSONArray undo = new JSONArray();
        ArrayList<ContentProviderOperation> all = new ArrayList<>();
        for (Change x : list) {
            Uri u = ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, x.id);
            // only while it is still the number that was shown
            String[] same = {x.was};
            all.add(x.now == null ? ContentProviderOperation.newDelete(u).withSelection(Phone.NUMBER + "=?", same).build()
                    : ContentProviderOperation.newUpdate(u).withSelection(Phone.NUMBER + "=?", same).withValue(Phone.NUMBER, x.now).build());
            undo.put(new JSONObject().put("id", x.id).put("raw", x.raw).put("was", x.was).put("now", x.now).put("type", x.type).put("label", x.label));
        }
        File f = undoFile();
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), undo.toString().getBytes(StandardCharsets.UTF_8));      // before anything is changed
        apply(all);
        return list.size();
    }

    private int takeBack() throws RemoteException, OperationApplicationException, IOException, JSONException {
        JSONArray undo = new JSONArray(new String(Files.readAllBytes(undoFile().toPath()), StandardCharsets.UTF_8));
        Set<Long> there = new HashSet<>();
        try (Cursor c = getContentResolver().query(ContactsContract.RawContacts.CONTENT_URI, new String[]{ContactsContract.RawContacts._ID},
                ContactsContract.RawContacts.DELETED + "=0", null, null)) {
            while (c != null && c.moveToNext()) there.add(c.getLong(0));
        }
        ArrayList<ContentProviderOperation> all = new ArrayList<>();
        for (int i = 0; i < undo.length(); i++) {
            JSONObject o = undo.getJSONObject(i);
            if (!there.contains(o.getLong("raw"))) continue;                            // the contact was deleted since
            if (o.has("now")) all.add(ContentProviderOperation.newUpdate(ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, o.getLong("id")))
                    .withSelection(Phone.NUMBER + "=?", new String[]{o.getString("now")}).withValue(Phone.NUMBER, o.getString("was")).build());
            else all.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValue(ContactsContract.Data.RAW_CONTACT_ID, o.getLong("raw")).withValue(ContactsContract.Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE)
                    .withValue(Phone.NUMBER, o.getString("was")).withValue(Phone.TYPE, o.getInt("type")).withValue(Phone.LABEL, o.has("label") ? o.getString("label") : null).build());
        }
        apply(all);
        undoFile().delete();
        return all.size();
    }

    // ---------------------------------------------------------------- the page

    private String nameOf(String iso) {
        return new Locale("", iso).getDisplayCountry();
    }

    private void chooseCountry() {
        final List<String> isos = new ArrayList<>();
        Collections.addAll(isos, Locale.getISOCountries());
        final Collator order = Collator.getInstance();
        Collections.sort(isos, (a, b) -> order.compare(nameOf(a), nameOf(b)));
        String[] names = new String[isos.size()];
        for (int i = 0; i < names.length; i++) names[i] = nameOf(isos.get(i));
        new AlertDialog.Builder(this).setTitle(R.string.cf_country).setSingleChoiceItems(names, isos.indexOf(country), (d, i) -> {
            country = isos.get(i);
            Conf.set(this, "contacts_country", country.charAt(0) * 256 + country.charAt(1));
            d.dismiss();
            again();
        }).show();
    }

    private void again() {
        said = null;
        if (allowed()) look();
        else rebuild();
    }

    private void set(String key, int value) {
        Conf.set(this, key, value);
        again();
    }

    @Override
    void build() {
        card(R.string.cf_title);
        note(getString(R.string.cf_hint));
        radios(new String[]{getString(R.string.cf_without), getString(R.string.cf_with)}, prefix() ? 1 : 0, i -> set("contacts_prefix", i));
        row(getString(R.string.cf_country), nameOf(country), v -> chooseCountry());

        card(R.string.cf_look);
        radios(new String[]{getString(R.string.cf_as), getString(R.string.cf_dashes), getString(R.string.cf_digits)}, lookOf(), i -> set("contacts_look", i));
        toggle(R.string.cf_twice, R.string.cf_twice_sum, twice(), on -> set("contacts_twice", on ? 1 : 0));

        card(R.string.cf_changes);
        if (said != null) root.addView(text(said, 15, true, accent));
        if (busy) {
            root.addView(new ProgressBar(this), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
            return;
        }
        if (!allowed()) {
            note(getString(R.string.cf_permission));
            button(R.string.cf_start, v -> requestPermissions(new String[]{Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS}, 1));
            return;
        }
        if (found == null) return;
        if (found.isEmpty()) note(getString(total == 0 ? R.string.cf_empty : R.string.cf_fine, total));
        else {
            note(getString(R.string.cf_count, found.size(), total));
            button(R.string.cf_fix, v -> {
                final List<Change> chosen = new ArrayList<>();
                for (Change x : found) if (x.chosen) chosen.add(x);
                if (!chosen.isEmpty()) work(() -> fix(chosen), R.string.cf_fixed);
            });
        }
        if (undoFile().exists()) button(R.string.cf_undo, v -> work(this::takeBack, R.string.cf_undone));
        for (int i = 0; i < Math.min(found.size(), SHOWN); i++) line(found.get(i));
        if (found.size() > SHOWN) note(getString(R.string.cf_more, found.size() - SHOWN));
    }

    private void line(final Change x) {
        LinearLayout box = new LinearLayout(this);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(0, dp(4), 0, dp(4));
        CheckBox c = new CheckBox(this);
        c.setChecked(x.chosen);
        c.setOnCheckedChangeListener((v, on) -> x.chosen = on);
        box.addView(c);
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(text(TextUtils.isEmpty(x.name) ? x.was : x.name, 16, false, primary));
        // a number is always read from left to right, also inside a Hebrew line
        String was = "\u2066" + x.was + "\u2069";
        words.addView(text(x.now == null ? getString(R.string.cf_goes, was) : getString(R.string.cf_becomes, was, "\u2066" + x.now + "\u2069"), 13, false, secondary));
        box.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        box.setOnClickListener(v -> c.toggle());
        root.addView(box);
    }
}
