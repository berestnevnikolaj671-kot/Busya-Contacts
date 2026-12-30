package org.busya.contacts.data;

import android.content.Context;
import android.content.SharedPreferences;

import org.busya.contacts.model.Contact;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Parental Control manager:
 * - Master enable/disable toggle
 * - Password protection (SHA-256) preventing unauthorized disabling or changes
 * - Restrict adding unknown/new contacts
 * - Protect specific contacts from deletion
 * - Restrict calling numbers not in contacts (App level or System level)
 *   with Russian/international emergency numbers 101, 102, 103, 104, 112 ALWAYS allowed.
 */
public class ParentalControlManager {
    private static final String PREFS = "busya_parental_control";
    public static final String LEVEL_APP = "app";
    public static final String LEVEL_SYSTEM = "system";

    private static final Set<String> ALWAYS_ALLOWED_EMERGENCY = new HashSet<>(
            Arrays.asList("101", "102", "103", "104", "112")
    );

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isEnabled(Context ctx) {
        return prefs(ctx).getBoolean("pc_enabled", false);
    }

    public static void setEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean("pc_enabled", enabled).apply();
    }

    public static boolean hasPassword(Context ctx) {
        return !prefs(ctx).getString("pc_pwd_hash", "").isEmpty();
    }

    public static void setPassword(Context ctx, String plain) {
        if (plain == null || plain.trim().isEmpty()) return;
        prefs(ctx).edit().putString("pc_pwd_hash", CryptoBackup.sha256(plain.trim())).apply();
    }

    public static void clearPassword(Context ctx) {
        prefs(ctx).edit().remove("pc_pwd_hash").apply();
    }

    public static boolean verifyPassword(Context ctx, String plain) {
        if (plain == null) return false;
        String saved = prefs(ctx).getString("pc_pwd_hash", "");
        return !saved.isEmpty() && saved.equals(CryptoBackup.sha256(plain.trim()));
    }

    public static boolean isRestrictAddContacts(Context ctx) {
        return prefs(ctx).getBoolean("pc_restrict_add", false);
    }

    public static void setRestrictAddContacts(Context ctx, boolean restrict) {
        prefs(ctx).edit().putBoolean("pc_restrict_add", restrict).apply();
    }

    public static boolean isRestrictUnknownCalls(Context ctx) {
        return prefs(ctx).getBoolean("pc_restrict_calls", false);
    }

    public static void setRestrictUnknownCalls(Context ctx, boolean restrict) {
        prefs(ctx).edit().putBoolean("pc_restrict_calls", restrict).apply();
    }

    public static String getCallBlockLevel(Context ctx) {
        String v = prefs(ctx).getString("pc_call_level", LEVEL_APP);
        return LEVEL_SYSTEM.equals(v) ? LEVEL_SYSTEM : LEVEL_APP;
    }

    public static void setCallBlockLevel(Context ctx, String level) {
        prefs(ctx).edit().putString("pc_call_level",
                LEVEL_SYSTEM.equals(level) ? LEVEL_SYSTEM : LEVEL_APP).apply();
    }

    public static Set<String> getProtectedDeleteIds(Context ctx) {
        Set<String> raw = prefs(ctx).getStringSet("pc_protected_ids", null);
        return raw == null ? new HashSet<String>() : new HashSet<String>(raw);
    }

    public static void setProtectedDeleteIds(Context ctx, Set<String> ids) {
        prefs(ctx).edit().putStringSet("pc_protected_ids",
                ids == null ? new HashSet<String>() : new HashSet<String>(ids)).apply();
    }

    public static boolean isDeleteProtected(Context ctx, String contactId) {
        if (!isEnabled(ctx) || contactId == null || contactId.isEmpty()) return false;
        return getProtectedDeleteIds(ctx).contains(contactId);
    }

    public static boolean hasAnyDeleteProtected(Context ctx) {
        return isEnabled(ctx) && !getProtectedDeleteIds(ctx).isEmpty();
    }

    /**
     * Emergency numbers 101, 102, 103, 104, and 112 are ALWAYS allowed regardless of any restriction.
     */
    public static boolean isAlwaysAllowedEmergency(String rawNumber) {
        if (rawNumber == null) return false;
        String digits = rawNumber.replaceAll("[^0-9]", "");
        return ALWAYS_ALLOWED_EMERGENCY.contains(digits);
    }

    public static boolean isNumberInContacts(ContactRepository repo, String rawNumber) {
        if (repo == null || rawNumber == null || rawNumber.trim().isEmpty()) return false;
        if (repo.findContactByPhone(rawNumber, true) != null) return true;
        String target = rawNumber.replaceAll("[^0-9]", "");
        if (target.isEmpty()) return false;
        String targetLast10 = target.length() > 10 ? target.substring(target.length() - 10) : target;
        for (Contact c : repo.getActiveContacts(true)) {
            for (Contact.CatValue ph : c.phones) {
                if (ph.val == null) continue;
                String d = ph.val.replaceAll("[^0-9]", "");
                if (d.isEmpty()) continue;
                if (d.equals(target)) return true;
                if (d.length() >= 7 && targetLast10.length() >= 7) {
                    String dLast10 = d.length() > 10 ? d.substring(d.length() - 10) : d;
                    if (dLast10.equals(targetLast10)) return true;
                }
            }
        }
        return false;
    }

    /**
     * Returns true if calling rawNumber is permitted.
     * 101, 102, 103, 104, 112 are ALWAYS permitted.
     */
    public static boolean isNumberAllowedToCall(Context ctx, ContactRepository repo, String rawNumber) {
        if (isAlwaysAllowedEmergency(rawNumber)) return true;
        if (!isEnabled(ctx) || !isRestrictUnknownCalls(ctx)) return true;
        return isNumberInContacts(repo, rawNumber);
    }

    /**
     * True when System-level Parental Control should reject an incoming call from an unknown number.
     */
    public static boolean shouldBlockIncomingUnknown(Context ctx, ContactRepository repo, String rawNumber) {
        if (isAlwaysAllowedEmergency(rawNumber)) return false;
        if (!isEnabled(ctx) || !isRestrictUnknownCalls(ctx)) return false;
        if (!LEVEL_SYSTEM.equals(getCallBlockLevel(ctx))) return false;
        return !isNumberInContacts(repo, rawNumber);
    }

    /**
     * True when System-level Parental Control should cancel an outgoing call to a non-contact.
     */
    public static boolean shouldBlockSystemOutgoing(Context ctx, ContactRepository repo, String rawNumber) {
        if (isAlwaysAllowedEmergency(rawNumber)) return false;
        if (!isEnabled(ctx) || !isRestrictUnknownCalls(ctx)) return false;
        if (!LEVEL_SYSTEM.equals(getCallBlockLevel(ctx))) return false;
        return !isNumberInContacts(repo, rawNumber);
    }
}
