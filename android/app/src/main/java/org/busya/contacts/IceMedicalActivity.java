package org.busya.contacts;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.busya.contacts.data.CallHelper;
import org.busya.contacts.data.ContactRepository;
import org.busya.contacts.i18n.I18n;
import org.busya.contacts.model.Contact;
import org.busya.contacts.ui.M3Theme;
import org.busya.contacts.ui.M3Views;

import java.util.List;

/** Emergency (ICE) medical card: edits the "Me" contact medical fields and lists ICE contacts. */
public class IceMedicalActivity extends Activity {
    private ContactRepository repo;
    private M3Theme theme;
    private EditText bloodEt, allergiesEt, medsEt, condEt, omsEt;
    private Contact me;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        I18n.init(this);
        repo = ContactRepository.get(this);
        theme = M3Theme.of(this);
        I18n.applyLayoutDirection(this);
        me = repo.getOrCreateMeContact();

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
        title.setText(I18n.t("ice_medical_title"));
        title.setTextColor(theme.onSurface);
        title.setTextSize(20);
        title.setPadding(M3Views.dp(this, 8), 0, 0, 0);
        top.addView(title);
        root.addView(top);

        ScrollView sv = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int p = M3Views.dp(this, 16);
        body.setPadding(p, p / 2, p, p * 2);

        bloodEt = field(body, "blood_type", me.bloodType);
        allergiesEt = field(body, "allergies", me.allergies);
        medsEt = field(body, "medications", me.medications);
        condEt = field(body, "medical_conditions", me.medicalConditions);
        omsEt = field(body, "oms_policy", me.omsPolicy);

        TextView save = M3Views.filledButton(this, theme, I18n.t("save"));
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                me.bloodType = bloodEt.getText().toString().trim();
                me.allergies = allergiesEt.getText().toString().trim();
                me.medications = medsEt.getText().toString().trim();
                me.medicalConditions = condEt.getText().toString().trim();
                me.omsPolicy = omsEt.getText().toString().trim();
                repo.upsertContact(me);
                finish();
            }
        });
        body.addView(save);

        body.addView(M3Views.sectionTitle(this, theme, I18n.t("ice_contacts")));
        List<Contact> ice = repo.getIceEmergencyContacts();
        if (ice.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(I18n.t("ice_no_contacts"));
            empty.setTextColor(theme.onSurfaceVariant);
            body.addView(empty);
        }
        for (final Contact c : ice) {
            LinearLayout row = M3Views.card(this, theme);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView name = new TextView(this);
            name.setText(repo.getFullName(c, false));
            name.setTextColor(theme.onSurface);
            name.setTextSize(16);
            name.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(name);
            if (!c.phones.isEmpty()) {
                final String ph = c.phones.get(0).val;
                ImageView call = M3Views.iconButton(this, R.drawable.ic_call, theme.primary,
                        M3Theme.withAlpha(theme.primary, 40), 24, 44);
                call.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        CallHelper.placeCall(IceMedicalActivity.this, theme, repo, c, ph, -1);
                    }
                });
                row.addView(call);
            }
            body.addView(row);
        }
        sv.addView(body);
        root.addView(sv);
        setContentView(root);
    }

    private EditText field(LinearLayout parent, String key, String value) {
        EditText et = M3Views.outlinedInput(this, theme, I18n.t(key));
        et.setText(value);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = M3Views.dp(this, 10);
        et.setLayoutParams(lp);
        parent.addView(et);
        return et;
    }
}
