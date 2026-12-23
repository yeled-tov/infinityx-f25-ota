package org.f25.translate;
import android.app.Activity; import android.graphics.*; import android.os.Bundle; import android.util.Log;
import com.google.mlkit.common.model.*; import com.google.mlkit.nl.translate.*; import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.*; import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
/** TEST ONLY: is the engine there, how fast, how good */
public class Try extends Activity {
    static final String T = "F25TRY";
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Translator t = Translation.getClient(new TranslatorOptions.Builder().setSourceLanguage("en").setTargetLanguage("he").build());
        long a = System.currentTimeMillis();
        t.downloadModelIfNeeded(new DownloadConditions.Builder().build()).addOnSuccessListener(v -> {
            Log.i(T, "model ready after " + (System.currentTimeMillis() - a));
            String[] s = {"What a long press opens", "The translation is written over the texts on the screen.", "Hold the screen to see the original, tap a text to copy it.",
                "Your package was delivered yesterday. If you were not at home, please contact the post office.", "Sign in to continue", "Add to cart", "The government announced on Tuesday that the new law will take effect next month."};
            for (String x : s) { long q = System.currentTimeMillis(); t.translate(x).addOnSuccessListener(r -> Log.i(T, (System.currentTimeMillis() - q) + "ms " + x + " -> " + r)).addOnFailureListener(e -> Log.i(T, "fail", e)); }
        }).addOnFailureListener(e -> Log.i(T, "download", e));
        Bitmap m = BitmapFactory.decodeFile("/data/local/tmp/in.png");
        if (m == null) return;
        long o = System.currentTimeMillis();
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(InputImage.fromBitmap(m, 0)).addOnSuccessListener(r -> {
            Log.i(T, "ocr " + (System.currentTimeMillis() - o) + "ms, blocks " + r.getTextBlocks().size());
            for (Text.TextBlock k : r.getTextBlocks()) for (Text.Line l : k.getLines()) Log.i(T, k.getBoundingBox().toShortString() + " " + l.getBoundingBox().toShortString() + " " + l.getAngle() + " " + l.getConfidence() + " " + l.getRecognizedLanguage() + " " + l.getText());
        }).addOnFailureListener(e -> Log.i(T, "ocr", e));
    }
}
