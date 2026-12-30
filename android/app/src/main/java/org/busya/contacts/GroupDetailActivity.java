package org.busya.contacts;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.busya.contacts.data.ContactRepository;
import org.busya.contacts.data.ReferenceData;
import org.busya.contacts.i18n.I18n;
import org.busya.contacts.model.Contact;
import org.busya.contacts.ui.M3Theme;
import org.busya.contacts.ui.M3Views;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class GroupDetailActivity extends Activity {
    private ContactRepository repo;
    private M3Theme theme;
    private String groupName;
    private TextView titleTv;
    private LinearLayout listContainer;
    private boolean skipNextResumeRender = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        I18n.init(this);
        repo = ContactRepository.get(this);
        if (savedInstanceState != null && savedInstanceState.containsKey("group_name")) {
            groupName = savedInstanceState.getString("group_name");
        } else {
            groupName = getIntent().getStringExtra("group_name");
        }
        if (groupName == null || groupName.isEmpty()) {
            finish();
            return;
        }
        skipNextResumeRender = true;
        buildUi();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (groupName != null) {
            outState.putString("group_name", groupName);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (skipNextResumeRender) {
            skipNextResumeRender = false;
            return;
        }
        if (listContainer != null) renderMembers();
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
        topBar.setPaddingRelative(M3Views.dp(this, 8), M3Views.dp(this, 8), M3Views.dp(this, 12), M3Views.dp(this, 8));

        ImageView back = M3Views.iconButton(this, R.drawable.ic_arrow_back, theme.onSurface,
                M3Theme.withAlpha(theme.primary, 40), 24, 44);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        topBar.addView(back);

        titleTv = new TextView(this);
        titleTv.setText(ReferenceData.localizeLabel(groupName));
        titleTv.setTextColor(theme.onSurface);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 20));
        titleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        titleTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        titleTv.setPadding(M3Views.dp(this, 8), 0, M3Views.dp(this, 8), 0);
        topBar.addView(titleTv);

        ImageView editBtn = M3Views.iconButton(this, R.drawable.ic_edit, theme.onSurface,
                M3Theme.withAlpha(theme.primary, 40), 22, 44);
        editBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { promptRenameGroup(); }
        });
        topBar.addView(editBtn);

        ImageView delBtn = M3Views.iconButton(this, R.drawable.ic_delete, theme.error,
                M3Theme.withAlpha(theme.error, 40), 22, 44);
        delBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                M3Views.showConfirm(GroupDetailActivity.this, theme, I18n.t("delete"),
                        ReferenceData.localizeLabel(groupName) + "?", new Runnable() {
                            @Override public void run() {
                                repo.deleteGroup(groupName);
                                finish();
                            }
                        });
            }
        });
        topBar.addView(delBtn);
        root.addView(topBar);

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(M3Views.dp(this, 16), M3Views.dp(this, 8), M3Views.dp(this, 16), M3Views.dp(this, 24));

        // Action Buttons
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, 0, 0, M3Views.dp(this, 14));

        LinearLayout manageBtn = M3Views.filledIconButton(this, theme, R.drawable.ic_add, I18n.t("manage_members"));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.setMarginEnd(M3Views.dp(this, 10));
        manageBtn.setLayoutParams(mlp);
        manageBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showMemberPicker(); }
        });
        actions.addView(manageBtn);

        LinearLayout clearBtn = M3Views.dangerTonalIconButton(this, theme, R.drawable.ic_delete, I18n.t("clear_group"));
        clearBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                M3Views.showConfirm(GroupDetailActivity.this, theme, I18n.t("confirm"),
                        I18n.t("clear_group") + "?", new Runnable() {
                            @Override public void run() {
                                repo.clearGroupMembers(groupName);
                                renderMembers();
                            }
                        });
            }
        });
        actions.addView(clearBtn);
        body.addView(actions);

        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        body.addView(listContainer);

        body.addView(M3Views.buildLegalFooter(this, theme));
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        renderMembers();
    }

    private void promptRenameGroup() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(M3Views.roundedBg(this, theme.surfaceContainerHigh, 28));
        root.setPadding(M3Views.dp(this, 24), M3Views.dp(this, 22), M3Views.dp(this, 24), M3Views.dp(this, 18));

        TextView title = new TextView(this);
        title.setText(I18n.t("rename_group"));
        title.setTextColor(theme.onSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 19));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPadding(0, 0, 0, M3Views.dp(this, 12));
        root.addView(title);

        final EditText et = M3Views.outlinedInput(this, theme, I18n.t("group_name_hint"));
        et.setText(groupName);
        et.setSelection(et.getText().length());
        root.addView(et);

        final AlertDialog dlg = M3Views.createM3Dialog(this, root, true);

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.END);
        actions.setPadding(0, M3Views.dp(this, 8), 0, 0);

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
                String n = et.getText().toString().trim();
                if (!n.isEmpty()) {
                    groupName = repo.renameGroup(groupName, n);
                    if (titleTv != null) titleTv.setText(ReferenceData.localizeLabel(groupName));
                    renderMembers();
                    dlg.dismiss();
                }
            }
        });
        actions.addView(save);
        root.addView(actions);
        dlg.show();
    }

    private void renderMembers() {
        listContainer.removeAllViews();
        List<Contact> members = new ArrayList<>();
        for (Contact c : repo.getContacts()) {
            if (c.groups.contains(groupName)) members.add(c);
        }
        repo.sortContacts(members);

        if (members.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(I18n.t("no_contacts"));
            empty.setTextColor(theme.onSurfaceVariant);
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 15));
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, M3Views.dp(this, 48), 0, M3Views.dp(this, 48));
            listContainer.addView(empty);
            return;
        }

        LinearLayout card = M3Views.card(this, theme);
        for (int i = 0; i < members.size(); i++) {
            final Contact c = members.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPaddingRelative(M3Views.dp(this, 16), M3Views.dp(this, 12), M3Views.dp(this, 12), M3Views.dp(this, 12));
            row.setBackground(M3Views.rippleBg(this, 0x00000000, M3Theme.withAlpha(theme.primary, 30), 0));

            View av = M3Views.avatarView(this, theme, c, repo, 42);
            ((LinearLayout.LayoutParams) av.getLayoutParams()).setMarginEnd(M3Views.dp(this, 12));
            row.addView(av);

            TextView name = new TextView(this);
            name.setText(repo.getFullName(c, false));
            name.setTextColor(theme.onSurface);
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 16));
            name.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(name);

            FrameLayout remBox = new FrameLayout(this);
            remBox.setBackground(M3Views.rippleBg(this, theme.errorContainer, M3Theme.withAlpha(theme.onErrorContainer, 40), 16));
            remBox.setLayoutParams(new LinearLayout.LayoutParams(M3Views.dp(this, 32), M3Views.dp(this, 32)));
            ImageView remIv = M3Views.icon(this, R.drawable.ic_remove, theme.onErrorContainer, 18);
            FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(M3Views.dp(this, 18), M3Views.dp(this, 18));
            rlp.gravity = Gravity.CENTER;
            remBox.addView(remIv, rlp);
            remBox.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    c.groups.remove(groupName);
                    repo.upsertContact(c);
                    renderMembers();
                }
            });
            row.addView(remBox);

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent intent = new Intent(GroupDetailActivity.this, ContactDetailActivity.class);
                    intent.putExtra("contact_id", c.id);
                    startActivity(intent);
                }
            });

            card.addView(row);
            if (i < members.size() - 1) card.addView(M3Views.divider(this, theme));
        }
        listContainer.addView(card);
    }

    private void showMemberPicker() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(M3Views.roundedBg(this, theme.surfaceContainerHigh, 28));
        root.setPadding(M3Views.dp(this, 22), M3Views.dp(this, 20), M3Views.dp(this, 22), M3Views.dp(this, 16));

        TextView title = new TextView(this);
        title.setText(ReferenceData.localizeLabel(groupName));
        title.setTextColor(theme.onSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 19));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPadding(0, 0, 0, M3Views.dp(this, 12));
        root.addView(title);

        final EditText searchEt = M3Views.outlinedInput(this, theme, I18n.t("search_hint"));
        root.addView(searchEt);

        int screenH = getResources().getDisplayMetrics().heightPixels;
        int maxListH = Math.max(M3Views.dp(this, 150), Math.min(M3Views.dp(this, 300), (int) (screenH * 0.42f)));
        ScrollView sv = new ScrollView(this);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxListH));
        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        root.addView(sv);

        final List<Contact> all = repo.getContacts();
        repo.sortContacts(all);
        final Set<String> selectedIds = new HashSet<>();
        for (Contact c : all) {
            if (c.groups.contains(groupName)) selectedIds.add(c.id);
        }

        final Runnable renderChecklist = new Runnable() {
            @Override
            public void run() {
                list.removeAllViews();
                if (all.isEmpty()) {
                    TextView empty = new TextView(GroupDetailActivity.this);
                    empty.setText(I18n.t("no_contacts"));
                    empty.setTextColor(theme.onSurfaceVariant);
                    list.addView(empty);
                    return;
                }
                String q = searchEt.getText().toString().trim().toLowerCase();
                int shown = 0;
                for (final Contact c : all) {
                    String fullName = repo.getFullName(c, false);
                    if (!q.isEmpty() && !fullName.toLowerCase().contains(q)) continue;
                    shown++;
                    CheckBox cb = new CheckBox(GroupDetailActivity.this);
                    cb.setText("  " + fullName);
                    cb.setTextColor(theme.onSurface);
                    cb.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(GroupDetailActivity.this, 15));
                    cb.setChecked(selectedIds.contains(c.id));
                    cb.setPadding(0, M3Views.dp(GroupDetailActivity.this, 8), 0, M3Views.dp(GroupDetailActivity.this, 8));
                    cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                        @Override
                        public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                            if (isChecked) selectedIds.add(c.id);
                            else selectedIds.remove(c.id);
                        }
                    });
                    list.addView(cb);
                }
                if (shown == 0) {
                    TextView empty = new TextView(GroupDetailActivity.this);
                    empty.setText(I18n.t("nothing_found"));
                    empty.setTextColor(theme.onSurfaceVariant);
                    empty.setPadding(0, M3Views.dp(GroupDetailActivity.this, 18), 0, M3Views.dp(GroupDetailActivity.this, 18));
                    list.addView(empty);
                }
            }
        };

        renderChecklist.run();
        searchEt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { renderChecklist.run(); }
            @Override public void afterTextChanged(Editable s) {}
        });

        final AlertDialog dlg = M3Views.createM3Dialog(this, root, false);

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.END);
        actions.setPadding(0, M3Views.dp(this, 12), 0, 0);

        TextView cancel = M3Views.tonalButton(this, theme, I18n.t("cancel"));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMarginEnd(M3Views.dp(this, 10));
        cancel.setLayoutParams(clp);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); }
        });
        actions.addView(cancel);

        TextView done = M3Views.filledButton(this, theme, I18n.t("done"));
        done.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                repo.setGroupMembersBatch(groupName, selectedIds);
                renderMembers();
                dlg.dismiss();
            }
        });
        actions.addView(done);
        root.addView(actions);
        dlg.show();
    }
}
