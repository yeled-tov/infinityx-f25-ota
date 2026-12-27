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
        named("ok").setOnClickListener(v -> android.util.Log.i("standin", "signed up, name=" + named("name").getText() + " dealer=" + named("et_friend").getText() + "."));
    }
}
