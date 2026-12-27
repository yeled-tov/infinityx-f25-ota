package com.shapsplus.kmarket.bootact;

public class LoadingActivityDefault extends android.app.Activity {
    @Override
    protected void onCreate(android.os.Bundle b) {
        super.onCreate(b);
        startActivity(new android.content.Intent(this, com.shapsplus.kmarket.UniRegActivity.class));
        finish();
    }
}
