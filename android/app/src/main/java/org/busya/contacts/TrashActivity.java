package org.busya.contacts;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.busya.contacts.data.ContactRepository;
import org.busya.contacts.data.SystemContactsManager;
import org.busya.contacts.i18n.I18n;
import org.busya.contacts.model.Contact;
import org.busya.contacts.ui.M3Theme;
import org.busya.contacts.ui.M3Views;

import java.util.ArrayList;
import java.util.List;

public class TrashActivity extends Activity {
    private ContactRepository repo;
    private M3Theme theme;
    private LinearLayout listContainer;
    private boolean skipNextResumeRender = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        I18n.init(this);
        repo = ContactRepository.get(this);
        repo.purgeExpiredTrash();
        skipNextResumeRender = true;
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (skipNextResumeRender) {
            skipNextResumeRender = false;
            return;
        }
        repo.purgeExpiredTrash();
        if (listContainer != null) renderList();
    }

    private void buildUi() {
        theme = M3Theme.of(this);
        I18n.applyLayoutDirection(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        M3Theme.applyWindowChrome(this, theme, root);

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPaddingRelative(M3Views.dp(this, 8), M3Views.dp(this, 8), M3Views.dp(this, 14), M3Views.dp(this, 8));

        ImageView back = M3Views.iconButton(this, R.drawable.ic_arrow_back, theme.onSurface,
                M3Theme.withAlpha(theme.primary, 40), 24, 44);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        topBar.addView(back);

        TextView title = new TextView(this);
        title.setText(I18n.t("trash"));
        title.setTextColor(theme.onSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 20));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        title.setPadding(M3Views.dp(this, 8), 0, M3Views.dp(this, 8), 0);
        topBar.addView(title);

        LinearLayout emptyBtn = M3Views.dangerTonalIconButton(this, theme, R.drawable.ic_delete, I18n.t("empty_trash"));
        emptyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (repo.getTrashContacts().isEmpty()) return;
                M3Views.showConfirm(TrashActivity.this, theme, I18n.t("confirm"),
                        I18n.t("empty_trash") + "?", new Runnable() {
                            @Override public void run() {
                                final List<Long> sysIds = new ArrayList<>();
                                if (repo.isAutoSyncSystem()) {
                                    for (Contact c : repo.getTrashContacts()) {
                                        if (c.systemContactId > 0) sysIds.add(c.systemContactId);
                                    }
                                }
                                repo.emptyTrash();
                                renderList();
                                if (!sysIds.isEmpty()) {
                                    final android.content.Context appCtx = getApplicationContext();
                                    new Thread(new Runnable() {
                                        @Override
                                        public void run() {
                                            for (Long id : sysIds) {
                                                SystemContactsManager.deleteFromSystem(appCtx, id);
                                            }
                                        }
                                    }).start();
                                }
                            }
                        });
            }
        });
        topBar.addView(emptyBtn);
        root.addView(topBar);

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(M3Views.dp(this, 16), M3Views.dp(this, 8), M3Views.dp(this, 16), M3Views.dp(this, 28));

        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        body.addView(listContainer);
        body.addView(M3Views.buildLegalFooter(this, theme));

        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        renderList();
    }

    private void renderList() {
        listContainer.removeAllViews();
        List<Contact> items = repo.getTrashContacts();
        if (items.isEmpty()) {
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER_HORIZONTAL);
            box.setPadding(M3Views.dp(this, 24), M3Views.dp(this, 64), M3Views.dp(this, 24), M3Views.dp(this, 32));

            FrameLayout circle = new FrameLayout(this);
            circle.setBackground(M3Views.roundedBg(this, theme.surfaceContainerHigh, 44));
            circle.setLayoutParams(new LinearLayout.LayoutParams(M3Views.dp(this, 88), M3Views.dp(this, 88)));
            ImageView iv = M3Views.icon(this, R.drawable.ic_delete, theme.onSurfaceVariant, 40);
            FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(M3Views.dp(this, 40), M3Views.dp(this, 40));
            ilp.gravity = Gravity.CENTER;
            circle.addView(iv, ilp);
            box.addView(circle);

            TextView tv = new TextView(this);
            tv.setText(I18n.t("trash_empty"));
            tv.setTextColor(theme.onSurfaceVariant);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 16));
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(0, M3Views.dp(this, 16), 0, 0);
            box.addView(tv);
            listContainer.addView(box);
            return;
        }

        long now = System.currentTimeMillis();
        LinearLayout card = M3Views.card(this, theme);
        for (int i = 0; i < items.size(); i++) {
            final Contact c = items.get(i);
            long elapsedDays = Math.max(0L, (now - c.deletedAt) / 86400_000L);
            long leftDays = Math.max(1L, 30L - elapsedDays);

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPaddingRelative(M3Views.dp(this, 16), M3Views.dp(this, 12), M3Views.dp(this, 10), M3Views.dp(this, 12));

            View av = M3Views.avatarView(this, theme, c, repo, 44);
            ((LinearLayout.LayoutParams) av.getLayoutParams()).setMarginEnd(M3Views.dp(this, 12));
            row.addView(av);

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView nameTv = new TextView(this);
            nameTv.setText(repo.getFullName(c, false));
            nameTv.setTextColor(theme.onSurface);
            nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 16));
            nameTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            col.addView(nameTv);

            TextView subTv = new TextView(this);
            subTv.setText(leftDays + " " + I18n.t("unit_days_short"));
            subTv.setTextColor(theme.onSurfaceVariant);
            subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 12));
            col.addView(subTv);
            row.addView(col);

            ImageView restoreBtn = M3Views.iconButton(this, R.drawable.ic_restore, theme.primary,
                    M3Theme.withAlpha(theme.primary, 35), 22, 42);
            restoreBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    repo.restoreFromTrash(c.id);
                    renderList();
                }
            });
            row.addView(restoreBtn);

            ImageView delBtn = M3Views.iconButton(this, R.drawable.ic_delete, theme.error,
                    M3Theme.withAlpha(theme.error, 35), 22, 42);
            delBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    M3Views.showConfirm(TrashActivity.this, theme, I18n.t("delete_forever"),
                            repo.getFullName(c, false) + "?", new Runnable() {
                                @Override public void run() {
                                    final long sysId = (c.systemContactId > 0 && repo.isAutoSyncSystem())
                                            ? c.systemContactId : -1L;
                                    repo.deleteForever(c.id);
                                    renderList();
                                    if (sysId > 0) {
                                        final android.content.Context appCtx = getApplicationContext();
                                        new Thread(new Runnable() {
                                            @Override
                                            public void run() {
                                                SystemContactsManager.deleteFromSystem(appCtx, sysId);
                                            }
                                        }).start();
                                    }
                                }
                            });
                }
            });
            row.addView(delBtn);

            card.addView(row);
            if (i < items.size() - 1) card.addView(M3Views.divider(this, theme));
        }
        listContainer.addView(card);
    }
}
