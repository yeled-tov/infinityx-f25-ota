package org.f25.settings;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import dev.davidv.translator.ErrorType;
import dev.davidv.translator.ITranslationCallback;
import dev.davidv.translator.ITranslationService;
import dev.davidv.translator.TranslationError;

/** Asks the Offline Translator app for translations, a few at a time. Answers come on the main thread. */
final class Translator {
    static final String PACKAGE = "dev.davidv.translator";
    private static final int AT_ONCE = 3;

    interface Answer {
        /** text = null: it could not; language = the name of the language that is not installed, if that is why */
        void got(String text, String language);
    }

    private static final class Job {
        final String text, from, to;
        final Answer answer;

        Job(String text, String from, String to, Answer answer) {
            this.text = text;
            this.from = from;
            this.to = to;
            this.answer = answer;
        }
    }

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayDeque<Job> waiting = new ArrayDeque<>();
    private final List<Job> running = new ArrayList<>();
    private final Map<String, String> known = new ConcurrentHashMap<>();
    private ITranslationService service;
    private boolean bound, closed;

    Translator(Context c) {
        context = c;
    }

    static boolean installed(Context c) {
        try {
            return c.getPackageManager().getApplicationInfo(PACKAGE, 0).enabled;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** its list of languages to download */
    static Intent languages() {
        return new Intent(Intent.ACTION_MAIN).setClassName(PACKAGE, PACKAGE + ".MainActivity")
                .putExtra("dev.davidv.translator.OPEN_LANGUAGE_MANAGER", true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
    }

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName n, IBinder b) {
            service = ITranslationService.Stub.asInterface(b);
            more();
        }

        @Override
        public void onServiceDisconnected(ComponentName n) {
            service = null;                              // it crashed; Android starts it again
            for (Job j : new ArrayList<>(running)) finish(j, null, null);
        }
    };

    /** from = "" lets the engine find out the language */
    void translate(String text, String from, String to, Answer answer) {
        waiting.add(new Job(text, from, to, answer));
        if (!bound) {
            bound = context.bindService(new Intent().setClassName(PACKAGE, PACKAGE + ".AidlTranslationService"), connection,
                    Context.BIND_AUTO_CREATE);
            if (!bound) fail();
        }
        more();
    }

    private void fail() {
        while (!waiting.isEmpty()) waiting.poll().answer.got(null, null);
    }

    private void more() {
        while (!closed && service != null && running.size() < AT_ONCE && !waiting.isEmpty()) {
            final Job j = waiting.poll();
            String had = known.get(j.to + j.text);
            if (had != null) {
                j.answer.got(had, null);
                continue;
            }
            running.add(j);
            main.postDelayed(new Runnable() {            // an answer that never comes must not stop the others
                @Override
                public void run() {
                    finish(j, null, null);
                }
            }, 20000);
            try {
                service.translate(j.text, j.from, j.to, new ITranslationCallback.Stub() {
                    @Override
                    public void onTranslationResult(final String text) {
                        known.put(j.to + j.text, text);
                        answer(j, text, null);
                    }

                    @Override
                    public void onTranslationError(TranslationError e) {
                        answer(j, null, e != null && e.type == ErrorType.DETECTED_BUT_UNAVAILABLE ? e.language : null);
                    }
                });
            } catch (RemoteException e) {
                finish(j, null, null);
            }
        }
    }

    private void answer(final Job j, final String text, final String language) {
        main.post(new Runnable() {
            @Override
            public void run() {
                finish(j, text, language);
            }
        });
    }

    private void finish(Job j, String text, String language) {
        if (!running.remove(j) || closed) return;
        j.answer.got(text, language);
        more();
    }

    /** forget what was asked and not answered yet */
    void cancel() {
        waiting.clear();
        running.clear();
    }

    void close() {
        closed = true;
        cancel();
        if (bound) context.unbindService(connection);
        bound = false;
    }
}
