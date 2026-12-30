package org.busya.contacts.data;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;

import org.busya.contacts.ContactDetailActivity;
import org.busya.contacts.i18n.I18n;
import org.busya.contacts.model.Contact;
import org.busya.contacts.ui.M3Theme;
import org.busya.contacts.ui.M3Views;

import java.util.ArrayList;
import java.util.List;

/**
 * Centralized call/SMS launcher supporting:
 * 1) Direct 1-tap calling (ACTION_CALL when CALL_PHONE is granted & enabled in Settings, else ACTION_DIAL).
 * 2) Dual-SIM selection (preferredSimSlot 0=SIM 1, 1=SIM 2 via TelecomManager PhoneAccountHandle + OEM SIM slot extras).
 * 3) Automatic Personal CRM lastContactedAt timestamp updates.
 * 4) Mass phone number readable formatting (+7 (999) 123-45-67).
 */
public class CallHelper {

    public static boolean hasCallPhonePermission(Context ctx) {
        return ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean hasPhoneStatePermission(Context ctx) {
        return ctx.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED;
    }

    public static List<PhoneAccountHandle> getSimAccounts(Context ctx) {
        List<PhoneAccountHandle> out = new ArrayList<>();
        try {
            if (hasPhoneStatePermission(ctx)) {
                TelecomManager tm = (TelecomManager) ctx.getSystemService(Context.TELECOM_SERVICE);
                if (tm != null) {
                    List<PhoneAccountHandle> handles = tm.getCallCapablePhoneAccounts();
                    if (handles != null) out.addAll(handles);
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    public static void placeCall(Context ctx, M3Theme theme, ContactRepository repo, Contact contact, String rawPhone, int overrideSimSlot) {
        String clean = ContactDetailActivity.cleanDialablePhone(rawPhone);
        if (clean.isEmpty()) return;

        if (!ParentalControlManager.isNumberAllowedToCall(ctx, repo, clean)) {
            if (theme != null) {
                M3Views.showAlert(ctx, theme, I18n.t("pc_title"), I18n.t("pc_call_blocked_msg"));
            }
            return;
        }

        int simSlot = overrideSimSlot >= 0 ? overrideSimSlot : (contact != null ? contact.preferredSimSlot : -1);
        boolean direct = repo != null && repo.isDirectCallEnabled() && hasCallPhonePermission(ctx);

        Intent intent = new Intent(direct ? Intent.ACTION_CALL : Intent.ACTION_DIAL,
                Uri.fromParts("tel", clean, null));

        if (simSlot >= 0) {
            List<PhoneAccountHandle> accounts = getSimAccounts(ctx);
            if (simSlot < accounts.size()) {
                intent.putExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, accounts.get(simSlot));
            }
            // Broad OEM Dual-SIM dialer slot extras
            intent.putExtra("com.android.phone.extra.slot", simSlot);
            intent.putExtra("simSlot", simSlot);
        }

        try {
            ctx.startActivity(intent);
            if (repo != null && contact != null && !contact.isMeCard) {
                repo.recordContactedNow(contact.id);
            }
        } catch (Exception e) {
            if (direct) {
                try {
                    ctx.startActivity(new Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", clean, null)));
                    if (repo != null && contact != null && !contact.isMeCard) {
                        repo.recordContactedNow(contact.id);
                    }
                    return;
                } catch (Exception ignored) {}
            }
            if (theme != null) {
                M3Views.showAlert(ctx, theme, I18n.t("call"), I18n.t("app_not_installed"));
            }
        }
    }

    public static void sendSms(Context ctx, M3Theme theme, ContactRepository repo, Contact contact, String rawPhone) {
        String clean = ContactDetailActivity.cleanDialablePhone(rawPhone);
        if (clean.isEmpty()) return;
        try {
            ctx.startActivity(new Intent(Intent.ACTION_SENDTO, Uri.fromParts("sms", clean, null)));
            if (repo != null && contact != null && !contact.isMeCard) {
                repo.recordContactedNow(contact.id);
            }
        } catch (Exception e) {
            if (theme != null) {
                M3Views.showAlert(ctx, theme, I18n.t("sms"), I18n.t("app_not_installed"));
            }
        }
    }

    /**
     * Normalizes Russian/Kazakhstan 11-digit numbers (89991234567 / +79991234567) to "+7 (999) 123-45-67",
     * Belarusian 12-digit numbers (+375291234567) to "+375 (29) 123-45-67",
     * and cleans extra spaces on other numbers while preserving USSD (*#) or extensions (,;).
     */
    public static String formatReadablePhone(String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return "";
        if (trimmed.contains("*") || trimmed.contains("#") || trimmed.contains(",") || trimmed.contains(";")) {
            return trimmed;
        }
        String digits = trimmed.replaceAll("\\D", "");
        if (digits.length() == 11 && (digits.startsWith("7") || digits.startsWith("8"))) {
            return "+7 (" + digits.substring(1, 4) + ") "
                    + digits.substring(4, 7) + "-"
                    + digits.substring(7, 9) + "-"
                    + digits.substring(9, 11);
        }
        if (digits.length() == 12 && digits.startsWith("375")) {
            return "+375 (" + digits.substring(3, 5) + ") "
                    + digits.substring(5, 8) + "-"
                    + digits.substring(8, 10) + "-"
                    + digits.substring(10, 12);
        }
        if (digits.length() == 12 && digits.startsWith("380")) {
            return "+380 (" + digits.substring(3, 5) + ") "
                    + digits.substring(5, 8) + "-"
                    + digits.substring(8, 10) + "-"
                    + digits.substring(10, 12);
        }
        if (trimmed.startsWith("+") && digits.length() >= 8) {
            return "+" + digits;
        }
        return trimmed;
    }
}
