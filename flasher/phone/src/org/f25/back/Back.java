package org.f25.back;

import android.content.AttributionSource;
import android.content.ContentProviderOperation;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.IContentProvider;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.provider.CallLog;
import android.provider.ContactsContract;
import android.provider.ContactsContract.Data;
import android.provider.ContactsContract.RawContacts;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * What the flashing program asks a phone for before it erases it, and what it puts back afterwards: people, messages and calls.
 * It runs as adb's shell (back.sh), in the maker's system and in ours, and nothing of it stays on the phone:
 * <pre>
 * CLASSPATH=back.apk app_process / org.f25.back.Back look
 *                                                  save contacts|google|sms|calls FILE
 *                                                  put  contacts|google|sms|calls FILE
 * </pre>
 * It says numbers only ("contacts=12", "at 5", "ok 12"), never what is in them: the program writes that into its report.
 */
public final class Back {
    static final String SHELL = "com.android.shell";
    static final Uri SMS = Uri.parse("content://sms");
    static ContentResolver phone;
    static PrintStream out = System.out;

    // ---------------------------------------------------------------- a way to the phone's data without being an app

    static final class Shell extends ContextWrapper {
        ContentResolver r;

        Shell(Context c) {
            super(c);
        }

        @Override
        public String getPackageName() {
            return SHELL;
        }

        @Override
        public String getOpPackageName() {
            return SHELL;
        }

        @Override
        public AttributionSource getAttributionSource() {
            return new AttributionSource.Builder(Process.myUid()).setPackageName(SHELL).build();
        }

        @Override
        public Context getApplicationContext() {
            return this;
        }

        @Override
        public ContentResolver getContentResolver() {
            return r;
        }
    }

    /** its hidden methods are the ones that find a provider: ours asks for it as the command "content" does */
    static final class Resolver extends ContentResolver {
        private final Map<String, IContentProvider> known = new LinkedHashMap<>();
        private final IBinder token = new Binder();

        Resolver(Context c) {
            super(c);
        }

        private synchronized IContentProvider get(String name) {
            IContentProvider p = known.get(name);
            if (p != null) return p;
            try {
                Object am = Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null);
                Method m = am.getClass().getMethod("getContentProviderExternal", String.class, int.class, IBinder.class, String.class);
                Object holder = m.invoke(am, name, 0, token, "f25back");
                if (holder == null) return null;
                p = (IContentProvider) holder.getClass().getField("provider").get(holder);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            known.put(name, p);
            return p;
        }

        protected IContentProvider acquireProvider(Context c, String name) {
            return get(name);
        }

        protected IContentProvider acquireExistingProvider(Context c, String name) {
            return get(name);
        }

        protected IContentProvider acquireUnstableProvider(Context c, String name) {
            return get(name);
        }

        public boolean releaseProvider(IContentProvider p) {
            return true;
        }

        public boolean releaseUnstableProvider(IContentProvider p) {
            return true;
        }

        public void unstableProviderDied(IContentProvider p) {
            synchronized (this) {
                known.values().remove(p);
            }
        }
    }

    static void open() throws Exception {
        Looper.prepareMainLooper();
        Class<?> t = Class.forName("android.app.ActivityThread");
        Constructor<?> make = t.getDeclaredConstructor();
        make.setAccessible(true);
        Object thread = make.newInstance();
        Field now = t.getDeclaredField("sCurrentActivityThread");
        now.setAccessible(true);
        now.set(null, thread);
        Field system = t.getDeclaredField("mSystemThread");
        system.setAccessible(true);
        system.setBoolean(thread, true);
        Shell s = new Shell((Context) t.getDeclaredMethod("getSystemContext").invoke(thread));
        s.r = new Resolver(s);
        phone = s.r;
    }

    // ---------------------------------------------------------------- what is there

    /** "contacts" for those of the phone itself and of its SIM, "google" for those of an account, null for the copies that apps make */
    static String owner(String type) {
        if (type == null || type.isEmpty()) return "contacts";
        String t = type.toLowerCase(Locale.ROOT);
        if (t.startsWith("com.google") || t.contains("exchange")) return "google";
        for (String s : new String[]{"sim", "local", "phone", "device", "mediatek", "duoqin", "default"}) if (t.contains(s)) return "contacts";
        return null;
    }

