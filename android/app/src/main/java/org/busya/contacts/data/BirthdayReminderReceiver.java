package org.busya.contacts.data;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import org.busya.contacts.EventsHubActivity;
import org.busya.contacts.R;
import org.busya.contacts.i18n.I18n;
import org.busya.contacts.model.Contact;

import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.Locale;

public class BirthdayReminderReceiver extends BroadcastReceiver {
    public static final String ACTION_CHECK = "org.busya.contacts.ACTION_BIRTHDAY_CHECK";
    private static final String CHANNEL_ID = "busya_birthdays";
    private static final String PREFS = "busya_contacts_prefs";
    private static final String KEY_LAST_NOTIFY_YMD = "last_birthday_notify_ymd";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent != null ? intent.getAction() : null;
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            return;
        }
        I18n.init(context);
        ContactRepository repo = ContactRepository.get(context);
        repo.runAutoBackupIfDue(false);
        if (!repo.isBirthdayRemindersEnabled() && "off".equals(repo.getAutoBackupSchedule())) {
            cancelDailyCheck(context);
            return;
        }
        scheduleDailyCheck(context);
        Calendar now = Calendar.getInstance();
        if (now.get(Calendar.HOUR_OF_DAY) >= 9) {
            checkAndNotifyToday(context, repo);
        }
    }

    public static class AlarmReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent != null ? intent.getAction() : null;
            if (!ACTION_CHECK.equals(action)) {
                return;
            }
            I18n.init(context);
            ContactRepository repo = ContactRepository.get(context);
            repo.runAutoBackupIfDue(false);
            if (!repo.isBirthdayRemindersEnabled() && "off".equals(repo.getAutoBackupSchedule())) {
                cancelDailyCheck(context);
                return;
            }
            scheduleDailyCheck(context);
            if (repo.isBirthdayRemindersEnabled()) {
                checkAndNotifyToday(context, repo);
            }
        }
    }

    public static void scheduleDailyCheck(Context ctx) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent legacy = new Intent(ctx, BirthdayReminderReceiver.class);
            legacy.setAction(ACTION_CHECK);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent legacyPi = PendingIntent.getBroadcast(ctx, 7701, legacy, flags);
            am.cancel(legacyPi);

            Intent i = new Intent(ctx, AlarmReceiver.class);
            i.setAction(ACTION_CHECK);
            PendingIntent pi = PendingIntent.getBroadcast(ctx, 7704, i, flags);

            Calendar cal = Calendar.getInstance();
            cal.set(Calendar.HOUR_OF_DAY, 9);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            if (cal.getTimeInMillis() <= System.currentTimeMillis()) {
                cal.add(Calendar.DAY_OF_YEAR, 1);
            }
            am.setInexactRepeating(AlarmManager.RTC_WAKEUP, cal.getTimeInMillis(), AlarmManager.INTERVAL_DAY, pi);
        } catch (Exception ignored) {}
    }

    public static void cancelDailyCheck(Context ctx) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;

            Intent legacy = new Intent(ctx, BirthdayReminderReceiver.class);
            legacy.setAction(ACTION_CHECK);
            am.cancel(PendingIntent.getBroadcast(ctx, 7701, legacy, flags));

            Intent i = new Intent(ctx, AlarmReceiver.class);
            i.setAction(ACTION_CHECK);
            am.cancel(PendingIntent.getBroadcast(ctx, 7704, i, flags));
        } catch (Exception ignored) {}
    }

    public static void checkAndNotifyToday(Context ctx, ContactRepository repo) {
        if (!repo.isBirthdayRemindersEnabled()) return;
        Calendar now = Calendar.getInstance();
        int todayYear = now.get(Calendar.YEAR);
        int todayMonth = now.get(Calendar.MONTH) + 1;
        int todayDay = now.get(Calendar.DAY_OF_MONTH);
        String ymd = String.format(Locale.ROOT, "%04d-%02d-%02d", todayYear, todayMonth, todayDay);

        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (ymd.equals(sp.getString(KEY_LAST_NOTIFY_YMD, ""))) {
            return;
        }

        int advDays = repo.getEventReminderAdvanceDays();
        Calendar advCal = null;
        if (advDays > 0) {
            advCal = (Calendar) now.clone();
            advCal.add(Calendar.DAY_OF_YEAR, advDays);
        }

        // Never leak PIN/biometric-protected private contacts into status-bar / lock-screen notifications
        boolean includePrivate = !repo.isVaultProtected();
        List<Contact> active = repo.getActiveContacts(includePrivate);
        StringBuilder names = new StringBuilder();
        long nowMs = System.currentTimeMillis();

        for (Contact c : active) {
            String nm = repo.getFullName(c, false);
            if (matchesDayMonth(c.dob, todayDay, todayMonth, todayYear)) {
                appendEntry(names, nm, formatYearsSuffix(c.dob));
            } else if (advCal != null && matchesDayMonth(c.dob,
                    advCal.get(Calendar.DAY_OF_MONTH), advCal.get(Calendar.MONTH) + 1, advCal.get(Calendar.YEAR))) {
                appendEntry(names, nm, "+" + advDays + " " + I18n.t("unit_days_short"));
            }

            for (Contact.TypedValue ev : c.events) {
                String evTitle = ReferenceData.localizeLabel(ev.type);
                if (matchesDayMonth(ev.val, todayDay, todayMonth, todayYear)) {
                    appendEntry(names, nm, evTitle + formatYearsParen(ev.val));
                } else if (advCal != null && matchesDayMonth(ev.val,
                        advCal.get(Calendar.DAY_OF_MONTH), advCal.get(Calendar.MONTH) + 1, advCal.get(Calendar.YEAR))) {
                    appendEntry(names, nm, evTitle + " (+" + advDays + " " + I18n.t("unit_days_short") + ")");
                }
            }

            if (c.keepInTouchDays > 0) {
                long refTs = c.lastContactedAt;
                if (refTs > 0 && (nowMs - refTs) >= c.keepInTouchDays * 86400_000L) {
                    appendEntry(names, nm, I18n.t("keep_in_touch_due"));
                }
            }
        }
        if (names.length() == 0) return;

        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, I18n.t("events_hub"), NotificationManager.IMPORTANCE_DEFAULT);
            nm.createNotificationChannel(ch);
        }

        Intent open = new Intent(ctx, EventsHubActivity.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getActivity(ctx, 7702, open, flags);

        String bodyText = names.toString();
        Notification.Builder nb = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, CHANNEL_ID)
                : new Notification.Builder(ctx);
        nb.setSmallIcon(R.drawable.ic_cake)
                .setContentTitle(I18n.t("events_hub") + " — " + I18n.t("today_events"))
                .setContentText(bodyText)
                .setStyle(new Notification.BigTextStyle().bigText(bodyText))
                .setContentIntent(pi)
                .setAutoCancel(true);
        nm.notify(7703, nb.build());
        sp.edit().putString(KEY_LAST_NOTIFY_YMD, ymd).apply();
    }

    private static void appendEntry(StringBuilder sb, String name, String detail) {
        if (sb.length() > 0) sb.append(", ");
        sb.append(name);
        if (detail != null && !detail.isEmpty()) {
            sb.append(" (").append(detail).append(")");
        }
    }

    private static String formatYearsSuffix(String dateStr) {
        int yrs = LocalTimeHelper.computeTurningYears(dateStr);
        return yrs > 0 ? String.valueOf(yrs) : "";
    }

    private static String formatYearsParen(String dateStr) {
        int yrs = LocalTimeHelper.computeTurningYears(dateStr);
        return yrs > 0 ? (" • " + yrs) : "";
    }

    public static boolean matchesDayMonth(String dateStr, int day, int month) {
        return matchesDayMonth(dateStr, day, month, Calendar.getInstance().get(Calendar.YEAR));
    }

    public static boolean matchesDayMonth(String dateStr, int day, int month, int year) {
        int[] dm = parseDayMonth(dateStr);
        if (dm == null) return false;
        if (dm[0] == day && dm[1] == month) return true;
        boolean leap = new GregorianCalendar().isLeapYear(year);
        return !leap && month == 2 && day == 28 && dm[1] == 2 && dm[0] == 29;
    }

    public static boolean isValidDayMonth(int day, int month) {
        if (month < 1 || month > 12 || day < 1) return false;
        int maxDay;
        switch (month) {
            case 2:
                maxDay = 29;
                break;
            case 4:
            case 6:
            case 9:
            case 11:
                maxDay = 30;
                break;
            default:
                maxDay = 31;
                break;
        }
        return day <= maxDay;
    }

    public static int[] parseDayMonth(String s) {
        if (s == null) return null;
        String t = s.trim();
        if (t.isEmpty()) return null;
        try {
            if (t.startsWith("--")) {
                String rest = t.substring(2);
                if (rest.matches("^\\d{4}([T ].*)?$")) {
                    int m = Integer.parseInt(rest.substring(0, 2));
                    int d = Integer.parseInt(rest.substring(2, 4));
                    return isValidDayMonth(d, m) ? new int[]{d, m} : null;
                }
                String[] p = rest.split("[-./]");
                if (p.length >= 2) {
                    int m = Integer.parseInt(p[0]);
                    int d = Integer.parseInt(p[1].replaceAll("\\D.*$", ""));
                    if (isValidDayMonth(d, m)) return new int[]{d, m};
                }
                return null;
            }
            if (t.matches("^\\d{8}([T ].*)?$")) {
                int m = Integer.parseInt(t.substring(4, 6));
                int d = Integer.parseInt(t.substring(6, 8));
                return isValidDayMonth(d, m) ? new int[]{d, m} : null;
            }
            if (t.matches("^\\d{4}-\\d{1,2}-\\d{1,2}.*")) {
                String[] p = t.split("-");
                int m = Integer.parseInt(p[1]);
                int d = Integer.parseInt(p[2].replaceAll("\\D.*$", ""));
                if (isValidDayMonth(d, m)) return new int[]{d, m};
                return null;
            }
            String[] p = t.split("[./-]");
            if (p.length >= 2) {
                int d = Integer.parseInt(p[0]);
                int m = Integer.parseInt(p[1].replaceAll("\\D.*$", ""));
                if (isValidDayMonth(d, m)) return new int[]{d, m};
            }
        } catch (Exception ignored) {}
        return null;
    }
}
