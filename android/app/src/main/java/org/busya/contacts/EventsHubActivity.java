package org.busya.contacts;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import org.busya.contacts.data.BirthdayReminderReceiver;
import org.busya.contacts.data.ContactRepository;
import org.busya.contacts.i18n.I18n;
import org.busya.contacts.model.Contact;
import org.busya.contacts.ui.M3Theme;
import org.busya.contacts.ui.M3Views;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class EventsHubActivity extends Activity {
    private ContactRepository repo;
    private M3Theme theme;
    private boolean skipNextResumeBuild = false;

    private static class EventEntry {
        Contact contact;
        String label;
        String rawDate;
        int daysUntil;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        I18n.init(this);
        repo = ContactRepository.get(this);
        skipNextResumeBuild = true;
        buildUi();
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

    private void buildUi() {
        theme = M3Theme.of(this);
        I18n.applyLayoutDirection(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        M3Theme.applyWindowChrome(this, theme, root);

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(M3Views.dp(this, 8), M3Views.dp(this, 8), M3Views.dp(this, 16), M3Views.dp(this, 8));

        ImageView back = M3Views.iconButton(this, R.drawable.ic_arrow_back, theme.onSurface,
                M3Theme.withAlpha(theme.primary, 40), 24, 44);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        topBar.addView(back);

        TextView title = new TextView(this);
        title.setText(I18n.t("events_hub"));
        title.setTextColor(theme.onSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 20));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPadding(M3Views.dp(this, 8), 0, 0, 0);
        topBar.addView(title);
        root.addView(topBar);

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(M3Views.dp(this, 16), M3Views.dp(this, 8), M3Views.dp(this, 16), M3Views.dp(this, 28));

        // Notification Reminder Switch Card
        LinearLayout remCard = M3Views.card(this, theme);
        LinearLayout remRow = new LinearLayout(this);
        remRow.setOrientation(LinearLayout.HORIZONTAL);
        remRow.setGravity(Gravity.CENTER_VERTICAL);
        remRow.setPadding(M3Views.dp(this, 16), M3Views.dp(this, 12), M3Views.dp(this, 16), M3Views.dp(this, 12));

        ImageView cakeIv = M3Views.icon(this, R.drawable.ic_cake, theme.primary, 22);
        ((LinearLayout.LayoutParams) cakeIv.getLayoutParams()).setMarginEnd(M3Views.dp(this, 12));
        remRow.addView(cakeIv);

        TextView remTv = new TextView(this);
        remTv.setText(I18n.t("birthday_reminders"));
        remTv.setTextColor(theme.onSurface);
        remTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 15));
        remTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        remRow.addView(remTv);

        Switch sw = new Switch(this);
        sw.setChecked(repo.isBirthdayRemindersEnabled());
        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                repo.setBirthdayRemindersEnabled(isChecked);
                if (isChecked) {
                    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 7710);
                    }
                    BirthdayReminderReceiver.scheduleDailyCheck(EventsHubActivity.this);
                } else {
                    BirthdayReminderReceiver.cancelDailyCheck(EventsHubActivity.this);
                }
            }
        });
        remRow.addView(sw);
        remCard.addView(remRow);
        body.addView(remCard);

        List<EventEntry> todayList = new ArrayList<>();
        List<EventEntry> upcomingList = new ArrayList<>();
        List<EventEntry> allList = new ArrayList<>();

        for (Contact c : repo.getContacts()) {
            collectEvent(c, I18n.t("dob"), c.dob, todayList, upcomingList, allList);
            for (Contact.TypedValue ev : c.events) {
                collectEvent(c, org.busya.contacts.data.ReferenceData.localizeLabel(ev.type), ev.val, todayList, upcomingList, allList);
            }
        }

        Comparator<EventEntry> cmp = new Comparator<EventEntry>() {
            @Override public int compare(EventEntry a, EventEntry b) {
                return Integer.compare(a.daysUntil, b.daysUntil);
            }
        };
        Collections.sort(upcomingList, cmp);
        Collections.sort(allList, cmp);

        if (!todayList.isEmpty()) {
            body.addView(M3Views.sectionTitle(this, theme, I18n.t("today_events")));
            body.addView(buildEventsCard(todayList, true));
        }
        if (!upcomingList.isEmpty()) {
            body.addView(M3Views.sectionTitle(this, theme, I18n.t("upcoming_events")));
            body.addView(buildEventsCard(upcomingList, false));
        }
        body.addView(M3Views.sectionTitle(this, theme, I18n.t("all_events")));
        if (allList.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(I18n.t("nothing_found"));
            empty.setTextColor(theme.onSurfaceVariant);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, M3Views.dp(this, 36), 0, M3Views.dp(this, 36));
            body.addView(empty);
        } else {
            body.addView(buildEventsCard(allList, false));
        }

        body.addView(M3Views.buildLegalFooter(this, theme));
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    private void collectEvent(Contact c, String label, String dateStr,
                              List<EventEntry> today, List<EventEntry> upcoming, List<EventEntry> all) {
        int[] dm = BirthdayReminderReceiver.parseDayMonth(dateStr);
        if (dm == null) return;
        int days = computeDaysUntil(dm[0], dm[1]);
        EventEntry e = new EventEntry();
        e.contact = c;
        e.label = label;
        e.rawDate = dateStr;
        e.daysUntil = days;
        all.add(e);
        if (days == 0) today.add(e);
        else if (days <= 30) upcoming.add(e);
    }

    public static int computeDaysUntil(int day, int month) {
        Calendar now = Calendar.getInstance();
        now.set(Calendar.HOUR_OF_DAY, 0);
        now.set(Calendar.MINUTE, 0);
        now.set(Calendar.SECOND, 0);
        now.set(Calendar.MILLISECOND, 0);

        Calendar target = (Calendar) now.clone();
        // Reset DAY_OF_MONTH to 1 BEFORE changing MONTH to prevent 31st-of-month rollover
        target.set(Calendar.DAY_OF_MONTH, 1);
        target.set(Calendar.MONTH, month - 1);
        target.set(Calendar.DAY_OF_MONTH, Math.min(day, target.getActualMaximum(Calendar.DAY_OF_MONTH)));
        if (target.before(now)) {
            target.set(Calendar.DAY_OF_MONTH, 1);
            target.add(Calendar.YEAR, 1);
            target.set(Calendar.MONTH, month - 1);
            target.set(Calendar.DAY_OF_MONTH, Math.min(day, target.getActualMaximum(Calendar.DAY_OF_MONTH)));
        }
        long diffMs = target.getTimeInMillis() - now.getTimeInMillis();
        return (int) Math.round(diffMs / 86400_000.0);
    }

    private View buildEventsCard(List<EventEntry> list, boolean highlight) {
        LinearLayout card = M3Views.card(this, theme);
        if (highlight) {
            card.setBackground(M3Views.roundedBg(this, theme.primaryContainer, 20));
        }
        for (int i = 0; i < list.size(); i++) {
            final EventEntry e = list.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(M3Views.dp(this, 16), M3Views.dp(this, 12), M3Views.dp(this, 14), M3Views.dp(this, 12));
            row.setBackground(M3Views.rippleBg(this, 0x00000000, M3Theme.withAlpha(theme.primary, 30), 0));

            View av = M3Views.avatarView(this, theme, e.contact, repo, 42);
            ((LinearLayout.LayoutParams) av.getLayoutParams()).setMarginEnd(M3Views.dp(this, 12));
            row.addView(av);

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView name = new TextView(this);
            name.setText(repo.getFullName(e.contact, false));
            name.setTextColor(highlight ? theme.onPrimaryContainer : theme.onSurface);
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 16));
            name.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            col.addView(name);

            TextView sub = new TextView(this);
            sub.setText(e.label + " • " + e.rawDate);
            sub.setTextColor(highlight ? theme.onPrimaryContainer : theme.onSurfaceVariant);
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 13));
            col.addView(sub);
            row.addView(col);

            TextView badge = new TextView(this);
            badge.setText(e.daysUntil == 0
                    ? I18n.t("today_events")
                    : ("+" + e.daysUntil + " " + I18n.t("unit_days_short")));
            badge.setTextColor(theme.onSecondaryContainer);
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 12));
            badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            badge.setBackground(M3Views.roundedBg(this, theme.secondaryContainer, 999));
            badge.setPadding(M3Views.dp(this, 10), M3Views.dp(this, 4), M3Views.dp(this, 10), M3Views.dp(this, 4));
            row.addView(badge);

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent intent = new Intent(EventsHubActivity.this, ContactDetailActivity.class);
                    intent.putExtra("contact_id", e.contact.id);
                    startActivity(intent);
                }
            });

            card.addView(row);
            if (i < list.size() - 1) card.addView(M3Views.divider(this, theme));
        }
        return card;
    }
}
