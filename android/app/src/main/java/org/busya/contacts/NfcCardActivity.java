package org.busya.contacts;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.IntentFilter;
import android.nfc.NdefMessage;
import android.nfc.NdefRecord;
import android.nfc.NfcAdapter;
import android.nfc.Tag;
import android.nfc.tech.Ndef;
import android.nfc.tech.NdefFormatable;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.busya.contacts.data.ContactRepository;
import org.busya.contacts.i18n.I18n;
import org.busya.contacts.model.Contact;
import org.busya.contacts.ui.M3Theme;

import java.nio.charset.Charset;

/** Writes a contact vCard to an NFC tag / reads a vCard tag and imports it. Extra "contact_id" = write mode. */
public class NfcCardActivity extends Activity {
    private NfcAdapter nfc;
    private ContactRepository repo;
    private String writeVcf;
    private TextView status;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        I18n.init(this);
        repo = ContactRepository.get(this);
        M3Theme theme = M3Theme.of(this);
        I18n.applyLayoutDirection(this);
        nfc = NfcAdapter.getDefaultAdapter(this);

        String id = getIntent().getStringExtra("contact_id");
        if (id != null) {
            for (Contact c : repo.getContacts()) {
                if (id.equals(c.id)) { writeVcf = repo.exportContactsToVcf(java.util.Collections.singletonList(c), false); break; }
            }
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        M3Theme.applyWindowChrome(this, theme, root);
        status = new TextView(this);
        status.setTextColor(theme.onSurface);
        status.setTextSize(18);
        status.setGravity(Gravity.CENTER);
        status.setPadding(48, 48, 48, 48);
        root.addView(status);
        setContentView(root);

        if (nfc == null) status.setText(I18n.t("nfc_unavailable"));
        else if (!nfc.isEnabled()) status.setText(I18n.t("nfc_disabled"));
        else status.setText(I18n.t(writeVcf != null ? "nfc_tap_to_write" : "nfc_tap_to_read"));
        handle(getIntent());
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (nfc != null && nfc.isEnabled()) {
            Intent i = new Intent(this, getClass()).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
            int fl = android.os.Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
            PendingIntent pi = PendingIntent.getActivity(this, 0, i, fl);
            nfc.enableForegroundDispatch(this, pi, new IntentFilter[]{
                    new IntentFilter(NfcAdapter.ACTION_TAG_DISCOVERED),
                    new IntentFilter(NfcAdapter.ACTION_NDEF_DISCOVERED),
                    new IntentFilter(NfcAdapter.ACTION_TECH_DISCOVERED)}, null);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (nfc != null) try { nfc.disableForegroundDispatch(this); } catch (Exception ignored) {}
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handle(intent);
    }

    private void handle(Intent intent) {
        if (intent == null) return;
        Tag tag = intent.getParcelableExtra(NfcAdapter.EXTRA_TAG);
        if (writeVcf != null && tag != null) {
            status.setText(I18n.t(writeTag(tag) ? "nfc_write_ok" : "nfc_write_fail"));
            return;
        }
        android.os.Parcelable[] raw = intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES);
        if (raw == null) return;
        for (android.os.Parcelable p : raw) {
            for (NdefRecord r : ((NdefMessage) p).getRecords()) {
                String mime = r.toMimeType();
                if (mime != null && mime.contains("vcard")) {
                    String vcf = new String(r.getPayload(), Charset.forName("UTF-8"));
                    int n = repo.importFromVcfString(vcf);
                    Toast.makeText(this, I18n.t("nfc_imported") + ": " + n, Toast.LENGTH_LONG).show();
                    status.setText(I18n.t("nfc_imported") + ": " + n);
                    return;
                }
            }
        }
    }

    private boolean writeTag(Tag tag) {
        try {
            NdefMessage msg = new NdefMessage(new NdefRecord[]{
                    NdefRecord.createMime("text/vcard", writeVcf.getBytes(Charset.forName("UTF-8")))});
            Ndef ndef = Ndef.get(tag);
            if (ndef != null) {
                ndef.connect();
                if (!ndef.isWritable() || ndef.getMaxSize() < msg.toByteArray().length) { ndef.close(); return false; }
                ndef.writeNdefMessage(msg);
                ndef.close();
                return true;
            }
            NdefFormatable f = NdefFormatable.get(tag);
            if (f != null) { f.connect(); f.format(msg); f.close(); return true; }
        } catch (Exception ignored) {}
        return false;
    }
}
