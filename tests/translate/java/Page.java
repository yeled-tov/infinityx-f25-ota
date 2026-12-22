package org.f25.translate;
import android.app.Activity; import android.os.Bundle; import android.webkit.*;
/** TEST ONLY: a page of my own to translate, --es p NAME */
public class Page extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        WebView w = new WebView(this); w.getSettings().setJavaScriptEnabled(true); setContentView(w);
        String p = getIntent().getStringExtra("p");
        w.loadUrl("file:///android_asset/" + (p == null ? "article" : p) + ".html");
        final int y = getIntent().getIntExtra("y", 0);
        w.postDelayed(() -> w.scrollTo(0, y), 1200);
    }
}
