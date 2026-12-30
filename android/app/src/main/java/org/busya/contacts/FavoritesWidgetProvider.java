package org.busya.contacts;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.view.View;
import android.widget.RemoteViews;

import org.busya.contacts.data.ContactRepository;
import org.busya.contacts.i18n.I18n;
import org.busya.contacts.model.Contact;
import org.busya.contacts.ui.M3Theme;

import java.util.ArrayList;
import java.util.List;

public class FavoritesWidgetProvider extends AppWidgetProvider {

    private static final int[] WROW_IDS = {R.id.widget_row_1, R.id.widget_row_2, R.id.widget_row_3, R.id.widget_row_4};
    private static final int[] AV_IDS = {R.id.widget_av_1, R.id.widget_av_2, R.id.widget_av_3, R.id.widget_av_4};
    private static final int[] CALL_IDS = {R.id.widget_call_1, R.id.widget_call_2, R.id.widget_call_3, R.id.widget_call_4};
    private static final int[] SMS_IDS = {R.id.widget_sms_1, R.id.widget_sms_2, R.id.widget_sms_3, R.id.widget_sms_4};
    private static final int[] ROW_IDS = {
            R.id.widget_fav_1,
            R.id.widget_fav_2,
            R.id.widget_fav_3,
            R.id.widget_fav_4
    };

    public static void refreshAllWidgets(Context ctx) {
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
            if (mgr == null) return;
            int[] ids = mgr.getAppWidgetIds(new ComponentName(ctx, FavoritesWidgetProvider.class));
            if (ids != null && ids.length > 0) {
                updateWidgets(ctx, mgr, ids);
            }
        } catch (Exception ignored) {}
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        updateWidgets(context, appWidgetManager, appWidgetIds);
    }

    private static void updateWidgets(Context ctx, AppWidgetManager mgr, int[] widgetIds) {
        I18n.init(ctx);
        M3Theme theme = M3Theme.of(ctx);
        ContactRepository repo = ContactRepository.get(ctx);
        // Strictly exclude private and trashed contacts from public home screen widget
        List<Contact> active = repo.getActiveContacts(false);
        List<Contact> favs = new ArrayList<>();
        for (Contact c : active) {
            if (c.favorite && !c.isPrivate && c.deletedAt == 0L) favs.add(c);
        }
        repo.sortContacts(favs);

        boolean showPhones = repo.isFieldVisible("phones");
        int widgetBgColor = theme.isDark ? 0xFF1E1F25 : 0xFFF3F3FA;
        int titleColor = M3Theme.luminanceDifference(theme.onSurface, widgetBgColor) >= 0.25
                ? theme.onSurface
                : (theme.isDark ? 0xFFE3E2E9 : 0xFF1A1B20);
        int rowColor = M3Theme.luminanceDifference(theme.primary, widgetBgColor) >= 0.22
                ? theme.primary
                : (theme.isDark ? 0xFFB8C4FF : 0xFF4355B9);
        int emptyColor = theme.isDark ? 0xFFC5C6D0 : 0xFF45464F;

        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;

        for (int appWidgetId : widgetIds) {
            RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_favorites);
            rv.setInt(R.id.widget_root, "setBackgroundResource",
                    theme.isDark ? R.drawable.widget_bg_dark : R.drawable.widget_bg);
            rv.setTextViewText(R.id.widget_title, "Busya — " + I18n.t("favorites"));
            rv.setTextColor(R.id.widget_title, titleColor);

            Intent mainIntent = new Intent(ctx, MainActivity.class);
            mainIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent mainPi = PendingIntent.getActivity(ctx, 8100, mainIntent, flags);
            rv.setOnClickPendingIntent(R.id.widget_title, mainPi);
            rv.setOnClickPendingIntent(R.id.widget_dialpad_btn, PendingIntent.getActivity(ctx, 8150,
                    new Intent(ctx, DialpadActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags));

            for (int i = 0; i < ROW_IDS.length; i++) {
                int viewId = ROW_IDS[i];
                if (i < favs.size()) {
                    Contact c = favs.get(i);
                    String label = repo.getFullName(c, false);
                    if (showPhones && !c.phones.isEmpty()) {
                        label += "  •  " + c.phones.get(0).val;
                    }
                    rv.setTextViewText(viewId, label);
                    rv.setTextColor(viewId, rowColor);
                    rv.setViewVisibility(viewId, View.VISIBLE);
                    rv.setViewVisibility(WROW_IDS[i], View.VISIBLE);
                    try {
                        rv.setImageViewBitmap(AV_IDS[i], org.busya.contacts.data.BusinessCardRenderer
                                .renderWidgetAvatar(ctx, theme, c, repo, 96));
                    } catch (Exception ignored) {}
                    if (showPhones && !c.phones.isEmpty()) {
                        String num = org.busya.contacts.ContactDetailActivity.cleanDialablePhone(c.phones.get(0).val);
                        rv.setViewVisibility(CALL_IDS[i], View.VISIBLE);
                        rv.setViewVisibility(SMS_IDS[i], View.VISIBLE);
                        rv.setOnClickPendingIntent(CALL_IDS[i], PendingIntent.getActivity(ctx, 8300 + i,
                                new Intent(Intent.ACTION_DIAL, android.net.Uri.parse("tel:" + num))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags));
                        rv.setOnClickPendingIntent(SMS_IDS[i], PendingIntent.getActivity(ctx, 8400 + i,
                                new Intent(Intent.ACTION_SENDTO, android.net.Uri.parse("smsto:" + num))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags));
                    } else {
                        rv.setViewVisibility(CALL_IDS[i], View.GONE);
                        rv.setViewVisibility(SMS_IDS[i], View.GONE);
                    }

                    Intent detail = new Intent(ctx, ContactDetailActivity.class);
                    detail.putExtra("contact_id", c.id);
                    detail.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                    PendingIntent dpi = PendingIntent.getActivity(ctx, 8200 + i, detail, flags);
                    rv.setOnClickPendingIntent(viewId, dpi);
                } else if (i == 0 && favs.isEmpty()) {
                    rv.setTextViewText(viewId, I18n.t("no_favorites"));
                    rv.setTextColor(viewId, emptyColor);
                    rv.setViewVisibility(viewId, View.VISIBLE);
                    rv.setViewVisibility(WROW_IDS[i], View.VISIBLE);
                    rv.setViewVisibility(AV_IDS[i], View.GONE);
                    rv.setViewVisibility(CALL_IDS[i], View.GONE);
                    rv.setViewVisibility(SMS_IDS[i], View.GONE);
                    rv.setOnClickPendingIntent(viewId, mainPi);
                } else {
                    rv.setViewVisibility(WROW_IDS[i], View.GONE);
                    rv.setViewVisibility(viewId, View.GONE);
                }
            }
            mgr.updateAppWidget(appWidgetId, rv);
        }
    }
}
