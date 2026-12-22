package com.filterphone.app;

public class MainActivity extends android.app.Activity {
    @Override
    protected void onCreate(android.os.Bundle b) {
        super.onCreate(b);
        android.widget.TextView t = new android.widget.TextView(this);
        t.setText("the filter is open");
        setContentView(t);
    }
}
