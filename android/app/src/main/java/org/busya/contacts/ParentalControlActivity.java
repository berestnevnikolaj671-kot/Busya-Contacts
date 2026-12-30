package org.busya.contacts;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.role.RoleManager;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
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
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.busya.contacts.data.ContactRepository;
import org.busya.contacts.data.ParentalControlManager;
import org.busya.contacts.i18n.I18n;
import org.busya.contacts.model.Contact;
import org.busya.contacts.ui.M3Theme;
import org.busya.contacts.ui.M3Views;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Parental Control settings screen.
 * Protected by password (if configured) so children cannot disable or weaken restrictions.
 */
public class ParentalControlActivity extends Activity {
    private static final int REQ_CALL_SCREENING_ROLE = 6101;
    private static final int REQ_OUTGOING_PERM = 6102;

    private ContactRepository repo;
    private M3Theme theme;
    private boolean unlocked = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        I18n.init(this);
        repo = ContactRepository.get(this);
        theme = M3Theme.of(this);
        I18n.applyLayoutDirection(this);

        if (savedInstanceState != null) {
            unlocked = savedInstanceState.getBoolean("pc_unlocked", false);
        }
        if (!ParentalControlManager.hasPassword(this)) {
            unlocked = true;
        }

        if (!unlocked) {
            LinearLayout blank = new LinearLayout(this);
            M3Theme.applyWindowChrome(this, theme, blank);
            setContentView(blank);
            promptPasswordToEnter();
        } else {
            buildUi();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean("pc_unlocked", unlocked);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_CALL_SCREENING_ROLE && unlocked) {
            buildUi();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_OUTGOING_PERM && unlocked) {
            buildUi();
        }
    }

    private void promptPasswordToEnter() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(M3Views.roundedBg(this, theme.surfaceContainerHigh, 28));
        root.setPadding(M3Views.dp(this, 22), M3Views.dp(this, 20), M3Views.dp(this, 22), M3Views.dp(this, 16));

        TextView title = new TextView(this);
        title.setText(I18n.t("pc_title"));
        title.setTextColor(theme.onSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 19));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPadding(0, 0, 0, M3Views.dp(this, 6));
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText(I18n.t("pc_enter_password_prompt"));
        sub.setTextColor(theme.onSurfaceVariant);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 13.5f));
        sub.setPadding(0, 0, 0, M3Views.dp(this, 12));
        root.addView(sub);

        final EditText pwdEt = M3Views.outlinedInput(this, theme, I18n.t("pc_password_hint"));
        pwdEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        root.addView(pwdEt);

        final AlertDialog dlg = M3Views.createM3Dialog(this, root, false);
        dlg.setOnCancelListener(new DialogInterface.OnCancelListener() {
            @Override public void onCancel(DialogInterface dialog) {
                if (!unlocked) finish();
            }
        });

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.END);
        actions.setPadding(0, M3Views.dp(this, 14), 0, 0);

        TextView cancel = M3Views.tonalButton(this, theme, I18n.t("cancel"));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMarginEnd(M3Views.dp(this, 8));
        cancel.setLayoutParams(clp);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                dlg.dismiss();
                finish();
            }
        });
        actions.addView(cancel);

        TextView ok = M3Views.filledButton(this, theme, I18n.t("unlock"));
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (ParentalControlManager.verifyPassword(ParentalControlActivity.this, pwdEt.getText().toString())) {
                    unlocked = true;
                    dlg.dismiss();
                    buildUi();
                } else {
                    Toast.makeText(ParentalControlActivity.this, I18n.t("wrong_password"), Toast.LENGTH_SHORT).show();
                }
            }
        });
        actions.addView(ok);
        root.addView(actions);
        dlg.show();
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
        title.setText(I18n.t("pc_title"));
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

        // 1. Master switch + Password protection
        LinearLayout mainCard = M3Views.card(this, theme);
        final boolean enabled = ParentalControlManager.isEnabled(this);
        mainCard.addView(buildSwitchRow(I18n.t("pc_enable"), I18n.t("pc_enable_sub"), enabled,
                new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean checked) {
                        ParentalControlManager.setEnabled(ParentalControlActivity.this, checked);
                        buildUi();
                    }
                }));
        mainCard.addView(M3Views.divider(this, theme));

        boolean hasPwd = ParentalControlManager.hasPassword(this);
        mainCard.addView(buildActionRow(R.drawable.ic_lock,
                hasPwd ? I18n.t("pc_change_password") : I18n.t("pc_set_password"),
                hasPwd ? I18n.t("pc_password_active") : I18n.t("pc_password_sub"),
                hasPwd, new View.OnClickListener() {
                    @Override public void onClick(View v) { showSetPasswordDialog(); }
                }));
        if (hasPwd) {
            mainCard.addView(M3Views.divider(this, theme));
            mainCard.addView(buildActionRow(R.drawable.ic_delete, I18n.t("pc_remove_password"),
                    "", false, new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            ParentalControlManager.clearPassword(ParentalControlActivity.this);
                            buildUi();
                            Toast.makeText(ParentalControlActivity.this, I18n.t("done"), Toast.LENGTH_SHORT).show();
                        }
                    }));
        }
        body.addView(mainCard);

        // 2. Contacts Restrictions
        body.addView(M3Views.sectionTitle(this, theme, I18n.t("pc_section_contacts")));
        LinearLayout contactsCard = M3Views.card(this, theme);
        contactsCard.addView(buildSwitchRow(I18n.t("pc_restrict_add"), I18n.t("pc_restrict_add_sub"),
                ParentalControlManager.isRestrictAddContacts(this),
                new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean checked) {
                        ParentalControlManager.setRestrictAddContacts(ParentalControlActivity.this, checked);
                    }
                }));
        contactsCard.addView(M3Views.divider(this, theme));
        int protectedCount = ParentalControlManager.getProtectedDeleteIds(this).size();
        contactsCard.addView(buildActionRow(R.drawable.ic_shield, I18n.t("pc_protect_delete"),
                I18n.t("pc_protect_delete_count") + ": " + protectedCount,
                protectedCount > 0, new View.OnClickListener() {
                    @Override public void onClick(View v) { showProtectedContactsPicker(); }
                }));
        body.addView(contactsCard);

        // 3. Call Restrictions (101, 102, 103, 104, 112 ALWAYS allowed)
        body.addView(M3Views.sectionTitle(this, theme, I18n.t("pc_section_calls")));
        LinearLayout callsCard = M3Views.card(this, theme);

        final boolean restrictCalls = ParentalControlManager.isRestrictUnknownCalls(this);
        callsCard.addView(buildSwitchRow(I18n.t("pc_restrict_calls"), I18n.t("pc_emergency_always"),
                restrictCalls, new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean checked) {
                        ParentalControlManager.setRestrictUnknownCalls(ParentalControlActivity.this, checked);
                        buildUi();
                    }
                }));

        if (restrictCalls) {
            String level = ParentalControlManager.getCallBlockLevel(this);
            boolean isApp = ParentalControlManager.LEVEL_APP.equals(level);
            boolean isSys = ParentalControlManager.LEVEL_SYSTEM.equals(level);

            callsCard.addView(M3Views.divider(this, theme));
            callsCard.addView(buildActionRow(isApp ? R.drawable.ic_check_circle : R.drawable.ic_dialpad,
                    I18n.t("pc_level_app"), I18n.t("pc_level_app_sub"), isApp,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            ParentalControlManager.setCallBlockLevel(ParentalControlActivity.this, ParentalControlManager.LEVEL_APP);
                            buildUi();
                        }
                    }));

            callsCard.addView(M3Views.divider(this, theme));
            callsCard.addView(buildActionRow(isSys ? R.drawable.ic_check_circle : R.drawable.ic_shield,
                    I18n.t("pc_level_system"), I18n.t("pc_level_system_sub"), isSys,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            ParentalControlManager.setCallBlockLevel(ParentalControlActivity.this, ParentalControlManager.LEVEL_SYSTEM);
                            buildUi();
                        }
                    }));

            if (isSys) {
                callsCard.addView(M3Views.divider(this, theme));
                LinearLayout sysSetup = new LinearLayout(this);
                sysSetup.setOrientation(LinearLayout.VERTICAL);
                sysSetup.setPadding(M3Views.dp(this, 16), M3Views.dp(this, 12), M3Views.dp(this, 16), M3Views.dp(this, 14));

                boolean hasRole = isCallScreeningRoleHeld();
                TextView roleBtn = hasRole
                        ? M3Views.tonalButton(this, theme, I18n.t("pc_role_granted"))
                        : M3Views.filledButton(this, theme, I18n.t("pc_grant_screening_role"));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.bottomMargin = M3Views.dp(this, 8);
                roleBtn.setLayoutParams(rlp);
                roleBtn.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { requestCallScreeningRole(); }
                });
                sysSetup.addView(roleBtn);

                boolean hasOutPerm = checkSelfPermission(Manifest.permission.PROCESS_OUTGOING_CALLS) == PackageManager.PERMISSION_GRANTED
                        && checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED;
                TextView permBtn = hasOutPerm
                        ? M3Views.tonalButton(this, theme, I18n.t("pc_outgoing_perm_granted"))
                        : M3Views.filledButton(this, theme, I18n.t("pc_grant_outgoing_perm"));
                permBtn.setLayoutParams(new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                permBtn.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        requestPermissions(new String[]{
                                Manifest.permission.PROCESS_OUTGOING_CALLS,
                                Manifest.permission.READ_PHONE_STATE
                        }, REQ_OUTGOING_PERM);
                    }
                });
                sysSetup.addView(permBtn);
                callsCard.addView(sysSetup);
            }
        }
        body.addView(callsCard);

        // Emergency numbers reminder pill
        LinearLayout emCard = new LinearLayout(this);
        emCard.setOrientation(LinearLayout.HORIZONTAL);
        emCard.setGravity(Gravity.CENTER_VERTICAL);
        emCard.setBackground(M3Views.roundedBg(this, theme.secondaryContainer, 18));
        emCard.setPadding(M3Views.dp(this, 14), M3Views.dp(this, 12), M3Views.dp(this, 14), M3Views.dp(this, 12));
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.topMargin = M3Views.dp(this, 14);
        emCard.setLayoutParams(elp);
        ImageView emIv = M3Views.icon(this, R.drawable.ic_medical, theme.onSecondaryContainer, 20);
        ((LinearLayout.LayoutParams) emIv.getLayoutParams()).setMarginEnd(M3Views.dp(this, 10));
        emCard.addView(emIv);
        TextView emTv = new TextView(this);
        emTv.setText(I18n.t("pc_emergency_always"));
        emTv.setTextColor(theme.onSecondaryContainer);
        emTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 13.5f));
        emCard.addView(emTv);
        body.addView(emCard);

        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    private boolean isCallScreeningRoleHeld() {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                RoleManager rm = (RoleManager) getSystemService(ROLE_SERVICE);
                return rm != null && rm.isRoleHeld(RoleManager.ROLE_CALL_SCREENING);
            } catch (Exception ignored) {}
        }
        return false;
    }

    private void requestCallScreeningRole() {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                RoleManager rm = (RoleManager) getSystemService(ROLE_SERVICE);
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) {
                    startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING), REQ_CALL_SCREENING_ROLE);
                    return;
                }
            } catch (Exception ignored) {}
        }
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
        } catch (Exception e) {
            Toast.makeText(this, I18n.t("app_not_installed"), Toast.LENGTH_SHORT).show();
        }
    }

    private void showSetPasswordDialog() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(M3Views.roundedBg(this, theme.surfaceContainerHigh, 28));
        root.setPadding(M3Views.dp(this, 22), M3Views.dp(this, 20), M3Views.dp(this, 22), M3Views.dp(this, 16));

        TextView title = new TextView(this);
        title.setText(I18n.t("pc_set_password"));
        title.setTextColor(theme.onSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 19));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPadding(0, 0, 0, M3Views.dp(this, 12));
        root.addView(title);

        final EditText p1 = M3Views.outlinedInput(this, theme, I18n.t("pc_password_hint"));
        p1.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp1.bottomMargin = M3Views.dp(this, 10);
        p1.setLayoutParams(lp1);
        root.addView(p1);

        final EditText p2 = M3Views.outlinedInput(this, theme, I18n.t("card_pin_confirm_hint"));
        p2.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        root.addView(p2);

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

        TextView save = M3Views.filledButton(this, theme, I18n.t("save"));
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String a = p1.getText().toString().trim();
                String b = p2.getText().toString().trim();
                if (a.length() < 4) {
                    Toast.makeText(ParentalControlActivity.this, I18n.t("card_pin_too_short"), Toast.LENGTH_SHORT).show();
                    return;
                }
                if (!a.equals(b)) {
                    Toast.makeText(ParentalControlActivity.this, I18n.t("card_pin_mismatch"), Toast.LENGTH_SHORT).show();
                    return;
                }
                ParentalControlManager.setPassword(ParentalControlActivity.this, a);
                unlocked = true;
                dlg.dismiss();
                buildUi();
                Toast.makeText(ParentalControlActivity.this, I18n.t("done"), Toast.LENGTH_SHORT).show();
            }
        });
        actions.addView(save);
        root.addView(actions);
        dlg.show();
    }

    private void showProtectedContactsPicker() {
        List<Contact> all = repo.getActiveContacts(false);
        repo.sortContacts(all);
        final Set<String> selected = new HashSet<>(ParentalControlManager.getProtectedDeleteIds(this));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(M3Views.roundedBg(this, theme.surfaceContainerHigh, 28));
        root.setPadding(M3Views.dp(this, 20), M3Views.dp(this, 20), M3Views.dp(this, 20), M3Views.dp(this, 16));

        TextView title = new TextView(this);
        title.setText(I18n.t("pc_protect_delete"));
        title.setTextColor(theme.onSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 19));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPadding(0, 0, 0, M3Views.dp(this, 10));
        root.addView(title);

        int screenH = getResources().getDisplayMetrics().heightPixels;
        int maxH = Math.max(M3Views.dp(this, 160), Math.min(M3Views.dp(this, 360), (int) (screenH * 0.48f)));
        ScrollView sv = new ScrollView(this);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxH));
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);

        if (all.isEmpty()) {
            TextView emp = new TextView(this);
            emp.setText(I18n.t("nothing_found"));
            emp.setTextColor(theme.onSurfaceVariant);
            emp.setGravity(Gravity.CENTER);
            emp.setPadding(0, M3Views.dp(this, 20), 0, M3Views.dp(this, 20));
            list.addView(emp);
        } else {
            for (final Contact c : all) {
                CheckBox cb = new CheckBox(this);
                String name = repo.getFullName(c, false);
                if (!c.phones.isEmpty()) name += " (" + c.phones.get(0).val + ")";
                cb.setText(name);
                cb.setTextColor(theme.onSurface);
                cb.setChecked(selected.contains(c.id));
                cb.setPadding(M3Views.dp(this, 8), M3Views.dp(this, 8), M3Views.dp(this, 8), M3Views.dp(this, 8));
                cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        if (isChecked) selected.add(c.id);
                        else selected.remove(c.id);
                    }
                });
                list.addView(cb);
            }
        }
        sv.addView(list);
        root.addView(sv);

        final AlertDialog dlg = M3Views.createM3Dialog(this, root, false);
        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.END);
        actions.setPadding(0, M3Views.dp(this, 12), 0, 0);

        TextView cancel = M3Views.tonalButton(this, theme, I18n.t("cancel"));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMarginEnd(M3Views.dp(this, 8));
        cancel.setLayoutParams(clp);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); }
        });
        actions.addView(cancel);

        TextView save = M3Views.filledButton(this, theme, I18n.t("save"));
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                ParentalControlManager.setProtectedDeleteIds(ParentalControlActivity.this, selected);
                dlg.dismiss();
                buildUi();
            }
        });
        actions.addView(save);
        root.addView(actions);
        dlg.show();
    }

    private LinearLayout buildSwitchRow(String titleText, String subText, boolean checked,
                                        CompoundButton.OnCheckedChangeListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(M3Views.dp(this, 16), M3Views.dp(this, 12), M3Views.dp(this, 14), M3Views.dp(this, 12));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tv = new TextView(this);
        tv.setText(titleText);
        tv.setTextColor(theme.onSurface);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 15));
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        col.addView(tv);

        if (subText != null && !subText.isEmpty()) {
            TextView sub = new TextView(this);
            sub.setText(subText);
            sub.setTextColor(theme.onSurfaceVariant);
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 12.5f));
            sub.setPadding(0, M3Views.dp(this, 2), M3Views.dp(this, 8), 0);
            col.addView(sub);
        }
        row.addView(col);

        Switch sw = new Switch(this);
        sw.setChecked(checked);
        sw.setOnCheckedChangeListener(listener);
        row.addView(sw);
        return row;
    }

    private LinearLayout buildActionRow(int iconRes, String titleText, String subText,
                                        boolean highlight, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(M3Views.dp(this, 16), M3Views.dp(this, 13), M3Views.dp(this, 12), M3Views.dp(this, 13));
        row.setBackground(M3Views.rippleBg(this, 0x00000000, M3Theme.withAlpha(theme.primary, 30), 14));

        ImageView iv = M3Views.icon(this, iconRes, highlight ? theme.primary : theme.onSurfaceVariant, 22);
        ((LinearLayout.LayoutParams) iv.getLayoutParams()).setMarginEnd(M3Views.dp(this, 12));
        row.addView(iv);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tv = new TextView(this);
        tv.setText(titleText);
        tv.setTextColor(highlight ? theme.primary : theme.onSurface);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 15));
        tv.setTypeface(Typeface.create("sans-serif-medium", highlight ? Typeface.BOLD : Typeface.NORMAL));
        col.addView(tv);

        if (subText != null && !subText.isEmpty()) {
            TextView sub = new TextView(this);
            sub.setText(subText);
            sub.setTextColor(theme.onSurfaceVariant);
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 12.5f));
            sub.setPadding(0, M3Views.dp(this, 2), 0, 0);
            col.addView(sub);
        }
        row.addView(col);

        ImageView chev = M3Views.icon(this, R.drawable.ic_chevron_right, theme.onSurfaceVariant, 20);
        row.addView(chev);
        row.setOnClickListener(onClick);
        return row;
    }
}
