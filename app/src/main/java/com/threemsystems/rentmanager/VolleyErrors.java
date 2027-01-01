package com.threemsystems.rentmanager;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;

import com.android.volley.TimeoutError;
import com.android.volley.VolleyError;

public final class VolleyErrors {
    private VolleyErrors() {}

    public static String message(VolleyError error) {
        if (error instanceof TimeoutError) {
            return "The server took too long to respond. Try again.";
        }
        if (error == null || error.networkResponse == null) {
            return "Couldn't reach the server. Check your connection and try again.";
        }
        if (sessionExpired(error)) {
            return EXPIRED;
        }
        return "The server returned an error. Try again.";
    }

    /** As {@link #message}, for a save: after a timeout it may or may not have gone through. */
    public static String saveMessage(VolleyError error) {
        return error instanceof TimeoutError
                ? "The server took too long to reply. This may still have gone through, so check before trying again."
                : message(error);
    }

    private static final String EXPIRED = "Your session has expired. Sign in again.";

    /** The server answers 401 when the login token is missing or older than its seven days. */
    public static boolean sessionExpired(VolleyError error) {
        return error != null && error.networkResponse != null && error.networkResponse.statusCode == 401;
    }

    /** On an expired login, clears the session and opens the sign-in screen. Returns true when it did. */
    public static boolean signOutIfExpired(Context context, VolleyError error) {
        if (!sessionExpired(error)) {
            return false;
        }
        Context target = context != null ? context : PManagerApp.get();
        if (target == null || !SessionManager.get(target).isLoggedIn()) {
            return true;
        }
        SessionManager.get(target).clear();
        Intent login = new Intent(target, LoginActivity.class);
        login.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        login.putExtra(LoginActivity.EXTRA_NOTICE, EXPIRED);
        target.startActivity(login);
        return true;
    }

    public static void show(Context context, VolleyError error) {
        if (signOutIfExpired(context, error)) {
            return;
        }
        if (context instanceof Activity) {
            UiNotifier.snack((Activity) context, message(error));
        }
    }
}
