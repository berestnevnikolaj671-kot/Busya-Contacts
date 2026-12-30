package org.busya.contacts;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.CallLog;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.busya.contacts.data.ContactRepository;
import org.busya.contacts.data.CryptoBackup;
import org.busya.contacts.data.ReferenceData;
import org.busya.contacts.data.SystemContactsManager;
import org.busya.contacts.i18n.I18n;
import org.busya.contacts.model.Contact;
import org.busya.contacts.ui.M3Theme;
import org.busya.contacts.ui.M3Views;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class ContactDetailActivity extends Activity {
    private static final int REQ_SYSTEM_LOCK_DETAIL = 4102;

    private ContactRepository repo;
    private M3Theme theme;
    private String contactId;
    private Contact contact;
    private boolean unlockPromptShowing = false;
    private boolean bankCardsUnlocked = false;
    private int callLogLoadGeneration = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        I18n.init(this);
        repo = ContactRepository.get(this);
        if (savedInstanceState != null && savedInstanceState.containsKey("contact_id")) {
            contactId = savedInstanceState.getString("contact_id");
            bankCardsUnlocked = savedInstanceState.getBoolean("bank_cards_unlocked", false);
        } else {
            contactId = getIntent().getStringExtra("contact_id");
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (contactId != null) {
            outState.putString("contact_id", contactId);
        }
        outState.putBoolean("bank_cards_unlocked", bankCardsUnlocked);
    }

    @Override
    protected void onResume() {
        super.onResume();
        contact = repo.findActiveById(contactId);
        if (contact == null) {
            finish();
            return;
        }
        if (contact.isPrivate && !repo.isPrivateVaultAccessible()) {
            theme = M3Theme.of(this);
            LinearLayout blank = new LinearLayout(this);
            M3Theme.applyWindowChrome(this, theme, blank);
            setContentView(blank);
            if (!unlockPromptShowing) {
                promptUnlockForPrivateContact();
            }
            return;
        }
        buildUi();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SYSTEM_LOCK_DETAIL) {
            unlockPromptShowing = false;
            if (resultCode == RESULT_OK) {
                repo.setPrivateVaultUnlocked(true);
                // onResume() runs immediately after onActivityResult() and builds the UI cleanly once
            } else {
                finish();
            }
        }
    }

    private void promptUnlockForPrivateContact() {
        unlockPromptShowing = true;
        if (repo.isUseSystemLock()) {
            KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
            if (km != null && km.isKeyguardSecure()) {
                Intent i = km.createConfirmDeviceCredentialIntent(I18n.t("private_vault"), I18n.t("enter_pin"));
                if (i != null) {
                    startActivityForResult(i, REQ_SYSTEM_LOCK_DETAIL);
                    return;
                }
            }
        }
        if (repo.hasPin()) {
            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setBackground(M3Views.roundedBg(this, theme.surfaceContainerHigh, 28));
            root.setPadding(M3Views.dp(this, 24), M3Views.dp(this, 22), M3Views.dp(this, 24), M3Views.dp(this, 18));

            TextView title = new TextView(this);
            title.setText(I18n.t("private_vault"));
            title.setTextColor(theme.onSurface);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 19));
            title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            title.setPadding(0, 0, 0, M3Views.dp(this, 12));
            root.addView(title);

            final EditText pinEt = M3Views.outlinedInput(this, theme, I18n.t("enter_pin"));
            pinEt.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
            root.addView(pinEt);

            final AlertDialog dlg = M3Views.createM3Dialog(this, root, true);
            dlg.setOnCancelListener(new DialogInterface.OnCancelListener() {
                @Override public void onCancel(DialogInterface dialog) {
                    unlockPromptShowing = false;
                    finish();
                }
            });

            LinearLayout actions = new LinearLayout(this);
            actions.setGravity(Gravity.END);

            TextView cancelBtn = M3Views.tonalButton(this, theme, I18n.t("cancel"));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.setMarginEnd(M3Views.dp(this, 10));
            cancelBtn.setLayoutParams(clp);
            cancelBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    unlockPromptShowing = false;
                    dlg.dismiss();
                    finish();
                }
            });
            actions.addView(cancelBtn);

            TextView ok = M3Views.filledButton(this, theme, I18n.t("ok"));
            ok.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (repo.verifyPin(pinEt.getText().toString())) {
                        unlockPromptShowing = false;
                        repo.setPrivateVaultUnlocked(true);
                        dlg.dismiss();
                        buildUi();
                    } else {
                        Toast.makeText(ContactDetailActivity.this, I18n.t("wrong_pin"), Toast.LENGTH_SHORT).show();
                    }
                }
            });
            actions.addView(ok);
            root.addView(actions);
            dlg.show();
            return;
        }
        unlockPromptShowing = false;
        finish();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == SystemContactsManager.REQ_CALL_LOG_PERMISSION) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                buildUi();
            } else {
                Toast.makeText(this, I18n.t("perm_denied"), Toast.LENGTH_SHORT).show();
            }
        }
    }

    public static String cleanDialablePhone(String raw) {
        if (raw == null) return "";
        return raw.replaceAll("[^\\d+*#,;]", "");
    }

    private void buildUi() {
        theme = M3Theme.of(this);
        I18n.applyLayoutDirection(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        M3Theme.applyWindowChrome(this, theme, root);

        // M3 Top App Bar
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPaddingRelative(M3Views.dp(this, 6), M3Views.dp(this, 8), M3Views.dp(this, 6), M3Views.dp(this, 8));

        ImageView backBtn = M3Views.iconButton(this, R.drawable.ic_arrow_back, theme.onSurface,
                M3Theme.withAlpha(theme.primary, 40), 24, 42);
        backBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        topBar.addView(backBtn);

        View spacer = new View(this);
        topBar.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        // QR Code
        ImageView qrBtn = M3Views.iconButton(this, R.drawable.ic_qr_code, theme.onSurface,
                M3Theme.withAlpha(theme.primary, 40), 22, 42);
        qrBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                M3Views.showQrDialog(ContactDetailActivity.this, theme, contact, repo);
            }
        });
        topBar.addView(qrBtn);

        // Share Contact
        ImageView shareBtn = M3Views.iconButton(this, R.drawable.ic_share, theme.onSurface,
                M3Theme.withAlpha(theme.primary, 40), 22, 42);
        shareBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                M3Views.showShareDialog(ContactDetailActivity.this, theme, contact, repo);
            }
        });
        topBar.addView(shareBtn);

        // Pin Shortcut to Home Screen (disabled for private contacts to protect privacy)
        if (!contact.isMeCard) {
            if (!contact.isPrivate) {
                ImageView pinBtn = M3Views.iconButton(this, R.drawable.ic_push_pin, theme.onSurface,
                        M3Theme.withAlpha(theme.primary, 40), 22, 42);
                pinBtn.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { pinShortcutToHomeScreen(); }
                });
                topBar.addView(pinBtn);
            }

            final ImageView favBtn = M3Views.iconButton(this,
                    contact.favorite ? R.drawable.ic_star : R.drawable.ic_star_outline,
                    contact.favorite ? theme.starColor : theme.onSurfaceVariant,
                    M3Theme.withAlpha(theme.starColor, 40), 24, 42);
            favBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    contact.favorite = !contact.favorite;
                    final boolean newFav = contact.favorite;
                    final long sysId = contact.systemContactId;
                    final boolean pushSys = sysId > 0 && !contact.isPrivate && repo.isAutoSyncSystem()
                            && SystemContactsManager.hasWritePermission(ContactDetailActivity.this);
                    if (!pushSys && !contact.isPrivate) {
                        contact.systemDirty = true;
                    }
                    repo.upsertContact(contact);
                    favBtn.setImageResource(newFav ? R.drawable.ic_star : R.drawable.ic_star_outline);
                    favBtn.setColorFilter(newFav ? theme.starColor : theme.onSurfaceVariant, PorterDuff.Mode.SRC_IN);
                    if (pushSys) {
                        final Context appCtx = getApplicationContext();
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                SystemContactsManager.updateStarred(appCtx, sysId, newFav);
                            }
                        }).start();
                    }
                }
            });
            topBar.addView(favBtn);
        }

        ImageView editBtn = M3Views.iconButton(this, R.drawable.ic_edit, theme.onSurface,
                M3Theme.withAlpha(theme.primary, 40), 22, 42);
        editBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(ContactDetailActivity.this, ContactEditorActivity.class);
                i.putExtra("contact_id", contact.id);
                i.putExtra("is_me_card", contact.isMeCard);
                i.putExtra("internal_token", repo.getInternalNavToken());
                startActivity(i);
            }
        });
        topBar.addView(editBtn);

        ImageView delBtn = M3Views.iconButton(this, R.drawable.ic_delete, theme.error,
                M3Theme.withAlpha(theme.error, 40), 22, 42);
        delBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { confirmDelete(); }
        });
        topBar.addView(delBtn);

        root.addView(topBar);

        // Scrollable body
        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(M3Views.dp(this, 16), M3Views.dp(this, 8), M3Views.dp(this, 16), M3Views.dp(this, 24));

        // Hero Header
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        hero.setPadding(0, M3Views.dp(this, 8), 0, M3Views.dp(this, 18));

        hero.addView(M3Views.avatarView(this, theme, contact, repo, 96));

        TextView nameTv = new TextView(this);
        nameTv.setText(repo.getFullName(contact, false));
        nameTv.setTextColor(theme.onSurface);
        nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 25));
        nameTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        nameTv.setGravity(Gravity.CENTER);
        nameTv.setPadding(0, M3Views.dp(this, 14), 0, M3Views.dp(this, 4));
        hero.addView(nameTv);

        if (!contact.nickname.isEmpty()) {
            TextView nickTv = new TextView(this);
            nickTv.setText("@" + contact.nickname.replaceFirst("^@", ""));
            nickTv.setTextColor(theme.primary);
            nickTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 15));
            hero.addView(nickTv);
        }

        if (repo.isFieldVisible("organization")) {
            StringBuilder oj = new StringBuilder();
            if (!contact.jobs.isEmpty()) oj.append(contact.jobs.get(0).val);
            if (!contact.organizations.isEmpty()) {
                if (oj.length() > 0) oj.append(" • ");
                oj.append(contact.organizations.get(0));
            }
            if (oj.length() > 0) {
                TextView ojTv = new TextView(this);
                ojTv.setText(oj.toString());
                ojTv.setTextColor(theme.onSurfaceVariant);
                ojTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 14));
                ojTv.setGravity(Gravity.CENTER);
                ojTv.setPadding(0, M3Views.dp(this, 4), 0, 0);
                hero.addView(ojTv);
            }
        }

        // Importance, Private & System badges
        LinearLayout badges = new LinearLayout(this);
        badges.setOrientation(LinearLayout.HORIZONTAL);
        badges.setGravity(Gravity.CENTER);
        badges.setPadding(0, M3Views.dp(this, 10), 0, 0);

        if (contact.isMeCard) {
            badges.addView(M3Views.iconChip(this, theme, R.drawable.ic_badge, I18n.t("my_profile"), true));
        } else {
            badges.addView(M3Views.iconChip(this, theme, R.drawable.ic_bolt,
                    I18n.t("importance") + ": " + contact.importance + "/10", true));
        }

        if (contact.isPrivate) {
            LinearLayout privChip = M3Views.iconChip(this, theme, R.drawable.ic_shield, I18n.t("filter_private"), false);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            plp.setMarginStart(M3Views.dp(this, 8));
            privChip.setLayoutParams(plp);
            badges.addView(privChip);
        } else if (contact.systemContactId > 0) {
            LinearLayout sysChip = M3Views.iconChip(this, theme, R.drawable.ic_check, I18n.t("synced_badge"), false);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.setMarginStart(M3Views.dp(this, 8));
            sysChip.setLayoutParams(slp);
            badges.addView(sysChip);
        }
        hero.addView(badges);

        // Quick Action Tonal Buttons (Call, SMS, QR)
        LinearLayout quickRow = new LinearLayout(this);
        quickRow.setOrientation(LinearLayout.HORIZONTAL);
        quickRow.setGravity(Gravity.CENTER);
        quickRow.setPadding(0, M3Views.dp(this, 18), 0, 0);

        if (!contact.phones.isEmpty() && !contact.isMeCard) {
            final String cleanNum = cleanDialablePhone(contact.phones.get(0).val);
            if (!cleanNum.isEmpty()) {
                LinearLayout callBtn = M3Views.filledIconButton(this, theme, R.drawable.ic_call, I18n.t("call"));
                callBtn.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { dialNumber(cleanNum); }
                });
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.setMarginEnd(M3Views.dp(this, 10));
                callBtn.setLayoutParams(clp);
                quickRow.addView(callBtn);

                LinearLayout smsBtn = M3Views.tonalIconButton(this, theme, R.drawable.ic_sms, I18n.t("sms"));
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                slp.setMarginEnd(M3Views.dp(this, 10));
                smsBtn.setLayoutParams(slp);
                smsBtn.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { smsNumber(cleanNum); }
                });
                quickRow.addView(smsBtn);
            }
        }

        LinearLayout qrActionBtn = M3Views.tonalIconButton(this, theme, R.drawable.ic_qr_code, "QR");
        qrActionBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                M3Views.showQrDialog(ContactDetailActivity.this, theme, contact, repo);
            }
        });
        quickRow.addView(qrActionBtn);
        hero.addView(quickRow);

        body.addView(hero);

        // Phones (with 1-tap Copy & USSD/extension-safe Uri.fromParts)
        if (repo.isFieldVisible("phones") && !contact.phones.isEmpty()) {
            body.addView(M3Views.sectionTitle(this, theme, I18n.t("phones")));
            LinearLayout card = M3Views.card(this, theme);
            for (int i = 0; i < contact.phones.size(); i++) {
                final Contact.CatValue p = contact.phones.get(i);
                final String clean = cleanDialablePhone(p.val);
                String catDisp = ReferenceData.localizeLabel(p.cat);
                card.addView(buildDetailActionRow(catDisp, p.val, R.drawable.ic_call, I18n.t("call"), new View.OnClickListener() {
                    @Override public void onClick(View v) { dialNumber(clean); }
                }));
                if (i < contact.phones.size() - 1) card.addView(M3Views.divider(this, theme));
            }
            body.addView(card);
        }

        // Messengers
        if (repo.isFieldVisible("messengers") && !contact.messengers.isEmpty()) {
            body.addView(M3Views.sectionTitle(this, theme, I18n.t("messengers")));
            LinearLayout card = M3Views.card(this, theme);
            for (int i = 0; i < contact.messengers.size(); i++) {
                final Contact.CatValue m = contact.messengers.get(i);
                final String catDisp = ReferenceData.localizeLabel(m.cat);
                final String url = buildDeepLink(m.cat, m.val);
                final String fallbackUrl = buildWebFallbackLink(m.cat, m.val);
                card.addView(buildDetailActionRow(catDisp, m.val, R.drawable.ic_sms, I18n.t("open_in") + " " + catDisp, new View.OnClickListener() {
                    @Override public void onClick(View v) { openUriWithFallback(url, fallbackUrl, catDisp); }
                }));
                if (i < contact.messengers.size() - 1) card.addView(M3Views.divider(this, theme));
            }
            body.addView(card);
        }

        // Emails
        if (repo.isFieldVisible("emails") && !contact.emails.isEmpty()) {
            body.addView(M3Views.sectionTitle(this, theme, I18n.t("emails")));
            LinearLayout card = M3Views.card(this, theme);
            for (int i = 0; i < contact.emails.size(); i++) {
                final Contact.EmailItem e = contact.emails.get(i);
                String label = ReferenceData.localizeLabel(e.emailType) + " • " + ReferenceData.localizeLabel(e.cat);
                card.addView(buildDetailActionRow(label, e.val, R.drawable.ic_mail, I18n.t("open_in") + " Email", new View.OnClickListener() {
                    @Override public void onClick(View v) { openEmail(e.val); }
                }));
                if (i < contact.emails.size() - 1) card.addView(M3Views.divider(this, theme));
            }
            body.addView(card);
        }

        // Socials
        if (repo.isFieldVisible("socials") && !contact.socials.isEmpty()) {
            body.addView(M3Views.sectionTitle(this, theme, I18n.t("socials")));
            LinearLayout card = M3Views.card(this, theme);
            for (int i = 0; i < contact.socials.size(); i++) {
                final Contact.CatValue s = contact.socials.get(i);
                final String catDisp = ReferenceData.localizeLabel(s.cat);
                final String url = buildDeepLink(s.cat, s.val);
                final String fallbackUrl = buildWebFallbackLink(s.cat, s.val);
                card.addView(buildDetailActionRow(catDisp, s.val, R.drawable.ic_public, I18n.t("open_in") + " " + catDisp, new View.OnClickListener() {
                    @Override public void onClick(View v) { openUriWithFallback(url, fallbackUrl, catDisp); }
                }));
                if (i < contact.socials.size() - 1) card.addView(M3Views.divider(this, theme));
            }
            body.addView(card);
        }

        // Work, Websites, Finance & Custom Ringtone
        boolean hasWork = (repo.isFieldVisible("organization") && (!contact.organizations.isEmpty() || !contact.jobs.isEmpty()))
                || (repo.isFieldVisible("website") && !contact.websites.isEmpty())
                || !contact.banks.isEmpty() || !contact.paymentSystems.isEmpty()
                || !contact.bankCards.isEmpty() || !contact.sbpNumbers.isEmpty()
                || (repo.isFieldVisible("dob") && !contact.dob.isEmpty())
                || !contact.customRingtoneTitle.isEmpty() || !contact.customRingtoneUri.isEmpty();

        if (hasWork) {
            body.addView(M3Views.sectionTitle(this, theme, I18n.t("sec_work_finance")));
            LinearLayout card = M3Views.card(this, theme);
            boolean needDiv = false;
            if (repo.isFieldVisible("organization")) {
                for (String o : contact.organizations) {
                    if (needDiv) card.addView(M3Views.divider(this, theme));
                    card.addView(buildKeyValueRow(I18n.t("organizations"), o));
                    needDiv = true;
                }
                for (Contact.TypedValue j : contact.jobs) {
                    if (needDiv) card.addView(M3Views.divider(this, theme));
                    card.addView(buildKeyValueRow(I18n.t("jobs") + " (" + ReferenceData.localizeLabel(j.type) + ")", j.val));
                    needDiv = true;
                }
            }
            if (repo.isFieldVisible("website")) {
                for (final Contact.TypedValue w : contact.websites) {
                    if (needDiv) card.addView(M3Views.divider(this, theme));
                    final String u = ensureHttpUrl(w.val);
                    card.addView(buildDetailActionRow(I18n.t("websites") + " (" + ReferenceData.localizeLabel(w.type) + ")", w.val, R.drawable.ic_public, I18n.t("open_in"),
                            new View.OnClickListener() {
                                @Override public void onClick(View v) { openUriWithFallback(u, null, "Browser"); }
                            }));
                    needDiv = true;
                }
            }
            for (Contact.TypedValue b : contact.banks) {
                if (needDiv) card.addView(M3Views.divider(this, theme));
                card.addView(buildKeyValueRow(I18n.t("banks") + " (" + ReferenceData.localizeLabel(b.type) + ")", b.val));
                needDiv = true;
            }
            for (Contact.TypedValue ps : contact.paymentSystems) {
                if (needDiv) card.addView(M3Views.divider(this, theme));
                card.addView(buildKeyValueRow(I18n.t("payment_systems") + " (" + ReferenceData.localizeLabel(ps.type) + ")", ps.val));
                needDiv = true;
            }
            for (Contact.TypedValue cd : contact.bankCards) {
                if (needDiv) card.addView(M3Views.divider(this, theme));
                if (contact.isBankCardsPinProtected() && !bankCardsUnlocked) {
                    card.addView(buildLockedBankCardRow(I18n.t("bank_cards") + " (" + ReferenceData.localizeLabel(cd.type) + ")",
                            Contact.maskCardNumber(cd.val)));
                } else {
                    card.addView(buildKeyValueRow(I18n.t("bank_cards") + " (" + ReferenceData.localizeLabel(cd.type) + ")", cd.val));
                }
                needDiv = true;
            }
            for (Contact.SbpItem sbp : contact.sbpNumbers) {
                if (needDiv) card.addView(M3Views.divider(this, theme));
                card.addView(buildKeyValueRow(I18n.t("sbp_numbers") + " (" + ReferenceData.localizeLabel(sbp.type) + " • " + sbp.bank + ")", sbp.val));
                needDiv = true;
            }
            if (repo.isFieldVisible("dob") && !contact.dob.isEmpty()) {
                if (needDiv) card.addView(M3Views.divider(this, theme));
                card.addView(buildKeyValueRow(I18n.t("dob"), contact.dob));
                needDiv = true;
            }
            if (!contact.customRingtoneTitle.isEmpty() || !contact.customRingtoneUri.isEmpty()) {
                if (needDiv) card.addView(M3Views.divider(this, theme));
                String rt = !contact.customRingtoneTitle.isEmpty()
                        ? contact.customRingtoneTitle
                        : SystemContactsManager.resolveRingtoneTitle(this, contact.customRingtoneUri);
                card.addView(buildKeyValueRow(I18n.t("custom_ringtone"), rt));
            }
            body.addView(card);
        }

        // Important Dates & Anniversaries
        if (!contact.events.isEmpty()) {
            body.addView(M3Views.sectionTitle(this, theme, I18n.t("events_dates")));
            LinearLayout card = M3Views.card(this, theme);
            for (int i = 0; i < contact.events.size(); i++) {
                Contact.TypedValue ev = contact.events.get(i);
                card.addView(buildKeyValueRow(ReferenceData.localizeLabel(ev.type), ev.val));
                if (i < contact.events.size() - 1) card.addView(M3Views.divider(this, theme));
            }
            body.addView(card);
        }

        // Related People (only link active, non-trashed contacts)
        if (!contact.relations.isEmpty()) {
            body.addView(M3Views.sectionTitle(this, theme, I18n.t("related_people")));
            LinearLayout card = M3Views.card(this, theme);
            for (int i = 0; i < contact.relations.size(); i++) {
                final Contact.RelatedPerson rel = contact.relations.get(i);
                final Contact linked = !rel.targetId.isEmpty() ? repo.findActiveById(rel.targetId) : null;
                boolean canLink = linked != null && (!linked.isPrivate || repo.isPrivateVaultAccessible());
                String disp = canLink ? repo.getFullName(linked, false) : rel.targetName;
                if (disp.isEmpty() && linked != null) disp = I18n.t("filter_private");
                String relLabel = ReferenceData.localizeLabel(rel.type);
                if (canLink) {
                    card.addView(buildDetailActionRow(relLabel, disp, R.drawable.ic_link, I18n.t("open_in"), new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            Intent intent = new Intent(ContactDetailActivity.this, ContactDetailActivity.class);
                            intent.putExtra("contact_id", linked.id);
                            startActivity(intent);
                        }
                    }));
                } else {
                    card.addView(buildKeyValueRow(relLabel, disp));
                }
                if (i < contact.relations.size() - 1) card.addView(M3Views.divider(this, theme));
            }
            body.addView(card);
        }

        // Groups (multi-row wrapped layout)
        if (repo.isFieldVisible("groups") && !contact.groups.isEmpty()) {
            body.addView(M3Views.sectionTitle(this, theme, I18n.t("groups")));
            LinearLayout card = M3Views.card(this, theme);
            LinearLayout rowsBox = new LinearLayout(this);
            rowsBox.setOrientation(LinearLayout.VERTICAL);
            rowsBox.setPadding(M3Views.dp(this, 14), M3Views.dp(this, 12), M3Views.dp(this, 14), M3Views.dp(this, 6));

            LinearLayout curRow = null;
            int rowCharBudget = 0;
            for (final String g : contact.groups) {
                String gDisp = ReferenceData.localizeLabel(g);
                int est = gDisp.length() + 4;
                if (curRow == null || (rowCharBudget + est > 30 && curRow.getChildCount() > 0)) {
                    curRow = new LinearLayout(this);
                    curRow.setOrientation(LinearLayout.HORIZONTAL);
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rlp.bottomMargin = M3Views.dp(this, 6);
                    curRow.setLayoutParams(rlp);
                    rowsBox.addView(curRow);
                    rowCharBudget = 0;
                }
                TextView ch = M3Views.chip(this, theme, gDisp, true);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.setMarginEnd(M3Views.dp(this, 8));
                ch.setLayoutParams(lp);
                ch.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        Intent gi = new Intent(ContactDetailActivity.this, GroupDetailActivity.class);
                        gi.putExtra("group_name", g);
                        startActivity(gi);
                    }
                });
                curRow.addView(ch);
                rowCharBudget += est;
            }
            card.addView(rowsBox);
            body.addView(card);
        }

        // Addresses (only show Open on Map button if mapQuery is non-empty!)
        if (repo.isFieldVisible("address") && !contact.addresses.isEmpty()) {
            for (final Contact.AddressItem ao : contact.addresses) {
                StringBuilder sb = new StringBuilder();
                appendLine(sb, I18n.t("country"), ao.country);
                appendLine(sb, I18n.t("district"), ao.district);
                appendLine(sb, I18n.t("region"), ao.region);
                appendLine(sb, I18n.t("city"), ao.city);
                appendLine(sb, I18n.t("village"), ao.village);
                appendLine(sb, I18n.t("street"), ao.street);
                appendLine(sb, I18n.t("house"), ao.house);
                appendLine(sb, I18n.t("entrance"), ao.entrance);
                appendLine(sb, I18n.t("floor"), ao.floor);
                appendLine(sb, I18n.t("apt"), ao.apt);
                appendLine(sb, I18n.t("zip"), ao.zip);
                appendLine(sb, I18n.t("pobox"), ao.pobox);
                if (sb.length() > 0) {
                    String addrTypeDisp = ReferenceData.localizeLabel(ao.type);
                    body.addView(M3Views.sectionTitle(this, theme, I18n.t("addresses") + " (" + addrTypeDisp + ")"));
                    LinearLayout card = M3Views.card(this, theme);
                    final String mapQuery = ao.toMapQuery();
                    if (!mapQuery.isEmpty()) {
                        card.addView(buildDetailActionRow(addrTypeDisp, sb.toString().trim(), R.drawable.ic_map, I18n.t("open_on_map"),
                                new View.OnClickListener() {
                                    @Override public void onClick(View v) {
                                        openMapQuery(mapQuery);
                                    }
                                }));
                    } else {
                        card.addView(buildKeyValueRow(addrTypeDisp, sb.toString().trim()));
                    }
                    body.addView(card);
                }
            }
        }

        // Notes
        if (repo.isFieldVisible("notes") && !contact.notes.isEmpty()) {
            body.addView(M3Views.sectionTitle(this, theme, I18n.t("notes")));
            LinearLayout card = M3Views.card(this, theme);
            card.addView(buildKeyValueRow(I18n.t("notes"), contact.notes));
            body.addView(card);
        }

        // Call History (loaded asynchronously off UI thread)
        if (!contact.phones.isEmpty() && !contact.isMeCard) {
            body.addView(M3Views.sectionTitle(this, theme, I18n.t("call_history")));
            final LinearLayout logCard = M3Views.card(this, theme);
            if (!SystemContactsManager.hasCallLogPermission(this)) {
                LinearLayout box = new LinearLayout(this);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setPadding(M3Views.dp(this, 16), M3Views.dp(this, 14), M3Views.dp(this, 16), M3Views.dp(this, 14));
                LinearLayout btn = M3Views.tonalIconButton(this, theme, R.drawable.ic_history, I18n.t("grant_call_log"));
                btn.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                btn.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        SystemContactsManager.requestCallLogPermission(ContactDetailActivity.this);
                    }
                });
                box.addView(btn);
                logCard.addView(box);
            } else {
                final TextView loadingTv = new TextView(this);
                loadingTv.setText(I18n.t("please_wait"));
                loadingTv.setTextColor(theme.onSurfaceVariant);
                loadingTv.setPadding(M3Views.dp(this, 16), M3Views.dp(this, 14), M3Views.dp(this, 16), M3Views.dp(this, 14));
                logCard.addView(loadingTv);
                loadCallHistoryAsync(logCard, new ArrayList<>(contact.phones));
            }
            body.addView(logCard);
        }

        // Move to Trash / Delete button
        LinearLayout delBottom = M3Views.dangerTonalIconButton(this, theme, R.drawable.ic_delete,
                contact.isMeCard ? I18n.t("delete") : I18n.t("move_to_trash"));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = M3Views.dp(this, 18);
        delBottom.setLayoutParams(dlp);
        delBottom.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { confirmDelete(); }
        });
        body.addView(delBottom);

        body.addView(M3Views.buildLegalFooter(this, theme));
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    private void loadCallHistoryAsync(final LinearLayout logCard, final List<Contact.CatValue> phonesSnapshot) {
        final int gen = ++callLogLoadGeneration;
        final Context appCtx = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<SystemContactsManager.CallRecord> logs = SystemContactsManager.queryCallHistory(appCtx, phonesSnapshot);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed() || gen != callLogLoadGeneration) return;
                        logCard.removeAllViews();
                        if (logs.isEmpty()) {
                            TextView empty = new TextView(ContactDetailActivity.this);
                            empty.setText(I18n.t("no_call_history"));
                            empty.setTextColor(theme.onSurfaceVariant);
                            empty.setPadding(M3Views.dp(ContactDetailActivity.this, 16), M3Views.dp(ContactDetailActivity.this, 14),
                                    M3Views.dp(ContactDetailActivity.this, 16), M3Views.dp(ContactDetailActivity.this, 14));
                            logCard.addView(empty);
                        } else {
                            SimpleDateFormat sdf = new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault());
                            String secUnit = I18n.t("unit_sec_short");
                            for (int i = 0; i < logs.size(); i++) {
                                SystemContactsManager.CallRecord r = logs.get(i);
                                boolean isMissed = r.type == CallLog.Calls.MISSED_TYPE;
                                int iconRes = r.type == CallLog.Calls.OUTGOING_TYPE
                                        ? R.drawable.ic_call_made
                                        : (isMissed ? R.drawable.ic_call_missed : R.drawable.ic_call_received);
                                int iconTint = isMissed ? theme.error : theme.primary;
                                String line = r.number + "  (" + r.durationSec + " " + secUnit + ")";
                                logCard.addView(buildCallLogRow(iconRes, iconTint, sdf.format(new Date(r.dateMs)), line,
                                        isMissed ? theme.error : theme.onSurface));
                                if (i < logs.size() - 1) logCard.addView(M3Views.divider(ContactDetailActivity.this, theme));
                            }
                        }
                    }
                });
            }
        }).start();
    }

    private View buildCallLogRow(int iconRes, int iconTint, String sub, String main, int mainColor) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(M3Views.dp(this, 16), M3Views.dp(this, 10), M3Views.dp(this, 16), M3Views.dp(this, 10));

        ImageView iv = M3Views.icon(this, iconRes, iconTint, 20);
        ((LinearLayout.LayoutParams) iv.getLayoutParams()).setMarginEnd(M3Views.dp(this, 12));
        row.addView(iv);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView sTv = new TextView(this);
        sTv.setText(sub);
        sTv.setTextColor(theme.onSurfaceVariant);
        sTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 12));
        col.addView(sTv);

        TextView mTv = new TextView(this);
        mTv.setText(main);
        mTv.setTextColor(mainColor);
        mTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 15));
        col.addView(mTv);

        row.addView(col);
        return row;
    }

    private View buildKeyValueRow(final String label, final String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPaddingRelative(M3Views.dp(this, 16), M3Views.dp(this, 12), M3Views.dp(this, 10), M3Views.dp(this, 12));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView lTv = new TextView(this);
        lTv.setText(label);
        lTv.setTextColor(theme.onSurfaceVariant);
        lTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 12));
        col.addView(lTv);

        TextView vTv = new TextView(this);
        vTv.setText(value);
        vTv.setTextColor(theme.onSurface);
        vTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 16));
        vTv.setPadding(0, M3Views.dp(this, 3), 0, 0);
        vTv.setTextIsSelectable(true);
        col.addView(vTv);
        row.addView(col);

        ImageView copyBtn = M3Views.iconButton(this, R.drawable.ic_copy, theme.onSurfaceVariant,
                M3Theme.withAlpha(theme.primary, 35), 18, 38);
        copyBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                M3Views.copyToClipboard(ContactDetailActivity.this, label, value);
            }
        });
        row.addView(copyBtn);
        return row;
    }

    private View buildDetailActionRow(final String label, final String value, int iconRes, String actionText, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPaddingRelative(M3Views.dp(this, 16), M3Views.dp(this, 12), M3Views.dp(this, 12), M3Views.dp(this, 12));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView lTv = new TextView(this);
        lTv.setText(label);
        lTv.setTextColor(theme.onSurfaceVariant);
        lTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 12));
        col.addView(lTv);

        TextView vTv = new TextView(this);
        vTv.setText(value);
        vTv.setTextColor(theme.onSurface);
        vTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 16));
        vTv.setPadding(0, M3Views.dp(this, 3), 0, M3Views.dp(this, 8));
        vTv.setTextIsSelectable(true);
        col.addView(vTv);
        top.addView(col);

        ImageView copyBtn = M3Views.iconButton(this, R.drawable.ic_copy, theme.onSurfaceVariant,
                M3Theme.withAlpha(theme.primary, 35), 18, 38);
        copyBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                M3Views.copyToClipboard(ContactDetailActivity.this, label, value);
            }
        });
        top.addView(copyBtn);
        row.addView(top);

        LinearLayout btn = M3Views.tonalIconButton(this, theme, iconRes, actionText);
        btn.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        btn.setOnClickListener(click);
        row.addView(btn);
        return row;
    }

    private void pinShortcutToHomeScreen() {
        String name = repo.getFullName(contact, false);
        Intent target = null;
        if (!contact.phones.isEmpty()) {
            String clean = cleanDialablePhone(contact.phones.get(0).val);
            if (!clean.isEmpty()) {
                target = new Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", clean, null));
            }
        }
        if (target == null) {
            target = new Intent(this, ContactDetailActivity.class);
            target.setAction(Intent.ACTION_VIEW);
            target.putExtra("contact_id", contact.id);
        }

        if (Build.VERSION.SDK_INT >= 26) {
            ShortcutManager sm = getSystemService(ShortcutManager.class);
            if (sm != null && sm.isRequestPinShortcutSupported()) {
                ShortcutInfo info = new ShortcutInfo.Builder(this, "contact_" + contact.id)
                        .setShortLabel(name)
                        .setLongLabel(name)
                        .setIcon(Icon.createWithResource(this, R.mipmap.ic_launcher))
                        .setIntent(target)
                        .build();
                sm.requestPinShortcut(info, null);
                Toast.makeText(this, I18n.t("shortcut_pinned"), Toast.LENGTH_SHORT).show();
                return;
            }
        }
        Intent addIntent = new Intent("com.android.launcher.action.INSTALL_SHORTCUT");
        addIntent.putExtra(Intent.EXTRA_SHORTCUT_INTENT, target);
        addIntent.putExtra(Intent.EXTRA_SHORTCUT_NAME, name);
        addIntent.putExtra(Intent.EXTRA_SHORTCUT_ICON_RESOURCE,
                Intent.ShortcutIconResource.fromContext(this, R.mipmap.ic_launcher));
        sendBroadcast(addIntent);
        Toast.makeText(this, I18n.t("shortcut_pinned"), Toast.LENGTH_SHORT).show();
    }

    private void openMapQuery(String query) {
        if (query == null || query.trim().isEmpty()) return;
        String encoded = Uri.encode(query.trim());
        try {
            Intent mapIntent = new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + encoded));
            startActivity(mapIntent);
        } catch (Exception e) {
            openUriWithFallback("https://www.openstreetmap.org/search?query=" + encoded, null, "Map");
        }
    }

    private void appendLine(StringBuilder sb, String label, String val) {
        if (val != null && !val.trim().isEmpty()) {
            sb.append(label).append(": ").append(val.trim()).append("\n");
        }
    }

    public static String ensureHttpUrl(String raw) {
        String val = raw != null ? raw.trim() : "";
        if (val.isEmpty()) return "https://";
        if (val.matches("(?i)^https?://.+")) {
            return val;
        }
        return "https://" + val;
    }

    private String buildDeepLink(String cat, String rawVal) {
        String val = rawVal != null ? rawVal.trim() : "";
        if (val.matches("(?i)^https?://.+")) return val;
        String digits = val.replaceAll("\\D", "");
        String cleanNick = val.replaceFirst("^@", "");
        String low = cat != null ? cat.toLowerCase(Locale.ROOT) : "";
        if (low.contains("whatsapp")) return digits.isEmpty() ? "whatsapp://app" : "whatsapp://send?phone=" + digits;
        if (low.contains("viber")) return digits.isEmpty() ? "viber://pa" : "viber://chat?number=%2B" + digits;
        if (low.contains("telegram")) return digits.length() >= 7 ? "tg://resolve?phone=" + digits : "tg://resolve?domain=" + cleanNick;
        if (low.contains("signal")) return "sgnl://signal.me/#p/" + val.replaceAll("[^\\d+]", "");
        if (low.contains("discord")) return "discord://";
        if (low.contains("vk")) return "https://vk.com/" + cleanNick;
        if (low.contains("одноклассники")) return "https://ok.ru/" + cleanNick;
        if (low.contains("instagram")) return "instagram://user?username=" + cleanNick;
        return ensureHttpUrl(val);
    }

    private String buildWebFallbackLink(String cat, String rawVal) {
        String val = rawVal != null ? rawVal.trim() : "";
        if (val.matches("(?i)^https?://.+")) return val;
        String digits = val.replaceAll("\\D", "");
        String cleanNick = val.replaceFirst("^@", "");
        String low = cat != null ? cat.toLowerCase(Locale.ROOT) : "";
        if (low.contains("whatsapp") && !digits.isEmpty()) return "https://wa.me/" + digits;
        if (low.contains("telegram") && !cleanNick.isEmpty() && digits.length() < 7) return "https://t.me/" + cleanNick;
        if (low.contains("instagram") && !cleanNick.isEmpty()) return "https://instagram.com/" + cleanNick;
        return null;
    }

    private void dialNumber(String cleanNum) {
        if (cleanNum == null || cleanNum.isEmpty()) return;
        try {
            startActivity(new Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", cleanNum, null)));
        } catch (Exception e) {
            M3Views.showAlert(this, theme, I18n.t("call"), I18n.t("app_not_installed"));
        }
    }

    private void smsNumber(String cleanNum) {
        if (cleanNum == null || cleanNum.isEmpty()) return;
        try {
            startActivity(new Intent(Intent.ACTION_SENDTO, Uri.fromParts("sms", cleanNum, null)));
        } catch (Exception e) {
            M3Views.showAlert(this, theme, I18n.t("sms"), I18n.t("app_not_installed"));
        }
    }

    private void openEmail(String emailAddr) {
        String clean = emailAddr != null ? emailAddr.trim() : "";
        if (clean.isEmpty()) return;
        try {
            startActivity(new Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", clean, null)));
        } catch (Exception e) {
            M3Views.showAlert(this, theme, "Email", I18n.t("app_not_installed") + ": Email");
        }
    }

    private void openUriWithFallback(String uriStr, String fallbackUrl, String appName) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(uriStr)));
        } catch (Exception e) {
            if (fallbackUrl != null && !fallbackUrl.isEmpty()) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)));
                    return;
                } catch (Exception ignored) {}
            }
            M3Views.showAlert(this, theme, appName, I18n.t("app_not_installed") + ": " + appName);
        }
    }

    private LinearLayout buildLockedBankCardRow(String label, String maskedVal) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(M3Views.dp(this, 16), M3Views.dp(this, 12), M3Views.dp(this, 16), M3Views.dp(this, 12));
        row.setBackground(M3Views.rippleBg(this, 0x00000000, M3Theme.withAlpha(theme.primary, 30), 12));

        ImageView lockIv = M3Views.icon(this, R.drawable.ic_lock, theme.primary, 20);
        ((LinearLayout.LayoutParams) lockIv.getLayoutParams()).setMarginEnd(M3Views.dp(this, 12));
        row.addView(lockIv);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView lTv = new TextView(this);
        lTv.setText(label);
        lTv.setTextColor(theme.onSurfaceVariant);
        lTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 12));
        col.addView(lTv);

        TextView vTv = new TextView(this);
        vTv.setText(maskedVal);
        vTv.setTextColor(theme.onSurface);
        vTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 15.5f));
        vTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        col.addView(vTv);

        TextView hintTv = new TextView(this);
        hintTv.setText(I18n.t("card_pin_tap_to_reveal"));
        hintTv.setTextColor(theme.primary);
        hintTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 12));
        col.addView(hintTv);

        row.addView(col);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showUnlockBankCardsDialog(); }
        });
        return row;
    }

    private void showUnlockBankCardsDialog() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(M3Views.roundedBg(this, theme.surfaceContainerHigh, 28));
        root.setPadding(M3Views.dp(this, 22), M3Views.dp(this, 20), M3Views.dp(this, 22), M3Views.dp(this, 16));

        TextView title = new TextView(this);
        title.setText(I18n.t("card_pin_set_title"));
        title.setTextColor(theme.onSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 19));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPadding(0, 0, 0, M3Views.dp(this, 12));
        root.addView(title);

        final EditText pinEt = M3Views.outlinedInput(this, theme, I18n.t("card_pin_enter_hint"));
        pinEt.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        root.addView(pinEt);

        final AlertDialog dlg = M3Views.createM3Dialog(this, root, false);
        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.END);
        actions.setPadding(0, M3Views.dp(this, 14), 0, 0);

        TextView cancel = M3Views.tonalButton(this, theme, I18n.t("cancel"));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMarginEnd(M3Views.dp(this, 8));
        cancel.setLayoutParams(clp);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); }
        });
        actions.addView(cancel);

        TextView ok = M3Views.filledButton(this, theme, I18n.t("unlock"));
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String entered = pinEt.getText().toString().trim();
                if (contact != null && contact.bankCardsPinHash.equals(CryptoBackup.sha256(entered))) {
                    bankCardsUnlocked = true;
                    dlg.dismiss();
                    buildUi();
                } else {
                    Toast.makeText(ContactDetailActivity.this, I18n.t("card_pin_wrong"), Toast.LENGTH_SHORT).show();
                }
            }
        });
        actions.addView(ok);
        root.addView(actions);
        dlg.show();
    }

    private void confirmDelete() {
        if (org.busya.contacts.data.ParentalControlManager.isDeleteProtected(this, contact.id)) {
            M3Views.showAlert(this, theme, I18n.t("pc_title"), I18n.t("pc_delete_blocked_msg"));
            return;
        }
        M3Views.showConfirm(this, theme,
                contact.isMeCard ? I18n.t("delete") : I18n.t("move_to_trash"),
                contact.isMeCard ? I18n.t("delete_profile_confirm") : I18n.t("delete_contact_confirm"),
                new Runnable() {
                    @Override
                    public void run() {
                        repo.moveToTrash(contact.id);
                        finish();
                    }
                });
    }
}
