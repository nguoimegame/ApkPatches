package app.jaecoo.extension.youtube;

import android.accounts.Account;
import android.accounts.AccountManager;
import android.content.Context;
import android.os.Bundle;
import android.util.Log;

/**
 * The YouTube OAuth token of the microG account, asked for in YouTube's own process (microG RE
 * answers by package name, so only the patched YouTube gets one). Never shows UI: when microG wants
 * the user to pick or consent, the list reports "not signed in" and the card offers
 * {@link AccountPickActivity}. Blocking: call off the main thread.
 */
final class Auth implements Feed.TokenSource {

    static final String ACCOUNT_TYPE = "app.revanced";
    static final String SCOPE = "oauth2:https://www.googleapis.com/auth/youtube";

    private final Context context;
    private String cached;

    Auth(Context context) {
        this.context = context.getApplicationContext();
    }

    static boolean hasAccount(Context context) {
        try {
            return AccountManager.get(context).getAccountsByType(ACCOUNT_TYPE).length > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    public synchronized String token() throws FeedError {
        if (cached != null) {
            return cached;
        }
        try {
            AccountManager manager = AccountManager.get(context);
            Account[] accounts = manager.getAccountsByType(ACCOUNT_TYPE);
            if (accounts.length == 0) {
                Log.i(Embed.TAG, "no account visible to YouTube");
                throw new FeedError(EmbedContract.ERROR_NOT_SIGNED_IN);
            }
            Bundle result = manager.getAuthToken(accounts[0], SCOPE, null, false, null, null).getResult();
            String token = result.getString(AccountManager.KEY_AUTHTOKEN);
            if (token == null || token.isEmpty()) {
                Log.i(Embed.TAG, "token needs user action=" + result.containsKey(AccountManager.KEY_INTENT));
                throw new FeedError(EmbedContract.ERROR_NOT_SIGNED_IN);
            }
            cached = token;
            return token;
        } catch (FeedError e) {
            throw e;
        } catch (java.io.IOException e) {
            throw new FeedError(EmbedContract.ERROR_NETWORK, e);
        } catch (Throwable t) {
            Log.w(Embed.TAG, "token failed: " + t.getClass().getSimpleName());
            throw new FeedError(EmbedContract.ERROR_NOT_SIGNED_IN, t);
        }
    }

    @Override
    public synchronized void invalidate(String token) {
        if (token != null && token.equals(cached)) {
            cached = null;
        }
        try {
            AccountManager.get(context).invalidateAuthToken(ACCOUNT_TYPE, token);
        } catch (Throwable ignored) {
            // The next getAuthToken asks microG again anyway.
        }
    }
}
