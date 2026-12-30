package com.shapsplus.kmarket;

import android.accounts.Account;
import android.accounts.AccountAuthenticatorResponse;
import android.os.Bundle;

/** an account on the phone, as a phone in use has: with one Android does not take a new manager just like that */
public class Accounts extends android.app.Service {
    @Override
    public android.os.IBinder onBind(android.content.Intent i) {
        return new android.accounts.AbstractAccountAuthenticator(this) {
            public Bundle editProperties(AccountAuthenticatorResponse r, String t) { return null; }
            public Bundle addAccount(AccountAuthenticatorResponse r, String t, String a, String[] f, Bundle o) { return null; }
            public Bundle confirmCredentials(AccountAuthenticatorResponse r, Account a, Bundle o) { return null; }
            public Bundle getAuthToken(AccountAuthenticatorResponse r, Account a, String t, Bundle o) { return null; }
            public String getAuthTokenLabel(String t) { return t; }
            public Bundle updateCredentials(AccountAuthenticatorResponse r, Account a, String t, Bundle o) { return null; }
            public Bundle hasFeatures(AccountAuthenticatorResponse r, Account a, String[] f) { Bundle b = new Bundle(); b.putBoolean(android.accounts.AccountManager.KEY_BOOLEAN_RESULT, false); return b; }
        }.getIBinder();
    }
}
