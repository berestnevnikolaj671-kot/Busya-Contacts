package org.busya.contacts;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.Settings;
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

import org.busya.contacts.data.CloudSyncManager;
import org.busya.contacts.data.ContactRepository;
import org.busya.contacts.data.SystemContactsManager;
import org.busya.contacts.i18n.I18n;
import org.busya.contacts.ui.M3Theme;
import org.busya.contacts.ui.M3Views;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * Optional, unobtrusive Cloud & Account Sync hub.
 * Gives users clear step-by-step instructions for every supported service:
 * CardDAV (iCloud, Yandex, Nextcloud, Fastmail, Posteo, Mailbox.org, Zoho, GMX, Radicale/Baikal/Synology NAS),
 * Hybrid (Google / People API, Microsoft / Outlook / Exchange / Graph API),
 * and Android System Accounts (DAVx5, Samsung Cloud, Xiaomi Cloud, Huawei Cloud).
 */
public class CloudSyncActivity extends Activity {
    private ContactRepository repo;
    private M3Theme theme;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        I18n.init(this);
        repo = ContactRepository.get(this);
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        buildUi();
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
        title.setText(I18n.t("cloud_sync_title"));
        title.setTextColor(theme.onSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 20));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPaddingRelative(M3Views.dp(this, 8), 0, 0, 0);
        topBar.addView(title);
        root.addView(topBar);

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(M3Views.dp(this, 16), M3Views.dp(this, 4), M3Views.dp(this, 16), M3Views.dp(this, 28));

        // 1. Calm optionality & privacy info card
        LinearLayout infoCard = new LinearLayout(this);
        infoCard.setOrientation(LinearLayout.VERTICAL);
        infoCard.setBackground(M3Views.roundedBg(this, theme.secondaryContainer, 20));
        infoCard.setPadding(M3Views.dp(this, 16), M3Views.dp(this, 14), M3Views.dp(this, 16), M3Views.dp(this, 14));
        LinearLayout infoHeader = new LinearLayout(this);
        infoHeader.setOrientation(LinearLayout.HORIZONTAL);
        infoHeader.setGravity(Gravity.CENTER_VERTICAL);
        ImageView infoIv = M3Views.icon(this, R.drawable.ic_info, theme.onSecondaryContainer, 20);
        ((LinearLayout.LayoutParams) infoIv.getLayoutParams()).setMarginEnd(M3Views.dp(this, 10));
        infoHeader.addView(infoIv);
        TextView infoTitle = new TextView(this);
        infoTitle.setText(I18n.t("cloud_sync_optional_badge"));
        infoTitle.setTextColor(theme.onSecondaryContainer);
        infoTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 15));
        infoTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        infoHeader.addView(infoTitle);
        infoCard.addView(infoHeader);

        TextView infoDesc = new TextView(this);
        infoDesc.setText(I18n.t("cloud_sync_intro"));
        infoDesc.setTextColor(theme.onSecondaryContainer);
        infoDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 13.5f));
        infoDesc.setPadding(0, M3Views.dp(this, 6), 0, 0);
        infoCard.addView(infoDesc);
        body.addView(infoCard);

        // 2. Active Android system account card
        body.addView(M3Views.sectionTitle(this, theme, I18n.t("sync_target_account")));
        LinearLayout accCard = M3Views.card(this, theme);
        String curAccName = repo.getSyncAccountName();
        String curAccType = repo.getSyncAccountType();
        String curAccLabel = (curAccName.isEmpty() || curAccType.isEmpty())
                ? I18n.t("sync_device_local")
                : new SystemContactsManager.SyncAccount(curAccName, curAccType).displayLabel(I18n.t("sync_device_local"));

        accCard.addView(buildProviderRow(R.drawable.ic_contacts, I18n.t("sync_target_account"), curAccLabel,
                !curAccName.isEmpty(), new View.OnClickListener() {
                    @Override public void onClick(View v) { showSystemAccountPickerDialog(); }
                }));
        accCard.addView(M3Views.divider(this, theme));
        accCard.addView(buildProviderRow(R.drawable.ic_open_in_new, I18n.t("sync_open_android_accounts"),
                I18n.t("sync_open_android_accounts_sub"), false, new View.OnClickListener() {
                    @Override public void onClick(View v) { openAndroidAccountsSettings(); }
                }));
        body.addView(accCard);

        // 3. Direct CardDAV providers
        body.addView(M3Views.sectionTitle(this, theme, I18n.t("sync_section_carddav")));
        LinearLayout cardDavCard = M3Views.card(this, theme);
        List<CloudSyncManager.ProviderSpec> davList = CloudSyncManager.getCardDavProviders();
        for (int i = 0; i < davList.size(); i++) {
            final CloudSyncManager.ProviderSpec spec = davList.get(i);
            if (i > 0) cardDavCard.addView(M3Views.divider(this, theme));
            CloudSyncManager.SyncConfig cfg = CloudSyncManager.loadConfig(this, spec);
            boolean configured = cfg.isConfigured(spec.mode);
            String sub = configured ? buildConfiguredSubtitle(cfg) : I18n.t("sync_not_configured");
            cardDavCard.addView(buildProviderRow(R.drawable.ic_cloud, spec.name, sub, configured,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) { showCardDavDialog(spec); }
                    }));
        }
        body.addView(cardDavCard);

        // 4. Cloud APIs & Phone Accounts
        body.addView(M3Views.sectionTitle(this, theme, I18n.t("sync_section_cloud_accounts")));
        LinearLayout cloudCard = M3Views.card(this, theme);
        List<CloudSyncManager.ProviderSpec> accList = CloudSyncManager.getCloudAndAccountProviders();
        final List<SystemContactsManager.SyncAccount> deviceAccounts = SystemContactsManager.listAvailableSyncAccounts(this);
        for (int i = 0; i < accList.size(); i++) {
            final CloudSyncManager.ProviderSpec spec = accList.get(i);
            if (i > 0) cloudCard.addView(M3Views.divider(this, theme));
            boolean activeSys = spec.matchesAccountType(curAccType);
            CloudSyncManager.SyncConfig cfg = CloudSyncManager.loadConfig(this, spec);
            boolean apiConfigured = cfg.isConfigured(spec.mode);
            int detected = countMatchingAccounts(deviceAccounts, spec);

            String sub;
            boolean highlight = activeSys || apiConfigured;
            if (activeSys) {
                sub = I18n.t("sync_active_account") + ": " + curAccName;
            } else if (apiConfigured) {
                sub = I18n.t("sync_api_configured");
            } else if (detected > 0) {
                sub = I18n.t("sync_account_detected") + " (" + detected + ")";
            } else {
                sub = I18n.t("sync_not_configured");
            }
            int iconRes = (spec.mode == CloudSyncManager.MODE_SYSTEM) ? R.drawable.ic_sync : R.drawable.ic_cloud;
            cloudCard.addView(buildProviderRow(iconRes, spec.name, sub, highlight,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            if (spec.mode == CloudSyncManager.MODE_SYSTEM) {
                                showSystemProviderDialog(spec);
                            } else {
                                showHybridApiDialog(spec);
                            }
                        }
                    }));
        }
        body.addView(cloudCard);

        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    private String buildConfiguredSubtitle(CloudSyncManager.SyncConfig cfg) {
        if (cfg.lastSyncAt > 0L) {
            String ts = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date(cfg.lastSyncAt));
            return cfg.username + " • " + ts;
        }
        return I18n.t("sync_configured") + " (" + cfg.username + ")";
    }

    private int countMatchingAccounts(List<SystemContactsManager.SyncAccount> accounts, CloudSyncManager.ProviderSpec spec) {
        int count = 0;
        for (SystemContactsManager.SyncAccount a : accounts) {
            if (spec.matchesAccountType(a.type)) count++;
        }
        return count;
    }

    private LinearLayout buildProviderRow(int iconRes, String titleText, String subtitleText,
                                          boolean active, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(M3Views.dp(this, 16), M3Views.dp(this, 13), M3Views.dp(this, 12), M3Views.dp(this, 13));
        row.setBackground(M3Views.rippleBg(this, 0x00000000, M3Theme.withAlpha(theme.primary, 30), 16));

        ImageView iv = M3Views.icon(this, active ? R.drawable.ic_check_circle : iconRes,
                active ? theme.primary : theme.onSurfaceVariant, 22);
        ((LinearLayout.LayoutParams) iv.getLayoutParams()).setMarginEnd(M3Views.dp(this, 14));
        row.addView(iv);

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tv = new TextView(this);
        tv.setText(titleText);
        tv.setTextColor(theme.onSurface);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 15.5f));
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        textCol.addView(tv);

        if (subtitleText != null && !subtitleText.isEmpty()) {
            TextView sub = new TextView(this);
            sub.setText(subtitleText);
            sub.setTextColor(active ? theme.primary : theme.onSurfaceVariant);
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 12.5f));
            sub.setPadding(0, M3Views.dp(this, 2), 0, 0);
            textCol.addView(sub);
        }
        row.addView(textCol);

        ImageView chev = M3Views.icon(this, R.drawable.ic_chevron_right, theme.onSurfaceVariant, 20);
        row.addView(chev);
        row.setOnClickListener(onClick);
        return row;
    }

    private LinearLayout buildGuideBox(String guideText) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(M3Views.roundedBg(this, theme.surfaceContainer, 16));
        box.setPadding(M3Views.dp(this, 14), M3Views.dp(this, 12), M3Views.dp(this, 14), M3Views.dp(this, 12));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.bottomMargin = M3Views.dp(this, 12);
        box.setLayoutParams(blp);

        TextView h = new TextView(this);
        h.setText(I18n.t("sync_how_to_connect"));
        h.setTextColor(theme.primary);
        h.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 13.5f));
        h.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        box.addView(h);

        TextView body = new TextView(this);
        body.setText(guideText);
        body.setTextColor(theme.onSurface);
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 13f));
        body.setPadding(0, M3Views.dp(this, 6), 0, 0);
        box.addView(body);
        return box;
    }

    // ==================== CARDDAV DIALOG ====================

    private void showCardDavDialog(final CloudSyncManager.ProviderSpec spec) {
        CloudSyncManager.SyncConfig cfg = CloudSyncManager.loadConfig(this, spec);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(M3Views.roundedBg(this, theme.surfaceContainerHigh, 28));
        root.setPadding(M3Views.dp(this, 20), M3Views.dp(this, 20), M3Views.dp(this, 20), M3Views.dp(this, 16));

        TextView title = new TextView(this);
        title.setText(spec.name);
        title.setTextColor(theme.onSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 19));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPadding(0, 0, 0, M3Views.dp(this, 10));
        root.addView(title);

        root.addView(buildGuideBox(I18n.t(spec.guideKey)));

        final EditText urlEt = M3Views.outlinedInput(this, theme, I18n.t("sync_server_url"));
        urlEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        urlEt.setText(cfg.serverUrl.isEmpty() ? spec.defaultUrl : cfg.serverUrl);
        addSpaced(root, urlEt, 10);

        final EditText userEt = M3Views.outlinedInput(this, theme, I18n.t("sync_username"));
        userEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        userEt.setText(cfg.username);
        addSpaced(root, userEt, 10);

        final EditText passEt = M3Views.outlinedInput(this, theme, I18n.t("sync_app_password"));
        passEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passEt.setText(cfg.secret);
        addSpaced(root, passEt, 12);

        final AlertDialog dlg = M3Views.createM3Dialog(this, root, true);

        // Action buttons: Test, Two-way Sync, Download, Upload
        TextView testBtn = M3Views.tonalButton(this, theme, I18n.t("sync_test_connection"));
        testBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final String u = urlEt.getText().toString().trim();
                final String usr = userEt.getText().toString().trim();
                final String pwd = passEt.getText().toString().trim();
                CloudSyncManager.saveConfig(CloudSyncActivity.this, spec, u, usr, pwd);
                runAsyncSync(spec.name, new SyncAction() {
                    @Override public CloudSyncManager.SyncResult run() {
                        return CloudSyncManager.testCardDavConnection(u, usr, pwd);
                    }
                }, true);
            }
        });
        addSpaced(root, testBtn, 8);

        TextView twoWayBtn = M3Views.filledButton(this, theme, I18n.t("sync_two_way"));
        twoWayBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final String u = urlEt.getText().toString().trim();
                final String usr = userEt.getText().toString().trim();
                final String pwd = passEt.getText().toString().trim();
                CloudSyncManager.saveConfig(CloudSyncActivity.this, spec, u, usr, pwd);
                dlg.dismiss();
                runAsyncSync(spec.name, new SyncAction() {
                    @Override public CloudSyncManager.SyncResult run() {
                        return CloudSyncManager.syncCardDav(CloudSyncActivity.this, spec, repo, u, usr, pwd, true, true);
                    }
                }, false);
            }
        });
        addSpaced(root, twoWayBtn, 8);

        LinearLayout splitRow = new LinearLayout(this);
        splitRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView dlBtn = M3Views.tonalButton(this, theme, I18n.t("sync_download"));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        dlp.setMarginEnd(M3Views.dp(this, 8));
        dlBtn.setLayoutParams(dlp);
        dlBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final String u = urlEt.getText().toString().trim();
                final String usr = userEt.getText().toString().trim();
                final String pwd = passEt.getText().toString().trim();
                CloudSyncManager.saveConfig(CloudSyncActivity.this, spec, u, usr, pwd);
                dlg.dismiss();
                runAsyncSync(spec.name, new SyncAction() {
                    @Override public CloudSyncManager.SyncResult run() {
                        return CloudSyncManager.syncCardDav(CloudSyncActivity.this, spec, repo, u, usr, pwd, true, false);
                    }
                }, false);
            }
        });
        splitRow.addView(dlBtn);

        TextView ulBtn = M3Views.tonalButton(this, theme, I18n.t("sync_upload"));
        ulBtn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ulBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final String u = urlEt.getText().toString().trim();
                final String usr = userEt.getText().toString().trim();
                final String pwd = passEt.getText().toString().trim();
                CloudSyncManager.saveConfig(CloudSyncActivity.this, spec, u, usr, pwd);
                dlg.dismiss();
                runAsyncSync(spec.name, new SyncAction() {
                    @Override public CloudSyncManager.SyncResult run() {
                        return CloudSyncManager.syncCardDav(CloudSyncActivity.this, spec, repo, u, usr, pwd, false, true);
                    }
                }, false);
            }
        });
        splitRow.addView(ulBtn);
        addSpaced(root, splitRow, 12);

        // Footer row: Disconnect / Save / Close
        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.END);

        if (cfg.isConfigured(spec.mode)) {
            TextView clearBtn = M3Views.dangerTonalButton(this, theme, I18n.t("sync_disconnect"));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.setMarginEnd(M3Views.dp(this, 8));
            clearBtn.setLayoutParams(clp);
            clearBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    CloudSyncManager.clearConfig(CloudSyncActivity.this, spec);
                    dlg.dismiss();
                    buildUi();
                    Toast.makeText(CloudSyncActivity.this, I18n.t("done"), Toast.LENGTH_SHORT).show();
                }
            });
            footer.addView(clearBtn);
        }

        TextView saveBtn = M3Views.tonalButton(this, theme, I18n.t("save"));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMarginEnd(M3Views.dp(this, 8));
        saveBtn.setLayoutParams(slp);
        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                CloudSyncManager.saveConfig(CloudSyncActivity.this, spec,
                        urlEt.getText().toString().trim(),
                        userEt.getText().toString().trim(),
                        passEt.getText().toString().trim());
                dlg.dismiss();
                buildUi();
                Toast.makeText(CloudSyncActivity.this, I18n.t("done"), Toast.LENGTH_SHORT).show();
            }
        });
        footer.addView(saveBtn);

        TextView closeBtn = M3Views.tonalButton(this, theme, I18n.t("cancel"));
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); }
        });
        footer.addView(closeBtn);

        root.addView(footer);
        dlg.show();
    }

    // ==================== HYBRID (GOOGLE PEOPLE API / MICROSOFT GRAPH API + SYSTEM ACCOUNT) ====================

    private void showHybridApiDialog(final CloudSyncManager.ProviderSpec spec) {
        CloudSyncManager.SyncConfig cfg = CloudSyncManager.loadConfig(this, spec);
        List<SystemContactsManager.SyncAccount> matching = getMatchingSystemAccounts(spec);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(M3Views.roundedBg(this, theme.surfaceContainerHigh, 28));
        root.setPadding(M3Views.dp(this, 20), M3Views.dp(this, 20), M3Views.dp(this, 20), M3Views.dp(this, 16));

        TextView title = new TextView(this);
        title.setText(spec.name);
        title.setTextColor(theme.onSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 19));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPadding(0, 0, 0, M3Views.dp(this, 10));
        root.addView(title);

        root.addView(buildGuideBox(I18n.t(spec.guideKey)));

        final AlertDialog dlg = M3Views.createM3Dialog(this, root, true);

        // Method 1: Easy Android System Account
        TextView m1 = new TextView(this);
        m1.setText(I18n.t("sync_method_system"));
        m1.setTextColor(theme.primary);
        m1.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 14));
        m1.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        addSpaced(root, m1, 8);

        if (matching.isEmpty()) {
            TextView noAcc = new TextView(this);
            noAcc.setText(I18n.t("sync_no_matching_account"));
            noAcc.setTextColor(theme.onSurfaceVariant);
            noAcc.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 13));
            addSpaced(root, noAcc, 8);
        } else {
            for (final SystemContactsManager.SyncAccount acc : matching) {
                TextView pickBtn = M3Views.filledButton(this, theme,
                        I18n.t("sync_use_account") + ": " + acc.name);
                pickBtn.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        repo.setSyncTargetAccount(acc.name, acc.type);
                        dlg.dismiss();
                        buildUi();
                        Toast.makeText(CloudSyncActivity.this, acc.name, Toast.LENGTH_SHORT).show();
                    }
                });
                addSpaced(root, pickBtn, 8);
            }
        }

        LinearLayout sysActions = new LinearLayout(this);
        sysActions.setOrientation(LinearLayout.HORIZONTAL);
        TextView openAccBtn = M3Views.tonalButton(this, theme, I18n.t("sync_open_android_accounts"));
        LinearLayout.LayoutParams oalp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        oalp.setMarginEnd(M3Views.dp(this, 8));
        openAccBtn.setLayoutParams(oalp);
        openAccBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openAndroidAccountsSettings(); }
        });
        sysActions.addView(openAccBtn);

        TextView syncSysBtn = M3Views.tonalButton(this, theme, I18n.t("sync_now"));
        syncSysBtn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        syncSysBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                dlg.dismiss();
                triggerSystemContactsSync();
            }
        });
        sysActions.addView(syncSysBtn);
        addSpaced(root, sysActions, 14);

        // Divider + Method 2: Direct API (People API / Graph API)
        addSpaced(root, M3Views.divider(this, theme), 12);

        TextView m2 = new TextView(this);
        m2.setText(I18n.t("sync_method_direct_api"));
        m2.setTextColor(theme.primary);
        m2.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 14));
        m2.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        addSpaced(root, m2, 8);

        final EditText tokenEt = M3Views.outlinedInput(this, theme, I18n.t("sync_oauth_token"));
        tokenEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        tokenEt.setText(cfg.secret);
        addSpaced(root, tokenEt, 10);

        LinearLayout apiRow = new LinearLayout(this);
        apiRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView dlBtn = M3Views.tonalButton(this, theme, I18n.t("sync_download"));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        dlp.setMarginEnd(M3Views.dp(this, 8));
        dlBtn.setLayoutParams(dlp);
        dlBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final String tok = tokenEt.getText().toString().trim();
                CloudSyncManager.saveConfig(CloudSyncActivity.this, spec, spec.defaultUrl, "", tok);
                dlg.dismiss();
                runAsyncSync(spec.name, new SyncAction() {
                    @Override public CloudSyncManager.SyncResult run() {
                        return spec.mode == CloudSyncManager.MODE_GOOGLE_HYBRID
                                ? CloudSyncManager.syncGooglePeopleApi(CloudSyncActivity.this, spec, repo, tok, true, false)
                                : CloudSyncManager.syncMicrosoftGraphApi(CloudSyncActivity.this, spec, repo, tok, true, false);
                    }
                }, false);
            }
        });
        apiRow.addView(dlBtn);

        TextView ulBtn = M3Views.tonalButton(this, theme, I18n.t("sync_upload"));
        ulBtn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ulBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final String tok = tokenEt.getText().toString().trim();
                CloudSyncManager.saveConfig(CloudSyncActivity.this, spec, spec.defaultUrl, "", tok);
                dlg.dismiss();
                runAsyncSync(spec.name, new SyncAction() {
                    @Override public CloudSyncManager.SyncResult run() {
                        return spec.mode == CloudSyncManager.MODE_GOOGLE_HYBRID
                                ? CloudSyncManager.syncGooglePeopleApi(CloudSyncActivity.this, spec, repo, tok, false, true)
                                : CloudSyncManager.syncMicrosoftGraphApi(CloudSyncActivity.this, spec, repo, tok, false, true);
                    }
                }, false);
            }
        });
        apiRow.addView(ulBtn);
        addSpaced(root, apiRow, 12);

        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.END);
        if (cfg.isConfigured(spec.mode)) {
            TextView clearBtn = M3Views.dangerTonalButton(this, theme, I18n.t("sync_disconnect"));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.setMarginEnd(M3Views.dp(this, 8));
            clearBtn.setLayoutParams(clp);
            clearBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    CloudSyncManager.clearConfig(CloudSyncActivity.this, spec);
                    dlg.dismiss();
                    buildUi();
                }
            });
            footer.addView(clearBtn);
        }
        TextView closeBtn = M3Views.tonalButton(this, theme, I18n.t("cancel"));
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); }
        });
        footer.addView(closeBtn);
        root.addView(footer);
        dlg.show();
    }

    // ==================== SYSTEM ACCOUNT PROVIDER DIALOG (DAVx5, SAMSUNG, XIAOMI, HUAWEI) ====================

    private void showSystemProviderDialog(final CloudSyncManager.ProviderSpec spec) {
        List<SystemContactsManager.SyncAccount> matching = getMatchingSystemAccounts(spec);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(M3Views.roundedBg(this, theme.surfaceContainerHigh, 28));
        root.setPadding(M3Views.dp(this, 20), M3Views.dp(this, 20), M3Views.dp(this, 20), M3Views.dp(this, 16));

        TextView title = new TextView(this);
        title.setText(spec.name);
        title.setTextColor(theme.onSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 19));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPadding(0, 0, 0, M3Views.dp(this, 10));
        root.addView(title);

        root.addView(buildGuideBox(I18n.t(spec.guideKey)));

        final AlertDialog dlg = M3Views.createM3Dialog(this, root, true);

        if (matching.isEmpty()) {
            TextView noAcc = new TextView(this);
            noAcc.setText(I18n.t("sync_no_matching_account"));
            noAcc.setTextColor(theme.onSurfaceVariant);
            noAcc.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 13.5f));
            addSpaced(root, noAcc, 10);
        } else {
            for (final SystemContactsManager.SyncAccount acc : matching) {
                TextView pickBtn = M3Views.filledButton(this, theme,
                        I18n.t("sync_use_account") + ": " + acc.name);
                pickBtn.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        repo.setSyncTargetAccount(acc.name, acc.type);
                        dlg.dismiss();
                        buildUi();
                        Toast.makeText(CloudSyncActivity.this, acc.name, Toast.LENGTH_SHORT).show();
                    }
                });
                addSpaced(root, pickBtn, 8);
            }
        }

        TextView openAcc = M3Views.tonalButton(this, theme, I18n.t("sync_open_android_accounts"));
        openAcc.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openAndroidAccountsSettings(); }
        });
        addSpaced(root, openAcc, 8);

        TextView allAcc = M3Views.tonalButton(this, theme, I18n.t("sync_pick_any_account"));
        allAcc.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                dlg.dismiss();
                showSystemAccountPickerDialog();
            }
        });
        addSpaced(root, allAcc, 8);

        TextView syncNow = M3Views.tonalButton(this, theme, I18n.t("sync_now"));
        syncNow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                dlg.dismiss();
                triggerSystemContactsSync();
            }
        });
        addSpaced(root, syncNow, 12);

        LinearLayout footer = new LinearLayout(this);
        footer.setGravity(Gravity.END);
        TextView closeBtn = M3Views.tonalButton(this, theme, I18n.t("cancel"));
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); }
        });
        footer.addView(closeBtn);
        root.addView(footer);
        dlg.show();
    }

    private void showSystemAccountPickerDialog() {
        final List<SystemContactsManager.SyncAccount> accounts = SystemContactsManager.listAvailableSyncAccounts(this);
        final List<String> labels = new ArrayList<>();
        String localLbl = I18n.t("sync_device_local");
        for (SystemContactsManager.SyncAccount a : accounts) {
            labels.add(a.displayLabel(localLbl));
        }
        M3Views.showSearchIndexPickerDialog(this, theme, I18n.t("sync_target_account"), labels,
                new M3Views.OnIndexSelected() {
                    @Override public void onSelected(int index, String item) {
                        if (index >= 0 && index < accounts.size()) {
                            SystemContactsManager.SyncAccount chosen = accounts.get(index);
                            repo.setSyncTargetAccount(chosen.name, chosen.type);
                            buildUi();
                            Toast.makeText(CloudSyncActivity.this, item, Toast.LENGTH_SHORT).show();
                        }
                    }
                });
    }

    private List<SystemContactsManager.SyncAccount> getMatchingSystemAccounts(CloudSyncManager.ProviderSpec spec) {
        List<SystemContactsManager.SyncAccount> out = new ArrayList<>();
        for (SystemContactsManager.SyncAccount a : SystemContactsManager.listAvailableSyncAccounts(this)) {
            if (spec.matchesAccountType(a.type)) out.add(a);
        }
        return out;
    }

    private void openAndroidAccountsSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_SYNC_SETTINGS));
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_ADD_ACCOUNT));
            } catch (Exception ex) {
                Toast.makeText(this, I18n.t("app_not_installed"), Toast.LENGTH_SHORT).show();
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == SystemContactsManager.REQ_CONTACTS_PERMISSIONS
                && SystemContactsManager.hasAllContactsPermissions(this)) {
            triggerSystemContactsSync();
        }
    }

    private void triggerSystemContactsSync() {
        if (!SystemContactsManager.hasAllContactsPermissions(this)) {
            SystemContactsManager.requestContactsPermissions(this);
            return;
        }
        final AlertDialog progress = M3Views.showProgressDialog(this, theme, I18n.t("sync_now"));
        new Thread(new Runnable() {
            @Override public void run() {
                final int count = SystemContactsManager.syncFromSystem(CloudSyncActivity.this, repo);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        try { if (progress.isShowing()) progress.dismiss(); } catch (Exception ignored) {}
                        if (isFinishing() || isDestroyed()) return;
                        Toast.makeText(CloudSyncActivity.this,
                                I18n.t("sync_complete") + ": " + count, Toast.LENGTH_SHORT).show();
                        buildUi();
                    }
                });
            }
        }).start();
    }

    private interface SyncAction {
        CloudSyncManager.SyncResult run();
    }

    private void runAsyncSync(final String title, final SyncAction action, final boolean isTestOnly) {
        final AlertDialog progress = M3Views.showProgressDialog(this, theme, title);
        new Thread(new Runnable() {
            @Override public void run() {
                final CloudSyncManager.SyncResult res = action.run();
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        try { if (progress.isShowing()) progress.dismiss(); } catch (Exception ignored) {}
                        if (isFinishing() || isDestroyed()) return;
                        buildUi();
                        if (!res.ok) {
                            M3Views.showAlert(CloudSyncActivity.this, theme, title,
                                    I18n.t("sync_failed") + "\n" + res.message);
                        } else if (isTestOnly) {
                            M3Views.showAlert(CloudSyncActivity.this, theme, title,
                                    I18n.t("sync_connection_ok") + "\n" + res.message);
                        } else {
                            String msg = I18n.t("sync_completed")
                                    + "\n" + I18n.t("imported_ok") + ": " + res.importedCount
                                    + "\n" + I18n.t("exported_ok") + ": " + res.uploadedCount;
                            M3Views.showAlert(CloudSyncActivity.this, theme, title, msg);
                        }
                    }
                });
            }
        }).start();
    }

    private void addSpaced(LinearLayout parent, View child, int bottomDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = M3Views.dp(this, bottomDp);
        child.setLayoutParams(lp);
        parent.addView(child);
    }
}
