package com.shapsplus.kmarket;

import android.widget.TextView;

public class UniRegActivity extends android.app.Activity {
    private TextView named(String id) {
        return (TextView) findViewById(getResources().getIdentifier(id, "id", getPackageName()));
    }

    @Override
    protected void onCreate(android.os.Bundle b) {
        super.onCreate(b);
        setContentView(getResources().getIdentifier("reg", "layout", getPackageName()));
        // the real one asks for it the same way: Android opens that page only from the app itself
        named("guard").setOnClickListener(v -> startActivity(new android.content.Intent("android.app.action.ADD_DEVICE_ADMIN")
                .putExtra("android.app.extra.DEVICE_ADMIN", new android.content.ComponentName(this, Admin.class))));
        named("ok").setOnClickListener(v -> android.util.Log.i("standin", "signed up, name=" + named("name").getText() + " dealer=" + named("et_friend").getText()
                // where the real one looks whether this phone may have its basic version, which costs nothing
                + ". way=" + (new java.io.File("system/etc/fk").exists() ? "free" : "pay")));
    }
}
