package com.threemsystems.rentmanager;

import android.app.Activity;
import android.view.View;
import android.widget.Toast;

import com.google.android.material.snackbar.Snackbar;

import org.json.JSONObject;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class UiNotifier {
    private UiNotifier() {}

    public static void snack(Activity activity, String message) {
        if (activity == null) {
            return;
        }
        View root = activity.findViewById(android.R.id.content);
        if (root != null) {
            Snackbar.make(root, message, Snackbar.LENGTH_LONG).show();
        } else {
            Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
        }
    }

    public static String userMessage(String rawResult, String fallback) {
        if (rawResult == null || rawResult.trim().isEmpty()) {
            return fallback;
        }
        String trimmed = rawResult.trim();
        if (trimmed.startsWith("{")) {
            try {
                JSONObject json = new JSONObject(trimmed);
                if (json.has("message")) {
                    String message = friendly(json.getString("message"));
                    return message.isEmpty() ? fallback : message;
                }
            } catch (Exception ignored) {
            }
        }
        if (trimmed.length() > 180 || trimmed.contains("<html") || trimmed.contains("Warning") || trimmed.contains("Notice:")) {
            return fallback;
        }
        String message = friendly(trimmed.replace("\"", ""));
        return message.isEmpty() ? fallback : message;
    }

    private static final Pattern SAVED = Pattern.compile(
            "^(?:saving|updating|saving/updating)\\s+(?:your\\s+|the\\s+|new\\s+)?(.+?)\\s+succeeded\\W*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern FAILED = Pattern.compile(
            "^(?:saving|updating|saving/updating)\\s+(?:your\\s+|the\\s+|new\\s+)?(.+?)\\s+failed.*$",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    /**
     * Rewrites the server's older replies ("Saving your unit property succeeded.",
     * "... failed with ERROR=> <database error>") into short, consistent wording,
     * and never shows a raw database error to the user.
     */
    static String friendly(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.replaceAll("<[^>]*>", " ").replaceAll("\\s+", " ").trim();
        if (text.isEmpty()) {
            return "";
        }
        Matcher ok = SAVED.matcher(text);
        if (ok.matches()) {
            return capitalise(thing(ok.group(1))) + " saved.";
        }
        Matcher bad = FAILED.matcher(text);
        if (bad.matches()) {
            android.util.Log.w("PManager", "Server reported: " + text);
            return "Couldn't save the " + thing(bad.group(1)) + ". Check the details and try again.";
        }
        if (text.contains("ERROR=>") || text.toLowerCase(Locale.US).contains("sql")) {
            android.util.Log.w("PManager", "Server reported: " + text);
            return "Something went wrong on the server. Try again.";
        }
        switch (text.toLowerCase(Locale.US).replaceAll("\\W+$", "")) {
            case "submitting your request failed":
                return "Couldn't send your request. Try again.";
            case "could not change password":
                return "Couldn't change your password. Try again.";
            case "your current password or username maybe incorrect":
                return "Your username or current password is incorrect.";
            case "your password has been changed":
                return "Your password has been changed.";
            case "some tenant invoice(s) created":
                return "Some of the tenant invoices were created.";
            default:
                return text;
        }
    }

    private static String thing(String raw) {
        String t = raw.trim().toLowerCase(Locale.US);
        switch (t) {
            case "unit property":
                return "unit";
            case "properties":
                return "property";
            case "expenditure":
                return "expense";
            case "tenant invoice(s)":
                return "tenant invoices";
            case "bills invoice":
                return "bills invoice";
            default:
                return t;
        }
    }

    private static String capitalise(String t) {
        return t.isEmpty() ? t : Character.toUpperCase(t.charAt(0)) + t.substring(1);
    }

    public static boolean jsonSuccess(String rawResult) {
        if (rawResult == null) {
            return false;
        }
        try {
            JSONObject json = new JSONObject(rawResult.trim());
            Object success = json.opt("success");
            if (success instanceof Boolean) {
                return (Boolean) success;
            }
            return "true".equalsIgnoreCase(json.optString("success"));
        } catch (Exception e) {
            return false;
        }
    }
}
