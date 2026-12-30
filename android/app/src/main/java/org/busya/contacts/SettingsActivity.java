package org.busya.contacts;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.busya.contacts.data.BirthdayReminderReceiver;
import org.busya.contacts.data.ContactRepository;
import org.busya.contacts.data.CryptoBackup;
import org.busya.contacts.data.SystemContactsManager;
import org.busya.contacts.i18n.I18n;
import org.busya.contacts.model.Contact;
import org.busya.contacts.ui.M3Theme;
import org.busya.contacts.ui.M3Views;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public class SettingsActivity extends Activity {
    private static final int REQ_IMPORT_VCF = 2001;
    private static final int REQ_EXPORT_VCF = 2002;
    private static final int REQ_IMPORT_JSON = 2003;
    private static final int REQ_EXPORT_JSON = 2004;
    private static final int REQ_EXPORT_ENC = 2005;
    private static final int REQ_IMPORT_ENC = 2006;

    private ContactRepository repo;
    private M3Theme theme;
    private String pendingEncPassword = "";
    private boolean skipNextResumeBuild = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            pendingEncPassword = savedInstanceState.getString("pending_enc_pwd", "");
        }
        I18n.init(this);
        repo = ContactRepository.get(this);
        skipNextResumeBuild = true;
        buildUi();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("pending_enc_pwd", pendingEncPassword);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (skipNextResumeBuild) {
            skipNextResumeBuild = false;
            return;
        }
        buildUi();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == SystemContactsManager.REQ_CONTACTS_PERMISSIONS) {
            boolean granted = false;
            for (int r : grantResults) {
                if (r == PackageManager.PERMISSION_GRANTED) { granted = true; break; }
            }
            if (granted) {
                syncSystemContacts();
            } else {
                buildUi();
                Toast.makeText(this, I18n.t("perm_denied"), Toast.LENGTH_SHORT).show();
            }
        }
    }

    @Override
    protected void onActivityResult(final int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();

        if (requestCode == REQ_IMPORT_ENC) {
            promptPasswordDialog(I18n.t("import_encrypted"), new OnPasswordEntered() {
                @Override public void onPassword(final String pwd) {
                    runBackgroundBackupTask(I18n.t("import_encrypted"), new BackupTask() {
                        @Override
                        public String execute() throws Exception {
                            String payload = readFromUri(uri);
                            String plainJson = CryptoBackup.decrypt(payload, pwd);
                            int count = repo.importFromJsonString(plainJson);
                            return I18n.t("imported_ok") + ": " + count;
                        }
                    }, true);
                }
            });
            return;
        }

        final String pwdSnapshot = pendingEncPassword;
        pendingEncPassword = "";
        String taskTitle = I18n.t("data_management");
        if (requestCode == REQ_EXPORT_VCF) taskTitle = I18n.t("export_vcf");
        else if (requestCode == REQ_EXPORT_JSON) taskTitle = I18n.t("export_json");
        else if (requestCode == REQ_IMPORT_VCF) taskTitle = I18n.t("import_vcf");
        else if (requestCode == REQ_IMPORT_JSON) taskTitle = I18n.t("import_json");
        else if (requestCode == REQ_EXPORT_ENC) taskTitle = I18n.t("export_encrypted");

        final String dialogTitle = taskTitle;
        runBackgroundBackupTask(dialogTitle, new BackupTask() {
            @Override
            public String execute() throws Exception {
                if (requestCode == REQ_EXPORT_VCF) {
                    writeToUri(uri, repo.exportToVcfString());
                    return null;
                } else if (requestCode == REQ_EXPORT_JSON) {
                    writeToUri(uri, repo.exportToJsonString());
                    return null;
                } else if (requestCode == REQ_IMPORT_VCF) {
                    int count = repo.importFromVcfString(readFromUri(uri));
                    return I18n.t("imported_ok") + ": " + count;
                } else if (requestCode == REQ_IMPORT_JSON) {
                    int count = repo.importFromJsonString(readFromUri(uri));
                    return I18n.t("imported_ok") + ": " + count;
                } else if (requestCode == REQ_EXPORT_ENC) {
                    String encrypted = CryptoBackup.encrypt(repo.exportToJsonString(), pwdSnapshot);
                    writeToUri(uri, encrypted);
                    return null;
                }
                return null;
            }
        }, false);
    }

    private interface BackupTask {
        String execute() throws Exception;
    }

    private void runBackgroundBackupTask(final String title, final BackupTask task, final boolean wrongPwdOnFail) {
        final AlertDialog progress = M3Views.showProgressDialog(this, theme, title);
        new Thread(new Runnable() {
            @Override
            public void run() {
                String resultMsg = null;
                Exception error = null;
                try {
                    resultMsg = task.execute();
                } catch (Exception e) {
                    error = e;
                }
                final String finalMsg = resultMsg;
                final Exception finalErr = error;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            if (progress.isShowing()) progress.dismiss();
                        } catch (Exception ignored) {}
                        if (isFinishing() || isDestroyed()) return;
                        buildUi();
                        if (finalErr != null) {
                            String errText = wrongPwdOnFail
                                    ? I18n.t("wrong_password")
                                    : (finalErr.getMessage() != null ? finalErr.getMessage() : "Error");
                            M3Views.showAlert(SettingsActivity.this, theme, title, errText);
                        } else if (finalMsg != null) {
                            M3Views.showAlert(SettingsActivity.this, theme, title, finalMsg);
                        } else {
                            Toast.makeText(SettingsActivity.this, I18n.t("exported_ok"), Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        }).start();
    }

    private interface OnPasswordEntered {
        void onPassword(String pwd);
    }

    private void buildUi() {
        theme = M3Theme.of(this);
        I18n.applyLayoutDirection(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        M3Theme.applyWindowChrome(this, theme, root);

        // Top App Bar
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPaddingRelative(M3Views.dp(this, 8), M3Views.dp(this, 8), M3Views.dp(this, 16), M3Views.dp(this, 8));

        ImageView back = M3Views.iconButton(this, R.drawable.ic_arrow_back, theme.onSurface,
                M3Theme.withAlpha(theme.primary, 40), 24, 44);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        topBar.addView(back);

        TextView title = new TextView(this);
        title.setText(I18n.t("settings"));
        title.setTextColor(theme.onSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 21));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPaddingRelative(M3Views.dp(this, 8), 0, 0, 0);
        topBar.addView(title);
        root.addView(topBar);

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(M3Views.dp(this, 16), M3Views.dp(this, 4), M3Views.dp(this, 16), M3Views.dp(this, 28));

        // 1. ANDROID SYSTEM CONTACTS INTEGRATION
        body.addView(M3Views.sectionTitle(this, theme, I18n.t("system_contacts")));
        LinearLayout sysCard = M3Views.card(this, theme);
        boolean hasPerm = SystemContactsManager.hasAllContactsPermissions(this);

        LinearLayout permRow = new LinearLayout(this);
        permRow.setOrientation(LinearLayout.VERTICAL);
        permRow.setPadding(M3Views.dp(this, 16), M3Views.dp(this, 14), M3Views.dp(this, 16), M3Views.dp(this, 14));

        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        ImageView stIv = M3Views.icon(this,
                hasPerm ? R.drawable.ic_check_circle : R.drawable.ic_lock,
                hasPerm ? theme.primary : theme.error, 20);
        ((LinearLayout.LayoutParams) stIv.getLayoutParams()).setMarginEnd(M3Views.dp(this, 8));
        statusRow.addView(stIv);

        TextView statusTv = new TextView(this);
        statusTv.setText(hasPerm ? I18n.t("perm_granted") : I18n.t("perm_denied"));
        statusTv.setTextColor(hasPerm ? theme.primary : theme.error);
        statusTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 15));
        statusTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        statusRow.addView(statusTv);
        permRow.addView(statusRow);

        LinearLayout permBtns = new LinearLayout(this);
        permBtns.setOrientation(LinearLayout.HORIZONTAL);
        permBtns.setPadding(0, M3Views.dp(this, 10), 0, 0);

        if (!hasPerm) {
            TextView grant = M3Views.filledButton(this, theme, I18n.t("grant_permission"));
            grant.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { SystemContactsManager.requestContactsPermissions(SettingsActivity.this); }
            });
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            glp.setMarginEnd(M3Views.dp(this, 8));
            grant.setLayoutParams(glp);
            permBtns.addView(grant);

            TextView appSet = M3Views.tonalButton(this, theme, I18n.t("open_app_settings"));
            appSet.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { SystemContactsManager.openAppSettings(SettingsActivity.this); }
            });
            permBtns.addView(appSet);
        } else {
            LinearLayout syncBtn = M3Views.filledIconButton(this, theme, R.drawable.ic_sync, I18n.t("sync_now"));
            syncBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { syncSystemContacts(); }
            });
            permBtns.addView(syncBtn);
        }
        permRow.addView(permBtns);
        sysCard.addView(permRow);

        sysCard.addView(M3Views.divider(this, theme));
        sysCard.addView(buildSwitchRow(I18n.t("auto_sync"), repo.isAutoSyncSystem(), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                repo.setAutoSyncSystem(isChecked);
            }
        }));
        sysCard.addView(M3Views.divider(this, theme));
        sysCard.addView(buildIconValueRow(R.drawable.ic_cloud, theme.primary,
                I18n.t("cloud_sync_title"),
                org.busya.contacts.data.CloudSyncManager.getBriefStatus(this, repo, I18n.t("cloud_sync_optional_short")),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        startActivity(new Intent(SettingsActivity.this, CloudSyncActivity.class));
                    }
                }));
        body.addView(sysCard);

        // 2. PRIVACY, VAULT PIN, TRASH & EVENTS HUB
        body.addView(M3Views.sectionTitle(this, theme, I18n.t("private_vault")));
        LinearLayout secCard = M3Views.card(this, theme);

        secCard.addView(buildIconValueRow(R.drawable.ic_badge, theme.primary, I18n.t("my_profile"),
                repo.getMeContact() != null ? repo.getFullName(repo.getMeContact(), true) : I18n.t("setup_my_profile"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        Contact me = repo.getMeContact();
                        if (me != null) {
                            Intent i = new Intent(SettingsActivity.this, ContactDetailActivity.class);
                            i.putExtra("contact_id", me.id);
                            startActivity(i);
                        } else {
                            Intent i = new Intent(SettingsActivity.this, ContactEditorActivity.class);
                            i.putExtra("is_me_card", true);
                            i.putExtra("internal_token", repo.getInternalNavToken());
                            startActivity(i);
                        }
                    }
                }));
        secCard.addView(M3Views.divider(this, theme));

        secCard.addView(buildIconActionRow(R.drawable.ic_shield, I18n.t("set_pin"), theme.primary, new View.OnClickListener() {
            @Override public void onClick(View v) { showSetPinDialog(); }
        }));
        if (repo.hasPin()) {
            secCard.addView(M3Views.divider(this, theme));
            secCard.addView(buildIconActionRow(R.drawable.ic_lock, I18n.t("disable_pin"), theme.error, new View.OnClickListener() {
                @Override public void onClick(View v) { showDisablePinDialog(); }
            }));
        }
        secCard.addView(M3Views.divider(this, theme));
        secCard.addView(buildSwitchRow(I18n.t("use_system_lock"), repo.isUseSystemLock(), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean c) { repo.setUseSystemLock(c); }
        }));
        secCard.addView(M3Views.divider(this, theme));
        secCard.addView(buildIconValueRow(R.drawable.ic_shield, theme.primary, I18n.t("pc_title"),
                org.busya.contacts.data.ParentalControlManager.isEnabled(this) ? I18n.t("pc_status_on") : I18n.t("pc_status_off"),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        startActivity(new Intent(SettingsActivity.this, ParentalControlActivity.class));
                    }
                }));
        secCard.addView(M3Views.divider(this, theme));
        secCard.addView(buildIconValueRow(R.drawable.ic_cake, theme.primary, I18n.t("events_hub"), "", new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(SettingsActivity.this, EventsHubActivity.class));
            }
        }));
        secCard.addView(M3Views.divider(this, theme));
        secCard.addView(buildIconValueRow(R.drawable.ic_restore, theme.primary, I18n.t("trash"),
                String.valueOf(repo.getTrashCount()), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        startActivity(new Intent(SettingsActivity.this, TrashActivity.class));
                    }
                }));
        body.addView(secCard);

        // 3. APPEARANCE, FONT & 34 LANGUAGES
        body.addView(M3Views.sectionTitle(this, theme, I18n.t("appearance")));
        LinearLayout appCard = M3Views.card(this, theme);

        appCard.addView(buildValueRow(I18n.t("theme_mode"), themeModeLabel(M3Theme.getThemeMode(this)), new View.OnClickListener() {
            @Override public void onClick(View v) { showThemeModePicker(); }
        }));

        if (M3Theme.MODE_CUSTOM.equals(M3Theme.getThemeMode(this))) {
            appCard.addView(M3Views.divider(this, theme));
            appCard.addView(buildIconValueRow(R.drawable.ic_palette, theme.primary, I18n.t("theme_custom"),
                    M3Theme.getCustomColor(this, "accent", "#4355B9"), new View.OnClickListener() {
                        @Override public void onClick(View v) { showCustomColorsDialog(); }
                    }));
        }

        appCard.addView(M3Views.divider(this, theme));
        appCard.addView(buildValueRow(I18n.t("font_size"), fontLabel(M3Theme.getFontPreset(this)), new View.OnClickListener() {
            @Override public void onClick(View v) { showFontSizePicker(); }
        }));

        if ("custom".equals(M3Theme.getFontPreset(this))) {
            appCard.addView(M3Views.divider(this, theme));
            appCard.addView(buildCustomFontSlider());
        }

        appCard.addView(M3Views.divider(this, theme));
        appCard.addView(buildValueRow(I18n.t("language"), I18n.getCurrentLangMeta().displayLabel(), new View.OnClickListener() {
            @Override public void onClick(View v) { showLanguagePicker(); }
        }));
        body.addView(appCard);

        // 4. DISPLAY & SORTING
        body.addView(M3Views.sectionTitle(this, theme, I18n.t("display_sorting")));
        LinearLayout dispCard = M3Views.card(this, theme);

        dispCard.addView(buildChevronRow(I18n.t("visible_fields"), new View.OnClickListener() {
            @Override public void onClick(View v) { showVisibleFieldsDialog(); }
        }));
        dispCard.addView(M3Views.divider(this, theme));
        dispCard.addView(buildChevronRow(I18n.t("visible_tabs"), new View.OnClickListener() {
            @Override public void onClick(View v) { showVisibleTabsDialog(); }
        }));
        dispCard.addView(M3Views.divider(this, theme));
        dispCard.addView(buildSwitchRow(I18n.t("only_with_phones"), repo.isOnlyWithPhones(), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean c) { repo.setOnlyWithPhones(c); }
        }));
        dispCard.addView(M3Views.divider(this, theme));
        dispCard.addView(buildSwitchRow(I18n.t("last_name_first"), repo.isLastNameFirst(), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean c) { repo.setLastNameFirst(c); }
        }));
        dispCard.addView(M3Views.divider(this, theme));
        dispCard.addView(buildSwitchRow(I18n.t("middle_name_first"), repo.isMiddleNameFirst(), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean c) { repo.setMiddleNameFirst(c); }
        }));
        dispCard.addView(M3Views.divider(this, theme));
        dispCard.addView(buildSwitchRow(I18n.t("suggest_duplicates"), repo.isSuggestMergeDuplicates(), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean c) { repo.setSuggestMergeDuplicates(c); }
        }));
        dispCard.addView(M3Views.divider(this, theme));
        dispCard.addView(buildSwitchRow(I18n.t("birthday_reminders"), repo.isBirthdayRemindersEnabled(), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean c) {
                repo.setBirthdayRemindersEnabled(c);
                if (c) {
                    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 7710);
                    }
                    BirthdayReminderReceiver.scheduleDailyCheck(SettingsActivity.this);
                } else {
                    BirthdayReminderReceiver.cancelDailyCheck(SettingsActivity.this);
                }
            }
        }));
        dispCard.addView(M3Views.divider(this, theme));
        dispCard.addView(buildIconActionRow(R.drawable.ic_search, I18n.t("scan_duplicates"), theme.primary, new View.OnClickListener() {
            @Override public void onClick(View v) { scanDuplicatesNow(); }
        }));
        body.addView(dispCard);

        // 5. DATA MANAGEMENT (Encrypted AES-256 + VCF + JSON)
        body.addView(M3Views.sectionTitle(this, theme, I18n.t("data_management")));
        LinearLayout dataCard = M3Views.card(this, theme);

        dataCard.addView(buildIconActionRow(R.drawable.ic_key, I18n.t("export_encrypted"), theme.primary, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (repo.getActiveContacts(repo.isPrivateVaultAccessible()).isEmpty() && repo.getMeContact() == null) {
                    M3Views.showAlert(SettingsActivity.this, theme, I18n.t("export_encrypted"), I18n.t("no_data_export"));
                    return;
                }
                promptPasswordDialog(I18n.t("export_encrypted"), new OnPasswordEntered() {
                    @Override public void onPassword(String pwd) {
                        pendingEncPassword = pwd;
                        launchCreateDoc(REQ_EXPORT_ENC, "application/octet-stream", "BusyaContacts_Encrypted.busyaenc");
                    }
                });
            }
        }));
        dataCard.addView(M3Views.divider(this, theme));
        dataCard.addView(buildIconActionRow(R.drawable.ic_key, I18n.t("import_encrypted"), theme.primary, new View.OnClickListener() {
            @Override public void onClick(View v) { launchOpenDoc(REQ_IMPORT_ENC, "*/*"); }
        }));
        dataCard.addView(M3Views.divider(this, theme));
        dataCard.addView(buildIconActionRow(R.drawable.ic_download, I18n.t("import_vcf"), theme.primary, new View.OnClickListener() {
            @Override public void onClick(View v) { launchOpenDoc(REQ_IMPORT_VCF, "*/*"); }
        }));
        dataCard.addView(M3Views.divider(this, theme));
        dataCard.addView(buildIconActionRow(R.drawable.ic_upload, I18n.t("export_vcf"), theme.primary, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (repo.getActiveContacts(repo.isPrivateVaultAccessible()).isEmpty()) {
                    M3Views.showAlert(SettingsActivity.this, theme, I18n.t("export_vcf"), I18n.t("no_data_export"));
                } else {
                    launchCreateDoc(REQ_EXPORT_VCF, "text/vcard", "BusyaContacts_Backup.vcf");
                }
            }
        }));
        dataCard.addView(M3Views.divider(this, theme));
        dataCard.addView(buildIconActionRow(R.drawable.ic_download, I18n.t("import_json"), theme.primary, new View.OnClickListener() {
            @Override public void onClick(View v) { launchOpenDoc(REQ_IMPORT_JSON, "*/*"); }
        }));
        dataCard.addView(M3Views.divider(this, theme));
        dataCard.addView(buildIconActionRow(R.drawable.ic_upload, I18n.t("export_json"), theme.primary, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (repo.getActiveContacts(repo.isPrivateVaultAccessible()).isEmpty() && repo.getMeContact() == null) {
                    M3Views.showAlert(SettingsActivity.this, theme, I18n.t("export_json"), I18n.t("no_data_export"));
                } else {
                    launchCreateDoc(REQ_EXPORT_JSON, "application/json", "BusyaContacts_Backup.json");
                }
            }
        }));
        dataCard.addView(M3Views.divider(this, theme));
        dataCard.addView(buildIconActionRow(R.drawable.ic_dialpad, I18n.t("dialpad"), theme.primary, new View.OnClickListener() {
            @Override public void onClick(View v) { startActivity(new Intent(SettingsActivity.this, DialpadActivity.class)); }
        }));
        dataCard.addView(M3Views.divider(this, theme));
        dataCard.addView(buildIconActionRow(R.drawable.ic_cleaning, I18n.t("hygiene_title"), theme.primary, new View.OnClickListener() {
            @Override public void onClick(View v) { startActivity(new Intent(SettingsActivity.this, ContactHygieneActivity.class)); }
        }));
        dataCard.addView(M3Views.divider(this, theme));
        dataCard.addView(buildIconActionRow(R.drawable.ic_medical, I18n.t("ice_medical_title"), theme.primary, new View.OnClickListener() {
            @Override public void onClick(View v) { startActivity(new Intent(SettingsActivity.this, IceMedicalActivity.class)); }
        }));
        dataCard.addView(M3Views.divider(this, theme));
        dataCard.addView(buildIconActionRow(R.drawable.ic_nfc, "NFC", theme.primary, new View.OnClickListener() {
            @Override public void onClick(View v) { startActivity(new Intent(SettingsActivity.this, NfcCardActivity.class)); }
        }));
        dataCard.addView(M3Views.divider(this, theme));
        dataCard.addView(buildIconActionRow(R.drawable.ic_delete, I18n.t("delete_all_data"), theme.error, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (org.busya.contacts.data.ParentalControlManager.isEnabled(SettingsActivity.this)
                        && (org.busya.contacts.data.ParentalControlManager.hasPassword(SettingsActivity.this)
                        || org.busya.contacts.data.ParentalControlManager.hasAnyDeleteProtected(SettingsActivity.this))) {
                    M3Views.showAlert(SettingsActivity.this, theme, I18n.t("pc_title"), I18n.t("pc_delete_blocked_msg"));
                    return;
                }
                M3Views.showConfirm(SettingsActivity.this, theme, I18n.t("confirm"),
                        I18n.t("delete_all_confirm"), new Runnable() {
                            @Override public void run() {
                                repo.clearAllContacts();
                                buildUi();
                                Toast.makeText(SettingsActivity.this, I18n.t("done"), Toast.LENGTH_SHORT).show();
                            }
                        });
            }
        }));
        body.addView(dataCard);

        // 6. LINKS
        LinearLayout linkCard = M3Views.card(this, theme);
        ((LinearLayout.LayoutParams) linkCard.getLayoutParams()).topMargin = M3Views.dp(this, 14);
        linkCard.addView(buildExternalLinkRow(R.drawable.ic_public, I18n.t("official_site"), new View.OnClickListener() {
            @Override public void onClick(View v) {
                openExternalUrl("https://busyacontactsofficialsite.netlify.app/");
            }
        }));
        linkCard.addView(M3Views.divider(this, theme));
        linkCard.addView(buildExternalLinkRow(R.drawable.ic_code, I18n.t("github_project"), new View.OnClickListener() {
            @Override public void onClick(View v) {
                openExternalUrl("https://github.com/berestnevnikolaj671-kot/Busya-Contacts/tree/main");
            }
        }));
        body.addView(linkCard);

        body.addView(M3Views.buildLegalFooter(this, theme));
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    private void openExternalUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            M3Views.showAlert(this, theme, I18n.t("settings"), I18n.t("app_not_installed"));
        }
    }

    private void showSetPinDialog() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(M3Views.roundedBg(this, theme.surfaceContainerHigh, 28));
        root.setPadding(M3Views.dp(this, 24), M3Views.dp(this, 22), M3Views.dp(this, 24), M3Views.dp(this, 18));

        TextView title = new TextView(this);
        title.setText(I18n.t("set_pin"));
        title.setTextColor(theme.onSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 19));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPadding(0, 0, 0, M3Views.dp(this, 12));
        root.addView(title);

        final EditText pinEt = M3Views.outlinedInput(this, theme, I18n.t("enter_pin"));
        pinEt.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        root.addView(pinEt);

        final AlertDialog dlg = M3Views.createM3Dialog(this, root, true);

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.END);

        TextView cancel = M3Views.tonalButton(this, theme, I18n.t("cancel"));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMarginEnd(M3Views.dp(this, 10));
        cancel.setLayoutParams(clp);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); }
        });
        actions.addView(cancel);

        TextView save = M3Views.filledButton(this, theme, I18n.t("save"));
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String p = pinEt.getText().toString().trim();
                if (!p.isEmpty()) {
                    repo.setPin(p);
                    repo.setPrivateVaultUnlocked(true);
                    dlg.dismiss();
                    buildUi();
                }
            }
        });
        actions.addView(save);
        root.addView(actions);
        dlg.show();
    }

    private void showDisablePinDialog() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(M3Views.roundedBg(this, theme.surfaceContainerHigh, 28));
        root.setPadding(M3Views.dp(this, 24), M3Views.dp(this, 22), M3Views.dp(this, 24), M3Views.dp(this, 18));

        TextView title = new TextView(this);
        title.setText(I18n.t("disable_pin"));
        title.setTextColor(theme.onSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 19));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPadding(0, 0, 0, M3Views.dp(this, 12));
        root.addView(title);

        final EditText pinEt = M3Views.outlinedInput(this, theme, I18n.t("enter_pin"));
        pinEt.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        root.addView(pinEt);

        final AlertDialog dlg = M3Views.createM3Dialog(this, root, true);

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.END);

        TextView cancel = M3Views.tonalButton(this, theme, I18n.t("cancel"));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMarginEnd(M3Views.dp(this, 10));
        cancel.setLayoutParams(clp);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); }
        });
        actions.addView(cancel);

        TextView ok = M3Views.dangerTonalButton(this, theme, I18n.t("disable_pin"));
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (repo.verifyPin(pinEt.getText().toString())) {
                    repo.clearPin();
                    dlg.dismiss();
                    buildUi();
                } else {
                    Toast.makeText(SettingsActivity.this, I18n.t("wrong_pin"), Toast.LENGTH_SHORT).show();
                }
            }
        });
        actions.addView(ok);
        root.addView(actions);
        dlg.show();
    }

    private void promptPasswordDialog(String dialogTitle, final OnPasswordEntered cb) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(M3Views.roundedBg(this, theme.surfaceContainerHigh, 28));
        root.setPadding(M3Views.dp(this, 24), M3Views.dp(this, 22), M3Views.dp(this, 24), M3Views.dp(this, 18));

        TextView title = new TextView(this);
        title.setText(dialogTitle);
        title.setTextColor(theme.onSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 19));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPadding(0, 0, 0, M3Views.dp(this, 12));
        root.addView(title);

        final EditText pwdEt = M3Views.outlinedInput(this, theme, I18n.t("backup_password"));
        pwdEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        root.addView(pwdEt);

        final AlertDialog dlg = M3Views.createM3Dialog(this, root, true);

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.END);

        TextView cancel = M3Views.tonalButton(this, theme, I18n.t("cancel"));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMarginEnd(M3Views.dp(this, 10));
        cancel.setLayoutParams(clp);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); }
        });
        actions.addView(cancel);

        TextView ok = M3Views.filledButton(this, theme, I18n.t("ok"));
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String p = pwdEt.getText().toString();
                if (!p.isEmpty()) {
                    dlg.dismiss();
                    cb.onPassword(p);
                }
            }
        });
        actions.addView(ok);
        root.addView(actions);
        dlg.show();
    }

    private View buildValueRow(String label, String value, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(M3Views.dp(this, 16), M3Views.dp(this, 14), M3Views.dp(this, 16), M3Views.dp(this, 14));
        row.setBackground(M3Views.rippleBg(this, 0x00000000, M3Theme.withAlpha(theme.primary, 30), 0));

        TextView lTv = new TextView(this);
        lTv.setText(label);
        lTv.setTextColor(theme.onSurface);
        lTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 15));
        lTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(lTv);

        TextView vTv = new TextView(this);
        vTv.setText(value);
        vTv.setTextColor(theme.primary);
        vTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 14));
        vTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        row.addView(vTv);

        row.setOnClickListener(click);
        return row;
    }

    private View buildChevronRow(String label, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPaddingRelative(M3Views.dp(this, 16), M3Views.dp(this, 14), M3Views.dp(this, 14), M3Views.dp(this, 14));
        row.setBackground(M3Views.rippleBg(this, 0x00000000, M3Theme.withAlpha(theme.primary, 30), 0));

        TextView lTv = new TextView(this);
        lTv.setText(label);
        lTv.setTextColor(theme.onSurface);
        lTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 15));
        lTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(lTv);

        ImageView chev = M3Views.icon(this, R.drawable.ic_chevron_right, theme.onSurfaceVariant, 20);
        if (I18n.isRtl()) chev.setScaleX(-1f);
        row.addView(chev);
        row.setOnClickListener(click);
        return row;
    }

    private View buildIconValueRow(int iconRes, int tint, String label, String value, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(M3Views.dp(this, 16), M3Views.dp(this, 14), M3Views.dp(this, 16), M3Views.dp(this, 14));
        row.setBackground(M3Views.rippleBg(this, 0x00000000, M3Theme.withAlpha(theme.primary, 30), 0));

        ImageView iv = M3Views.icon(this, iconRes, tint, 20);
        ((LinearLayout.LayoutParams) iv.getLayoutParams()).setMarginEnd(M3Views.dp(this, 12));
        row.addView(iv);

        TextView lTv = new TextView(this);
        lTv.setText(label);
        lTv.setTextColor(theme.onSurface);
        lTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 15));
        lTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(lTv);

        TextView vTv = new TextView(this);
        vTv.setText(value);
        vTv.setTextColor(theme.primary);
        vTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 14));
        row.addView(vTv);

        row.setOnClickListener(click);
        return row;
    }

    private View buildIconActionRow(int iconRes, String label, int color, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(M3Views.dp(this, 16), M3Views.dp(this, 14), M3Views.dp(this, 16), M3Views.dp(this, 14));
        row.setBackground(M3Views.rippleBg(this, 0x00000000, M3Theme.withAlpha(color, 30), 0));

        ImageView iv = M3Views.icon(this, iconRes, color, 20);
        ((LinearLayout.LayoutParams) iv.getLayoutParams()).setMarginEnd(M3Views.dp(this, 12));
        row.addView(iv);

        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(color);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 15));
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        row.addView(tv);

        row.setOnClickListener(click);
        return row;
    }

    private View buildExternalLinkRow(int iconRes, String label, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPaddingRelative(M3Views.dp(this, 16), M3Views.dp(this, 14), M3Views.dp(this, 14), M3Views.dp(this, 14));
        row.setBackground(M3Views.rippleBg(this, 0x00000000, M3Theme.withAlpha(theme.primary, 30), 0));

        ImageView iv = M3Views.icon(this, iconRes, theme.primary, 20);
        ((LinearLayout.LayoutParams) iv.getLayoutParams()).setMarginEnd(M3Views.dp(this, 12));
        row.addView(iv);

        TextView lTv = new TextView(this);
        lTv.setText(label);
        lTv.setTextColor(theme.onSurface);
        lTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 15));
        lTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(lTv);

        row.addView(M3Views.icon(this, R.drawable.ic_open_in_new, theme.onSurfaceVariant, 18));
        row.setOnClickListener(click);
        return row;
    }

    private View buildSwitchRow(String label, boolean checked, CompoundButton.OnCheckedChangeListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(M3Views.dp(this, 16), M3Views.dp(this, 10), M3Views.dp(this, 16), M3Views.dp(this, 10));

        TextView lTv = new TextView(this);
        lTv.setText(label);
        lTv.setTextColor(theme.onSurface);
        lTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 15));
        lTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(lTv);

        Switch sw = new Switch(this);
        sw.setChecked(checked);
        sw.setOnCheckedChangeListener(listener);
        row.addView(sw);
        return row;
    }

    private View buildCustomFontSlider() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(M3Views.dp(this, 16), M3Views.dp(this, 10), M3Views.dp(this, 16), M3Views.dp(this, 12));

        final int cur = M3Theme.getCustomFontPercent(this);
        final TextView lbl = new TextView(this);
        lbl.setText(I18n.t("font_custom") + ": " + cur + "%");
        lbl.setTextColor(theme.onSurfaceVariant);
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 13));
        box.addView(lbl);

        SeekBar sb = new SeekBar(this);
        sb.setMax(110);
        sb.setProgress(cur - 65);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int pct = progress + 65;
                lbl.setText(I18n.t("font_custom") + ": " + pct + "%");
                M3Theme.setCustomFontPercent(SettingsActivity.this, pct);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) { buildUi(); }
        });
        box.addView(sb);
        return box;
    }

    private void showThemeModePicker() {
        final List<String> modes = new ArrayList<>();
        final List<String> labels = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 31) {
            modes.add(M3Theme.MODE_DYNAMIC);
            labels.add(I18n.t("theme_dynamic"));
        }
        modes.add(M3Theme.MODE_LIGHT); labels.add(I18n.t("theme_light"));
        modes.add(M3Theme.MODE_DARK); labels.add(I18n.t("theme_dark"));
        modes.add(M3Theme.MODE_AUTO); labels.add(I18n.t("theme_auto"));
        modes.add(M3Theme.MODE_CUSTOM); labels.add(I18n.t("theme_custom"));

        M3Views.showSearchIndexPickerDialog(this, theme, I18n.t("theme_mode"), labels, new M3Views.OnIndexSelected() {
            @Override
            public void onSelected(int idx, String item) {
                if (idx >= 0 && idx < modes.size()) {
                    M3Theme.setThemeMode(SettingsActivity.this, modes.get(idx));
                    buildUi();
                }
            }
        });
    }

    private void showCustomColorsDialog() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(M3Views.roundedBg(this, theme.surfaceContainerHigh, 28));
        root.setPadding(M3Views.dp(this, 22), M3Views.dp(this, 20), M3Views.dp(this, 22), M3Views.dp(this, 16));

        TextView title = new TextView(this);
        title.setText(I18n.t("theme_custom"));
        title.setTextColor(theme.onSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 19));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPadding(0, 0, 0, M3Views.dp(this, 12));
        root.addView(title);

        final EditText bgEt = M3Views.outlinedInput(this, theme, I18n.t("color_bg") + " (#FAF8FF)");
        bgEt.setText(M3Theme.getCustomColor(this, "bg", "#FAF8FF"));
        root.addView(bgEt);

        final EditText cardEt = M3Views.outlinedInput(this, theme, I18n.t("color_card") + " (#FFFFFF)");
        cardEt.setText(M3Theme.getCustomColor(this, "card", "#FFFFFF"));
        root.addView(cardEt);

        final EditText textEt = M3Views.outlinedInput(this, theme, I18n.t("color_text") + " (#1A1B20)");
        textEt.setText(M3Theme.getCustomColor(this, "text", "#1A1B20"));
        root.addView(textEt);

        final EditText accEt = M3Views.outlinedInput(this, theme, I18n.t("color_accent") + " (#4355B9)");
        accEt.setText(M3Theme.getCustomColor(this, "accent", "#4355B9"));
        root.addView(accEt);

        final AlertDialog dlg = M3Views.createM3Dialog(this, root, true);

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.END);

        TextView cancel = M3Views.tonalButton(this, theme, I18n.t("cancel"));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMarginEnd(M3Views.dp(this, 10));
        cancel.setLayoutParams(clp);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); }
        });
        actions.addView(cancel);

        TextView save = M3Views.filledButton(this, theme, I18n.t("save"));
        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String bgHex = normalizeValidHexColor(bgEt.getText().toString());
                String cardHex = normalizeValidHexColor(cardEt.getText().toString());
                String textHex = normalizeValidHexColor(textEt.getText().toString());
                String accHex = normalizeValidHexColor(accEt.getText().toString());
                if (bgHex == null || cardHex == null || textHex == null || accHex == null) {
                    M3Views.showAlert(SettingsActivity.this, theme, I18n.t("theme_custom"), I18n.t("invalid_hex_color"));
                    return;
                }
                int bgCol = M3Theme.parseHex(bgHex, 0xFFFAF8FF);
                int cardCol = M3Theme.parseHex(cardHex, 0xFFFFFFFF);
                int textCol = M3Theme.parseHex(textHex, 0xFF1A1B20);
                if (M3Theme.luminanceDifference(textCol, bgCol) < 0.22
                        || M3Theme.luminanceDifference(textCol, cardCol) < 0.22) {
                    M3Views.showAlert(SettingsActivity.this, theme, I18n.t("theme_custom"), I18n.t("low_contrast_color"));
                    return;
                }
                M3Theme.setCustomColor(SettingsActivity.this, "bg", bgHex);
                M3Theme.setCustomColor(SettingsActivity.this, "card", cardHex);
                M3Theme.setCustomColor(SettingsActivity.this, "text", textHex);
                M3Theme.setCustomColor(SettingsActivity.this, "accent", accHex);
                dlg.dismiss();
                buildUi();
            }
        });
        actions.addView(save);
        root.addView(actions);
        dlg.show();
    }

    /**
     * Enforces opaque 6-digit #RRGGBB colors (also accepts #FFRRGGBB -> #RRGGBB, rejecting transparent alpha).
     */
    public static String normalizeValidHexColor(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.matches("^[0-9a-fA-F]{6}$") || s.matches("^[fF]{2}[0-9a-fA-F]{6}$")) {
            s = "#" + s;
        }
        if (s.matches("^#[fF]{2}[0-9a-fA-F]{6}$")) {
            s = "#" + s.substring(3);
        }
        if (!s.matches("^#[0-9a-fA-F]{6}$")) {
            return null;
        }
        try {
            Integer.parseInt(s.substring(1), 16);
            return s.toUpperCase(Locale.ROOT);
        } catch (Exception e) {
            return null;
        }
    }

    private void showFontSizePicker() {
        final List<String> keys = Arrays.asList("small", "medium", "large", "xlarge", "custom");
        final List<String> labels = Arrays.asList(
                I18n.t("font_small"), I18n.t("font_medium"),
                I18n.t("font_large"), I18n.t("font_xlarge"), I18n.t("font_custom")
        );
        M3Views.showSearchIndexPickerDialog(this, theme, I18n.t("font_size"), labels, new M3Views.OnIndexSelected() {
            @Override
            public void onSelected(int idx, String item) {
                if (idx >= 0 && idx < keys.size()) {
                    M3Theme.setFontPreset(SettingsActivity.this, keys.get(idx));
                    buildUi();
                }
            }
        });
    }

    private void showLanguagePicker() {
        final List<I18n.LangMeta> langs = I18n.getLanguages();
        final List<String> labels = new ArrayList<>();
        for (I18n.LangMeta m : langs) labels.add(m.displayLabel());

        M3Views.showSearchIndexPickerDialog(this, theme, I18n.t("language"), labels, new M3Views.OnIndexSelected() {
            @Override
            public void onSelected(int idx, String item) {
                if (idx >= 0 && idx < langs.size()) {
                    I18n.setLanguage(SettingsActivity.this, langs.get(idx).code);
                    buildUi();
                }
            }
        });
    }

    private void showVisibleFieldsDialog() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(M3Views.roundedBg(this, theme.surfaceContainerHigh, 28));
        root.setPadding(M3Views.dp(this, 22), M3Views.dp(this, 20), M3Views.dp(this, 22), M3Views.dp(this, 16));

        TextView title = new TextView(this);
        title.setText(I18n.t("visible_fields"));
        title.setTextColor(theme.onSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 19));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPadding(0, 0, 0, M3Views.dp(this, 12));
        root.addView(title);

        int screenH = getResources().getDisplayMetrics().heightPixels;
        int maxListH = Math.max(M3Views.dp(this, 160), Math.min(M3Views.dp(this, 320), (int) (screenH * 0.48f)));
        ScrollView sv = new ScrollView(this);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxListH));
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);

        String[][] fields = {
                {"firstName", I18n.t("first_name")},
                {"lastName", I18n.t("last_name")},
                {"middleName", I18n.t("middle_name")},
                {"address", I18n.t("addresses")},
                {"notes", I18n.t("notes")},
                {"messengers", I18n.t("messengers")},
                {"socials", I18n.t("socials")},
                {"phones", I18n.t("phones")},
                {"emails", I18n.t("emails")},
                {"dob", I18n.t("dob")},
                {"organization", I18n.t("organizations")},
                {"website", I18n.t("websites")},
                {"groups", I18n.t("groups")}
        };
        for (final String[] f : fields) {
            CheckBox cb = new CheckBox(this);
            cb.setText("  " + f[1]);
            cb.setTextColor(theme.onSurface);
            cb.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 15));
            cb.setChecked(repo.isFieldVisible(f[0]));
            cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(CompoundButton b, boolean c) { repo.setFieldVisible(f[0], c); }
            });
            list.addView(cb);
        }
        sv.addView(list);
        root.addView(sv);

        final AlertDialog dlg = M3Views.createM3Dialog(this, root, false);
        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.END);
        actions.setPadding(0, M3Views.dp(this, 10), 0, 0);
        TextView done = M3Views.filledButton(this, theme, I18n.t("done"));
        done.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); }
        });
        actions.addView(done);
        root.addView(actions);
        dlg.show();
    }

    private void showVisibleTabsDialog() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(M3Views.roundedBg(this, theme.surfaceContainerHigh, 28));
        root.setPadding(M3Views.dp(this, 22), M3Views.dp(this, 20), M3Views.dp(this, 22), M3Views.dp(this, 16));

        TextView title = new TextView(this);
        title.setText(I18n.t("visible_tabs"));
        title.setTextColor(theme.onSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 19));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPadding(0, 0, 0, M3Views.dp(this, 12));
        root.addView(title);

        final String[][] tabs = {
                {"contacts", I18n.t("contacts")},
                {"favorites", I18n.t("favorites")},
                {"groups", I18n.t("groups")}
        };
        final CheckBox[] tabCbs = new CheckBox[tabs.length];
        for (int i = 0; i < tabs.length; i++) {
            final String[] tb = tabs[i];
            CheckBox cb = new CheckBox(this);
            cb.setText("  " + tb[1]);
            cb.setTextColor(theme.onSurface);
            cb.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 15));
            cb.setChecked(repo.isTabVisible(tb[0]));
            tabCbs[i] = cb;
            root.addView(cb);
        }
        for (int i = 0; i < tabs.length; i++) {
            final String tabKey = tabs[i][0];
            tabCbs[i].setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton b, boolean c) {
                    if (!c) {
                        boolean anyRemaining = false;
                        for (CheckBox other : tabCbs) {
                            if (other.isChecked()) {
                                anyRemaining = true;
                                break;
                            }
                        }
                        if (!anyRemaining) {
                            b.setChecked(true);
                            return;
                        }
                    }
                    repo.setTabVisible(tabKey, c);
                }
            });
        }

        final AlertDialog dlg = M3Views.createM3Dialog(this, root, true);
        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.END);
        actions.setPadding(0, M3Views.dp(this, 10), 0, 0);
        TextView done = M3Views.filledButton(this, theme, I18n.t("done"));
        done.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); }
        });
        actions.addView(done);
        root.addView(actions);
        dlg.show();
    }

    private void scanDuplicatesNow() {
        final Contact[] pair = repo.findFirstDuplicatePair();
        if (pair == null) {
            M3Views.showAlert(this, theme, I18n.t("scan_duplicates"), I18n.t("no_duplicates"));
            return;
        }
        M3Views.showConfirm(this, theme, I18n.t("confirm"),
                I18n.t("duplicates_found") + "\n" + repo.getFullName(pair[0], true),
                new Runnable() {
                    @Override public void run() {
                        repo.mergeContacts(pair[0], pair[1]);
                        scanDuplicatesNow();
                    }
                });
    }

    private void syncSystemContacts() {
        final AlertDialog progress = M3Views.showProgressDialog(this, theme, I18n.t("sync_now"));
        new Thread(new Runnable() {
            @Override
            public void run() {
                final int count = SystemContactsManager.syncFromSystem(SettingsActivity.this, repo);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            if (progress.isShowing()) progress.dismiss();
                        } catch (Exception ignored) {}
                        if (isFinishing() || isDestroyed()) return;
                        buildUi();
                        Toast.makeText(SettingsActivity.this,
                                I18n.t("sync_complete") + ": " + count, Toast.LENGTH_SHORT).show();
                    }
                });
            }
        }).start();
    }

    private void launchOpenDoc(int reqCode, String mime) {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType(mime);
            startActivityForResult(i, reqCode);
        } catch (Exception e) {
            M3Views.showAlert(this, theme, I18n.t("data_management"), I18n.t("app_not_installed"));
        }
    }

    private void launchCreateDoc(int reqCode, String mime, String fileName) {
        try {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType(mime);
            i.putExtra(Intent.EXTRA_TITLE, fileName);
            startActivityForResult(i, reqCode);
        } catch (Exception e) {
            M3Views.showAlert(this, theme, I18n.t("data_management"), I18n.t("app_not_installed"));
        }
    }

    private String readFromUri(Uri uri) throws Exception {
        InputStream is = getContentResolver().openInputStream(uri);
        if (is == null) return "";
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line).append("\n");
            return sb.toString();
        }
    }

    private void writeToUri(Uri uri, String content) throws Exception {
        OutputStream os = getContentResolver().openOutputStream(uri);
        if (os == null) return;
        try {
            os.write(content.getBytes(StandardCharsets.UTF_8));
            os.flush();
        } finally {
            os.close();
        }
    }

    private String themeModeLabel(String mode) {
        if (M3Theme.MODE_DYNAMIC.equals(mode)) return I18n.t("theme_dynamic");
        if (M3Theme.MODE_DARK.equals(mode)) return I18n.t("theme_dark");
        if (M3Theme.MODE_AUTO.equals(mode)) return I18n.t("theme_auto");
        if (M3Theme.MODE_CUSTOM.equals(mode)) return I18n.t("theme_custom");
        return I18n.t("theme_light");
    }

    private String fontLabel(String preset) {
        if ("small".equals(preset)) return I18n.t("font_small");
        if ("large".equals(preset)) return I18n.t("font_large");
        if ("xlarge".equals(preset)) return I18n.t("font_xlarge");
        if ("custom".equals(preset)) return I18n.t("font_custom") + " (" + M3Theme.getCustomFontPercent(this) + "%)";
        return I18n.t("font_medium");
    }
}
