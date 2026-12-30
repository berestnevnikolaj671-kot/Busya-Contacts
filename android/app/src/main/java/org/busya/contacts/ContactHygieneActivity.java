package org.busya.contacts;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.busya.contacts.data.ContactRepository;
import org.busya.contacts.i18n.I18n;
import org.busya.contacts.model.Contact;
import org.busya.contacts.ui.M3Theme;
import org.busya.contacts.ui.M3Views;

import java.util.List;

/** Contact hygiene hub: fuzzy duplicates, incomplete contacts, phone number formatter. */
public class ContactHygieneActivity extends Activity {
    private ContactRepository repo;
    private M3Theme theme;
    private LinearLayout body;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        I18n.init(this);
        repo = ContactRepository.get(this);
        theme = M3Theme.of(this);
        I18n.applyLayoutDirection(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        M3Theme.applyWindowChrome(this, theme, root);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(M3Views.dp(this, 8), M3Views.dp(this, 8), M3Views.dp(this, 12), M3Views.dp(this, 8));
        ImageView back = M3Views.iconButton(this, R.drawable.ic_arrow_back, theme.onSurface,
                M3Theme.withAlpha(theme.primary, 40), 24, 44);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        top.addView(back);
        TextView title = new TextView(this);
        title.setText(I18n.t("hygiene_title"));
        title.setTextColor(theme.onSurface);
        title.setTextSize(20);
        title.setPadding(M3Views.dp(this, 8), 0, 0, 0);
        top.addView(title);
        root.addView(top);

        ScrollView sv = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int p = M3Views.dp(this, 16);
        body.setPadding(p, p / 2, p, p * 2);
        sv.addView(body);
        root.addView(sv);
        setContentView(root);
        render();
    }

    private void render() {
        body.removeAllViews();

        List<ContactRepository.DuplicatePair> pairs = repo.findAllFuzzyDuplicatePairs();
        body.addView(M3Views.sectionTitle(this, theme, I18n.t("hygiene_duplicates") + " (" + pairs.size() + ")"));
        for (ContactRepository.DuplicatePair dp : pairs) {
            TextView tv = new TextView(this);
            tv.setText(repo.getFullName(dp.primary, false) + "  ≈  " + repo.getFullName(dp.secondary, false)
                    + "\n" + I18n.t(dp.reasonKey));
            tv.setTextColor(theme.onSurface);
            tv.setPadding(0, M3Views.dp(this, 6), 0, M3Views.dp(this, 6));
            body.addView(tv);
        }
        if (!pairs.isEmpty()) {
            TextView merge = M3Views.filledButton(this, theme, I18n.t("hygiene_merge_all"));
            merge.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    int n = repo.mergeAllFuzzyDuplicates();
                    Toast.makeText(ContactHygieneActivity.this, String.valueOf(n), Toast.LENGTH_SHORT).show();
                    render();
                }
            });
            body.addView(merge);
        }

        body.addView(M3Views.sectionTitle(this, theme, I18n.t("hygiene_phones")));
        TextView fmt = M3Views.tonalButton(this, theme, I18n.t("hygiene_format_phones"));
        fmt.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                int n = repo.formatAllPhoneNumbers();
                Toast.makeText(ContactHygieneActivity.this, String.valueOf(n), Toast.LENGTH_SHORT).show();
            }
        });
        body.addView(fmt);

        int incomplete = 0;
        StringBuilder sb = new StringBuilder();
        for (Contact c : repo.getContacts()) {
            if (c.phones.isEmpty() || !repo.hasRealName(c)) {
                incomplete++;
                if (incomplete <= 50) sb.append(repo.getFullName(c, false)).append('\n');
            }
        }
        body.addView(M3Views.sectionTitle(this, theme, I18n.t("hygiene_incomplete") + " (" + incomplete + ")"));
        TextView list = new TextView(this);
        list.setText(sb.toString().trim());
        list.setTextColor(theme.onSurfaceVariant);
        body.addView(list);
    }
}