    static final Set<String> KINDS = new HashSet<>(Arrays.asList("name", "phone_v2", "email_v2", "postal-address_v2", "organization", "note",
            "photo", "im", "nickname", "website", "contact_event", "relation", "sip_address"));
    static final String ITEM = "vnd.android.cursor.item/";

    /** the people of one kind: the number of each, and is it marked with a star */
    static Map<Long, Boolean> people(String kind) {
        Map<Long, Boolean> r = new LinkedHashMap<>();
        try (Cursor c = phone.query(RawContacts.CONTENT_URI, new String[]{RawContacts._ID, RawContacts.ACCOUNT_TYPE, RawContacts.STARRED},
                RawContacts.DELETED + "=0", null, RawContacts._ID)) {
            while (c != null && c.moveToNext()) if (kind.equals(owner(c.getString(1)))) r.put(c.getLong(0), c.getInt(2) == 1);
        }
        return r;
    }

    static int count(Uri u, String where) {
        try (Cursor c = phone.query(u, new String[]{"_id"}, where, null, null)) {
            return c == null ? -1 : c.getCount();
        }
    }

    static final String LETTERS = "type in (1,2)", CALLS = "type in (1,2,3,5,6,7)";       // came or sent; no voice mail

    static void look(String... kinds) {
        for (String k : kinds) {
            int n;
            try {
                n = k.equals("sms") ? count(SMS, LETTERS) : k.equals("calls") ? count(CallLog.Calls.CONTENT_URI, CALLS) : people(k).size();
            } catch (RuntimeException e) {
                wrong(k, e);
                n = -1;
            }
            out.println(k + "=" + n);
        }
    }

    /** which kind of trouble, without a word of the data */
    static void wrong(String where, Throwable e) {
        StringBuilder s = new StringBuilder("wrong " + where + ":");
        for (Throwable t = e; t != null && s.length() < 400; t = t.getCause()) {
            s.append(' ').append(t.getClass().getName());
            if (t instanceof SecurityException) s.append(" (").append(("" + t.getMessage()).replaceAll("[0-9+]{5,}", "#").replace('\n', ' ')).append(")");
            for (StackTraceElement x : t.getStackTrace()) if (x.getClassName().startsWith("org.f25")) {
                s.append(" at ").append(x.getMethodName()).append(':').append(x.getLineNumber());
                break;
            }
        }
        out.println(s);
    }

    // ---------------------------------------------------------------- saving: a line for each

    static byte[] picture(long file) {
        try (AssetFileDescriptor f = phone.openAssetFileDescriptor(ContactsContract.DisplayPhoto.CONTENT_URI.buildUpon().appendPath("" + file).build(), "r")) {
            if (f == null) return null;
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            try (InputStream i = f.createInputStream()) {
                for (int n; (n = i.read(b)) > 0; ) o.write(b, 0, n);
            }
            return o.size() > 0 && o.size() < 500000 ? o.toByteArray() : null;
        } catch (Exception e) {
            return null;                                      // the small one is in the row itself
        }
    }

    static int savePeople(String kind, BufferedWriter w) throws Exception {
        Map<Long, Boolean> all = people(kind);
        Map<Long, JSONArray> rows = new LinkedHashMap<>();
        for (Long id : all.keySet()) rows.put(id, new JSONArray());
        String[] what = new String[19];
        what[0] = Data.RAW_CONTACT_ID;
        what[1] = Data.MIMETYPE;
        what[2] = Data.IS_PRIMARY;
        what[3] = Data.IS_SUPER_PRIMARY;
        for (int i = 1; i <= 15; i++) what[3 + i] = "data" + i;
        try (Cursor c = phone.query(Data.CONTENT_URI, what, null, null, Data.RAW_CONTACT_ID)) {
            while (c != null && c.moveToNext()) {
                JSONArray to = rows.get(c.getLong(0));
                String mime = c.getString(1);
                if (to == null || mime == null || !mime.startsWith(ITEM) || !KINDS.contains(mime.substring(ITEM.length()))) continue;
                JSONObject o = new JSONObject();
                o.put("mimetype", mime);
                if (c.getInt(2) != 0) o.put("is_primary", 1);
                if (c.getInt(3) != 0) o.put("is_super_primary", 1);
                boolean photo = mime.endsWith("/photo");
                for (int i = 1; i <= 15; i++) {
                    int at = 3 + i;
                    if (c.isNull(at) || photo && i != 15 && i != 14) continue;
                    if (photo && i == 14) {
                        byte[] big = picture(c.getLong(at));
                        if (big != null) o.put("blob15", Base64.encodeToString(big, Base64.NO_WRAP));
                    } else if (c.getType(at) == Cursor.FIELD_TYPE_BLOB) {
                        if (!o.has("blob" + i)) o.put("blob" + i, Base64.encodeToString(c.getBlob(at), Base64.NO_WRAP));
                    } else o.put("data" + i, c.getString(at));
                }
                if (photo && !o.has("blob15")) continue;
                to.put(o);
            }
        }
        int n = 0;
        for (Map.Entry<Long, JSONArray> e : rows.entrySet()) {
            if (e.getValue().length() == 0) continue;
            JSONObject o = new JSONObject();
            if (all.get(e.getKey())) o.put("starred", 1);
            o.put("rows", e.getValue());
            line(w, o);
            n++;
        }
        return n;
    }

