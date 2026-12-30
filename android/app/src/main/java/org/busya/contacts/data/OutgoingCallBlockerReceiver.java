package org.busya.contacts.data;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

import org.busya.contacts.i18n.I18n;

/**
 * System-level outgoing call blocker when Parental Control is set to System level.
 * Blocks outgoing calls to numbers not in contacts while ALWAYS allowing 101, 102, 103, 104, and 112.
 */
public class OutgoingCallBlockerReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        if (!Intent.ACTION_NEW_OUTGOING_CALL.equals(intent.getAction())) return;
        String number = getResultData();
        if (number == null || number.trim().isEmpty()) {
            number = intent.getStringExtra(Intent.EXTRA_PHONE_NUMBER);
        }
        if (number == null || number.trim().isEmpty()) return;

        // Emergency numbers 101, 102, 103, 104, 112 are ALWAYS allowed
        if (ParentalControlManager.isAlwaysAllowedEmergency(number)) return;

        ContactRepository repo = ContactRepository.get(context.getApplicationContext());
        if (ParentalControlManager.shouldBlockSystemOutgoing(context.getApplicationContext(), repo, number)) {
            setResultData(null);
            try {
                I18n.init(context.getApplicationContext());
                Toast.makeText(context.getApplicationContext(),
                        I18n.t("pc_call_blocked_msg"), Toast.LENGTH_LONG).show();
            } catch (Exception ignored) {}
        }
    }
}
