package org.busya.contacts.data;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.telephony.TelephonyManager;

import org.busya.contacts.ContactDetailActivity;
import org.busya.contacts.MainActivity;
import org.busya.contacts.R;
import org.busya.contacts.i18n.I18n;
import org.busya.contacts.model.Contact;

/**
 * 100% Offline Local Caller ID Receiver for local-only & private contacts not stored in Android's system phonebook.
 */
public class CallerIdPhoneReceiver extends BroadcastReceiver {
    public static final String CHANNEL_ID = "busya_caller_id";
    private static final int NOTIF_ID = 8901;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !TelephonyManager.ACTION_PHONE_STATE_CHANGED.equals(intent.getAction())) {
            return;
        }
        I18n.init(context);
        ContactRepository repo = ContactRepository.get(context);
        if (!repo.isOfflineCallerIdEnabled()) return;

        String state = intent.getStringExtra(TelephonyManager.EXTRA_STATE);
        if (TelephonyManager.EXTRA_STATE_IDLE.equals(state)) {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(NOTIF_ID);
            return;
        }

        if (TelephonyManager.EXTRA_STATE_RINGING.equals(state)) {
            String incoming = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER);
            if (incoming != null && !incoming.trim().isEmpty()) {
                notifyIncomingIfMatched(context, repo, incoming.trim());
            }
        }
    }

    public static void notifyIncomingIfMatched(Context ctx, ContactRepository repo, String incomingNumber) {
        if (incomingNumber == null || incomingNumber.trim().isEmpty()) return;
        I18n.init(ctx);
        if (!repo.isOfflineCallerIdEnabled()) return;

        // Match local contacts (and private contacts when vault is unlocked or Caller ID for private is allowed)
        boolean includePrivate = repo.isPrivateVaultRealUnlocked() || repo.isCallerIdIncludePrivate();
        Contact matched = repo.findContactByPhone(incomingNumber, includePrivate);
        if (matched == null) return;

        // Update CRM lastContactedAt automatically
        repo.recordContactedNow(matched.id);

        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, I18n.t("offline_caller_id"), NotificationManager.IMPORTANCE_HIGH);
            nm.createNotificationChannel(ch);
        }

        String displayName = repo.getFullName(matched, false);
        StringBuilder body = new StringBuilder();
        body.append(incomingNumber);
        if (!matched.organizations.isEmpty()) {
            body.append(" • ").append(matched.organizations.get(0));
        }
        if (!matched.timeline.isEmpty()) {
            body.append("\n").append(matched.timeline.get(0).text);
        } else if (!matched.notes.isEmpty()) {
            String firstLine = matched.notes.split("\\r?\\n")[0];
            body.append("\n").append(firstLine);
        }

        Intent open;
        if (matched.isPrivate && !repo.isPrivateVaultRealUnlocked()) {
            open = new Intent(ctx, MainActivity.class);
        } else {
            open = new Intent(ctx, ContactDetailActivity.class);
            open.putExtra("contact_id", matched.id);
        }
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getActivity(ctx, 8902, open, flags);

        Notification.Builder nb = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, CHANNEL_ID)
                : new Notification.Builder(ctx).setPriority(Notification.PRIORITY_HIGH);
        nb.setSmallIcon(R.drawable.ic_call)
                .setContentTitle(I18n.t("offline_caller_id") + ": " + displayName)
                .setContentText(body.toString())
                .setStyle(new Notification.BigTextStyle().bigText(body.toString()))
                .setContentIntent(pi)
                .setAutoCancel(true);
        nm.notify(NOTIF_ID, nb.build());
    }
}