    static final String[] LETTER = {"address", "date", "date_sent", "read", "seen", "status", "type", "subject", "body", "service_center"};
    static final String[] CALL = {"number", "presentation", "type", "date", "duration", "features", "name", "numbertype", "numberlabel", "countryiso", "geocoded_location"};

    static int saveRows(Uri u, String where, String[] what, BufferedWriter w) throws Exception {
        int n = 0;
        try (Cursor c = phone.query(u, null, where, null, "date")) {
            if (c == null) throw new IllegalStateException("no answer");
            while (c.moveToNext()) {
                JSONObject o = new JSONObject();
                for (String k : what) {
                    int i = c.getColumnIndex(k);
                    if (i >= 0 && !c.isNull(i)) o.put(k, c.getString(i));
                }
                line(w, o);
                n++;
            }
        }
        return n;
    }

    static void line(BufferedWriter w, JSONObject o) throws Exception {
        w.write(o.toString());
        w.write('\n');
    }

    // ---------------------------------------------------------------- putting back. What is there already is not put a second time

    static String digits(String s) {
        String d = s == null ? "" : s.replaceAll("[^0-9]", "");
        return d.length() > 9 ? d.substring(d.length() - 9) : d;
    }

    static String key(String name, Set<String> numbers) {
        return (name == null ? "" : name.trim()) + "|" + numbers;
    }

    static Set<String> known() {
        Map<Long, String> names = new LinkedHashMap<>();
        Map<Long, Set<String>> numbers = new LinkedHashMap<>();
        try (Cursor c = phone.query(Data.CONTENT_URI, new String[]{Data.RAW_CONTACT_ID, Data.MIMETYPE, "data1"}, null, null, null)) {
            while (c != null && c.moveToNext()) {
                long id = c.getLong(0);
                if ((ITEM + "name").equals(c.getString(1))) names.put(id, c.getString(2));
                if (!numbers.containsKey(id)) numbers.put(id, new TreeSet<String>());
                if ((ITEM + "phone_v2").equals(c.getString(1))) numbers.get(id).add(digits(c.getString(2)));
            }
        }
        Set<String> r = new HashSet<>();
        for (Map.Entry<Long, Set<String>> e : numbers.entrySet()) r.add(key(names.get(e.getKey()), e.getValue()));
        return r;
    }

