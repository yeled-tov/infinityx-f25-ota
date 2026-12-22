package org.f25.translate;

import android.content.Context;
import android.util.Log;

import com.google.android.gms.common.moduleinstall.ModuleInstall;
import com.google.android.gms.common.moduleinstall.ModuleInstallClient;
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.common.model.RemoteModelManager;
import com.google.mlkit.nl.languageid.IdentifiedLanguage;
import com.google.mlkit.nl.languageid.LanguageIdentification;
import com.google.mlkit.nl.languageid.LanguageIdentifier;
import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.TranslateRemoteModel;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import android.graphics.Bitmap;

import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Google's own engines, working on the phone: the text reader and the translator of ML Kit. The language packs are the ones
 * Google Translate uses without internet; they come from Google once, and no text leaves the phone. Nothing here may be
 * called on the main thread.
 */
final class Engine implements AutoCloseable {
    private static final String TAG = "F25Translate";

    private TextRecognizer reader;
    private LanguageIdentifier identifier;
    private Translator translator;
    private String pair = "";

    static <T> T wait(Task<T> t, long seconds) throws IllegalStateException {
        try {
            return Tasks.await(t, seconds, TimeUnit.SECONDS);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException(e.getCause() != null ? e.getCause() : e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    // ---------------------------------------------------------------- the text reader

    private TextRecognizer reader() {
        if (reader == null) reader = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        return reader;
    }

    /** the text reader is a part of Google Play services that comes on its own */
    boolean canRead(Context c) {
        try {
            return wait(ModuleInstall.getClient(c).areModulesAvailable(reader()), 5).areModulesAvailable();
        } catch (IllegalStateException e) {
            Log.w(TAG, "text reader", e);
            return false;
        }
    }

    /** asks Play services for the reader; it comes when there is internet */
    void askReader(Context c) {
        ModuleInstallClient m = ModuleInstall.getClient(c);
        try {
            wait(m.installModules(ModuleInstallRequest.newBuilder().addApi(reader()).build()), 20);
        } catch (IllegalStateException e) {
            Log.w(TAG, "text reader not installed", e);
        }
    }

    Text look(Bitmap shot) {
        return wait(reader().process(InputImage.fromBitmap(shot, 0)), 12);
    }

    // ---------------------------------------------------------------- languages

    /** ML Kit's code of a language ("iw" and "he" are the same), or null if it cannot translate it */
    static String code(String tag) {
        if (tag == null || tag.isEmpty() || tag.startsWith("und")) return null;
        String l = tag.toLowerCase(Locale.ROOT).split("[-_]")[0];
        if (l.equals("iw")) l = "he";
        if (l.equals("nb") || l.equals("nn")) l = "no";
        if (l.equals("fil")) l = "tl";
        return TranslateLanguage.getAllLanguages().contains(l) ? l : null;
    }

    static String name(String code) {
        String n = new Locale(code).getDisplayLanguage();
        return n.isEmpty() ? code : n.substring(0, 1).toUpperCase() + n.substring(1);
    }

    static boolean rightToLeft(String code) {
        return code.equals("he") || code.equals("ar") || code.equals("fa") || code.equals("ur");
    }

    /** the language of a text, or null when it is not clear */
    String language(String text, float sure) {
        if (identifier == null) identifier = LanguageIdentification.getClient();
        try {
            for (IdentifiedLanguage l : wait(identifier.identifyPossibleLanguages(text), 5)) {
                return l.getConfidence() >= sure ? code(l.getLanguageTag()) : null;
            }
        } catch (IllegalStateException e) {
            Log.w(TAG, "language", e);
        }
        return null;
    }

    // ---------------------------------------------------------------- packs

    /** the languages whose pack is on the phone; English needs none */
    static Set<String> packs() {
        Set<String> s = new TreeSet<>();
        s.add("en");
        for (TranslateRemoteModel m : wait(RemoteModelManager.getInstance().getDownloadedModels(TranslateRemoteModel.class), 10)) {
            s.add(m.getLanguage());
        }
        return s;
    }

    static Task<Void> download(String code, boolean wifiOnly) {
        DownloadConditions.Builder b = new DownloadConditions.Builder();
        if (wifiOnly) b.requireWifi();
        return RemoteModelManager.getInstance().download(new TranslateRemoteModel.Builder(code).build(), b.build());
    }

    static Task<Void> delete(String code) {
        return RemoteModelManager.getInstance().deleteDownloadedModel(new TranslateRemoteModel.Builder(code).build());
    }

    // ---------------------------------------------------------------- translating

    private synchronized void use(String from, String to) {
        if (pair.equals(from + to)) return;
        if (translator != null) translator.close();
        translator = Translation.getClient(new TranslatorOptions.Builder().setSourceLanguage(from).setTargetLanguage(to).build());
        pair = from + to;
    }

    /** loads the packs, so that the first text does not wait for them */
    void warm(String from, String to) {
        try {
            translate("ok", from, to);
        } catch (IllegalStateException e) {
            Log.i(TAG, "not ready: " + e.getMessage());
        }
    }

    synchronized String translate(String text, String from, String to) {
        use(from, to);
        return wait(translator.translate(text), 20);
    }

    @Override
    public synchronized void close() {
        if (translator != null) translator.close();
        if (identifier != null) identifier.close();
        if (reader != null) reader.close();
        translator = null;
        identifier = null;
        reader = null;
        pair = "";
    }
}
