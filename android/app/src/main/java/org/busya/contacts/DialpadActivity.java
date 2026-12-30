package org.busya.contacts;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.busya.contacts.data.CallHelper;
import org.busya.contacts.data.ContactRepository;
import org.busya.contacts.i18n.I18n;
import org.busya.contacts.model.Contact;
import org.busya.contacts.ui.M3Theme;
import org.busya.contacts.ui.M3Views;

/** In-app dialpad with contact matching by number and speed dial (long-press 2..9). */
public class DialpadActivity extends Activity {
    private ContactRepository repo;
    private M3Theme theme;
    private final StringBuilder number = new StringBuilder();
    private TextView numberTv, matchTv;
    private Contact matched;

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
        title.setText(I18n.t("dialpad"));
        title.setTextColor(theme.onSurface);
        title.setTextSize(20);
        title.setPadding(M3Views.dp(this, 8), 0, 0, 0);
        top.addView(title);
        root.addView(top);

        numberTv = new TextView(this);
        numberTv.setTextColor(theme.onSurface);
        numberTv.setTextSize(32);
        numberTv.setGravity(Gravity.CENTER);
        numberTv.setPadding(0, M3Views.dp(this, 16), 0, 0);
        root.addView(numberTv);
        matchTv = new TextView(this);
        matchTv.setTextColor(theme.primary);
        matchTv.setTextSize(16);
        matchTv.setGravity(Gravity.CENTER);
        matchTv.setMinHeight(M3Views.dp(this, 32));
        root.addView(matchTv);

        String[][] rows = {{"1", "2", "3"}, {"4", "5", "6"}, {"7", "8", "9"}, {"*", "0", "#"}};
        LinearLayout pad = new LinearLayout(this);
        pad.setOrientation(LinearLayout.VERTICAL);
        pad.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        for (String[] r : rows) {
            LinearLayout row = new LinearLayout(this);
            row.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            for (String k : r) row.addView(key(k));
            pad.addView(row);
        }
        root.addView(pad);

        LinearLayout bottom = new LinearLayout(this);
        bottom.setGravity(Gravity.CENTER);
        bottom.setPadding(0, M3Views.dp(this, 8), 0, M3Views.dp(this, 24));
        ImageView call = M3Views.iconButton(this, R.drawable.ic_call, theme.onPrimary,
                M3Theme.withAlpha(theme.onPrimary, 60), 28, 64);
        call.setBackground(M3Views.roundedBg(this, theme.primary, 32));
        call.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (number.length() == 0) return;
                CallHelper.placeCall(DialpadActivity.this, theme, repo, matched, number.toString(), -1);
            }
        });
        ImageView del = M3Views.iconButton(this, R.drawable.ic_backspace, theme.onSurfaceVariant,
                M3Theme.withAlpha(theme.primary, 40), 28, 64);
        del.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (number.length() > 0) number.deleteCharAt(number.length() - 1);
                refresh();
            }
        });
        del.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) { number.setLength(0); refresh(); return true; }
        });
        bottom.addView(call);
        bottom.addView(del);
        root.addView(bottom);
        setContentView(root);
        refresh();
    }

    private View key(final String k) {
        TextView tv = new TextView(this);
        tv.setText(k);
        tv.setTextSize(28);
        tv.setGravity(Gravity.CENTER);
        tv.setTextColor(theme.onSurface);
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        tv.setBackground(M3Views.rippleBg(this, 0x00000000, M3Theme.withAlpha(theme.primary, 40), 16));
        tv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { number.append(k); refresh(); }
        });
        if (k.length() == 1 && k.charAt(0) >= '2' && k.charAt(0) <= '9') {
            final int digit = k.charAt(0) - '0';
            tv.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) {
                    String id = repo.getSpeedDialContactId(digit);
                    if (id == null || id.isEmpty()) return true;
                    for (Contact c : repo.getContacts()) {
                        if (id.equals(c.id) && !c.phones.isEmpty()) {
                            CallHelper.placeCall(DialpadActivity.this, theme, repo, c, c.phones.get(0).val, -1);
                            break;
                        }
                    }
                    return true;
                }
            });
        }
        return tv;
    }

    private void refresh() {
        numberTv.setText(number.length() == 0 ? "" : CallHelper.formatReadablePhone(number.toString()));
        matched = number.length() >= 3 ? repo.findContactByPhone(number.toString(), false) : null;
        matchTv.setText(matched == null ? "" : repo.getFullName(matched, false));
    }
}