    static int putPeople(BufferedReader in) throws Exception {
        Set<String> there = known();
        ArrayList<ContentProviderOperation> ops = new ArrayList<>();
        int n = 0, waiting = 0;
        long size = 0;
        for (String l; (l = in.readLine()) != null; ) {
            JSONObject o = new JSONObject(l);
            JSONArray rows = o.getJSONArray("rows");
            String name = null;
            Set<String> numbers = new TreeSet<>();
            for (int i = 0; i < rows.length(); i++) {
                JSONObject x = rows.getJSONObject(i);
                if ((ITEM + "name").equals(x.getString("mimetype"))) name = x.optString("data1", null);
                if ((ITEM + "phone_v2").equals(x.getString("mimetype"))) numbers.add(digits(x.optString("data1")));
            }
            if (there.contains(key(name, numbers))) {
                n++;
                continue;
            }
            int first = ops.size();
            ops.add(ContentProviderOperation.newInsert(RawContacts.CONTENT_URI).withValue(RawContacts.ACCOUNT_TYPE, null)
                    .withValue(RawContacts.ACCOUNT_NAME, null).withValue(RawContacts.STARRED, o.optInt("starred")).withYieldAllowed(first > 0).build());
            for (int i = 0; i < rows.length(); i++) {
                JSONObject x = rows.getJSONObject(i);
                ContentValues v = new ContentValues();
                for (java.util.Iterator<String> k = x.keys(); k.hasNext(); ) {
                    String f = k.next();
                    if (f.startsWith("blob")) v.put("data" + f.substring(4), Base64.decode(x.getString(f), Base64.NO_WRAP));
                    else if (f.matches("data[0-9]+|mimetype|is_primary|is_super_primary")) v.put(f, x.getString(f));
                }
                ops.add(ContentProviderOperation.newInsert(Data.CONTENT_URI).withValues(v).withValueBackReference(Data.RAW_CONTACT_ID, first).build());
            }
            waiting++;
            size += l.length();
            if (ops.size() > 250 || size > 250000) {
                phone.applyBatch(ContactsContract.AUTHORITY, ops);
                n += waiting;
                waiting = 0;
                size = 0;
                ops.clear();
                out.println("at " + n);
            }
        }
        if (!ops.isEmpty()) phone.applyBatch(ContactsContract.AUTHORITY, ops);
        return n + waiting;
    }

    static int putRows(Uri u, String where, String[] what, String[] same, ContentValues more, BufferedReader in) throws Exception {
        Set<String> there = new HashSet<>();
        try (Cursor c = phone.query(u, same, where, null, null)) {
            while (c != null && c.moveToNext()) {
                StringBuilder s = new StringBuilder();
                for (int i = 0; i < same.length; i++) s.append(c.getString(i)).append('\u0001');
                there.add(s.toString());
            }
        }
        List<ContentValues> some = new ArrayList<>();
        int n = 0;
        long size = 0;
        for (String l; (l = in.readLine()) != null; ) {
            JSONObject o = new JSONObject(l);
            StringBuilder s = new StringBuilder();
            for (String k : same) s.append(o.has(k) ? o.getString(k) : null).append('\u0001');
            if (there.contains(s.toString())) {
                n++;
                continue;
            }
            ContentValues v = new ContentValues(more);
            for (String k : what) if (o.has(k)) v.put(k, o.getString(k));
            some.add(v);
            size += l.length();
            if (some.size() >= 50 || size > 200000) {
                n += phone.bulkInsert(u, some.toArray(new ContentValues[0]));
                some.clear();
                size = 0;
                out.println("at " + n);
            }
        }
        if (!some.isEmpty()) n += phone.bulkInsert(u, some.toArray(new ContentValues[0]));
        return n;
    }

    static int run(String... a) {
        try {
            if (a[0].equals("look")) look("contacts", "google", "sms", "calls");
            else if (a[0].equals("count")) look(a[1]);
            else if (a[0].equals("save")) {
                int n;
                try (BufferedWriter w = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(a[2]), StandardCharsets.UTF_8))) {
                    n = a[1].equals("sms") ? saveRows(SMS, LETTERS, LETTER, w) : a[1].equals("calls") ? saveRows(CallLog.Calls.CONTENT_URI, CALLS, CALL, w) : savePeople(a[1], w);
                }
                out.println("ok " + n);
            } else if (a[0].equals("put")) {
                int n;
                try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(a[2]), StandardCharsets.UTF_8))) {
                    ContentValues v = new ContentValues();
                    if (a[1].equals("sms")) n = putRows(SMS, LETTERS, LETTER, new String[]{"address", "date", "type", "body"}, v, r);
                    else if (a[1].equals("calls")) {
                        v.put("new", 0);
                        v.put("is_read", 1);
                        n = putRows(CallLog.Calls.CONTENT_URI, CALLS, CALL, new String[]{"number", "date", "type"}, v, r);
                    } else n = putPeople(r);
                }
                out.println("ok " + n);
            }
            return 0;
        } catch (Throwable e) {
            wrong(a.length > 1 ? a[1] : a[0], e);
            return 1;
        }
    }

    public static void main(String[] a) {
        int code = 1;
        try {
            open();
            code = run(a);
        } catch (Throwable e) {
            wrong("start", e);
        }
        out.flush();
        System.exit(code);                                    // threads of the system's own go on otherwise
    }
}
