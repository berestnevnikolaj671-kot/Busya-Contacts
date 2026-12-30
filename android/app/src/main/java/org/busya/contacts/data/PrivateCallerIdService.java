package org.busya.contacts.data;

import android.net.Uri;
import android.os.Build;
import android.telecom.Call;
import android.telecom.CallScreeningService;

/**
 * Android CallScreeningService (API 24+):
 * 1) Zero-cloud, 100% offline Caller ID lookup of local & private Busya Contacts.
 * 2) When Parental Control is enabled at System level, blocks incoming calls from numbers
 *    not in contacts (emergency numbers 101, 102, 103, 104, 112 are always allowed).
 */
public class PrivateCallerIdService extends CallScreeningService {

    @Override
    public void onScreenCall(Call.Details callDetails) {
        boolean blockCall = false;
        try {
            if (callDetails != null) {
                Uri handle = callDetails.getHandle();
                String num = (handle != null && handle.getSchemeSpecificPart() != null)
                        ? handle.getSchemeSpecificPart().trim()
                        : "";
                ContactRepository repo = ContactRepository.get(getApplicationContext());
                if (ParentalControlManager.shouldBlockIncomingUnknown(getApplicationContext(), repo, num)) {
                    blockCall = true;
                } else if (!num.isEmpty()) {
                    CallerIdPhoneReceiver.notifyIncomingIfMatched(getApplicationContext(), repo, num);
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (callDetails != null) {
                CallResponse.Builder b = new CallResponse.Builder()
                        .setDisallowCall(blockCall)
                        .setRejectCall(blockCall);
                if (Build.VERSION.SDK_INT >= 29) {
                    b.setSkipCallLog(false);
                    b.setSkipNotification(blockCall);
                }
                respondToCall(callDetails, b.build());
            }
        }
    }
}
