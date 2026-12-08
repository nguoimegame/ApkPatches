package app.jaecoo.extension.youtube;

import android.accounts.AccountManager;
import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

/**
 * Opened when the card's "Sign in" is tapped: lets the user pick the microG account once so that
 * YouTube may use it (no password is typed here). With no account at all it opens YouTube itself,
 * where signing in works as usual.
 */
public final class AccountPickActivity extends Activity {

    private static final int PICK = 1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            return;
        }
        try {
            if (Auth.hasAccount(this)) {
                askToken();
                return;
            }
            Intent pick = AccountManager.newChooseAccountIntent(
                null, null, new String[] {Auth.ACCOUNT_TYPE}, null, null, null, null);
            startActivityForResult(pick, PICK);
        } catch (Throwable t) {
            Log.w(Embed.TAG, "account picker failed", t);
            openYouTube();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        String name = data == null ? null : data.getStringExtra(AccountManager.KEY_ACCOUNT_NAME);
        Log.i(Embed.TAG, "account pick result=" + resultCode + " picked=" + (name != null));
        if (name == null && !Auth.hasAccount(this)) {
            openYouTube();
            return;
        }
        askToken();
    }

    /** Lets microG show its consent screen, if it has one, while this activity is in front. */
    private void askToken() {
        try {
            AccountManager manager = AccountManager.get(this);
            android.accounts.Account[] accounts = manager.getAccountsByType(Auth.ACCOUNT_TYPE);
            if (accounts.length == 0) {
                finish();
                return;
            }
            manager.getAuthToken(accounts[0], Auth.SCOPE, null, this, future -> finish(), null);
        } catch (Throwable t) {
            Log.w(Embed.TAG, "token request failed", t);
            finish();
        }
    }

    private void openYouTube() {
        try {
            Intent main = getPackageManager().getLaunchIntentForPackage(getPackageName());
            if (main != null) {
                startActivity(main);
            }
        } catch (Throwable t) {
            Log.w(Embed.TAG, "open YouTube failed", t);
        }
        finish();
    }
}
