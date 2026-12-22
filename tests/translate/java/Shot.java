package org.f25.translate;
import android.graphics.BitmapFactory; import android.os.Bundle;
/** TEST ONLY: the translation over a saved picture */
public class Shot extends ScreenActivity {
    @Override protected void onCreate(Bundle b) { getIntent().putExtra("android.app.contextualsearch.extra.SCREENSHOT", BitmapFactory.decodeFile("/data/local/tmp/in.png")); super.onCreate(b); }
}
