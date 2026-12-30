package org.busya.contacts.data;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;

import org.busya.contacts.i18n.I18n;
import org.busya.contacts.model.Contact;
import org.busya.contacts.ui.M3Theme;
import org.busya.contacts.ui.M3Views;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Material Design 3 Graphic PNG Business Card Renderer (960x540).
 * Generates a shareable card Bitmap with Avatar/Monogram, Name, Title/Org, Phones, Email, SBP/INN, and QR Code.
 */
public class BusinessCardRenderer {

    public static Bitmap renderCard(Context ctx, M3Theme theme, Contact c, ContactRepository repo) {
        final int W = 960;
        final int H = 540;
        Bitmap bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        // Outer background
        p.setColor(theme.surface);
        canvas.drawRect(0, 0, W, H, p);

        // Main card container
        RectF cardRect = new RectF(24, 24, W - 24, H - 24);
        p.setColor(theme.surfaceContainerHigh);
        canvas.drawRoundRect(cardRect, 40f, 40f, p);

        // Accent top/side decorative pill
        p.setColor(theme.primary);
        canvas.drawRoundRect(new RectF(52, 56, 62, H - 56), 5f, 5f, p);

        // Avatar / Monogram circle (top-left)
        float avCx = 142f;
        float avCy = 132f;
        float avR = 54f;

        boolean drewPhoto = false;
        if ("image".equals(c.avatarType) && !c.avatar.isEmpty()) {
            Bitmap raw = M3Views.decodeBase64Bitmap(c.avatar);
            if (raw != null) {
                Bitmap circ = M3Views.getCircularBitmap(raw);
                if (circ != raw) raw.recycle();
                if (circ != null) {
                    Rect dst = new Rect((int) (avCx - avR), (int) (avCy - avR), (int) (avCx + avR), (int) (avCy + avR));
                    canvas.drawBitmap(circ, null, dst, p);
                    circ.recycle();
                    drewPhoto = true;
                }
            }
        }
        if (!drewPhoto) {
            p.setColor(theme.primaryContainer);
            canvas.drawCircle(avCx, avCy, avR, p);
            TextPaint avTp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            avTp.setColor(theme.onPrimaryContainer);
            avTp.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            avTp.setTextAlign(Paint.Align.CENTER);
            String avLabel = ("emoji".equals(c.avatarType) && !c.avatar.isEmpty())
                    ? c.avatar
                    : repo.getInitials(c);
            avTp.setTextSize("emoji".equals(c.avatarType) ? 48f : 38f);
            Paint.FontMetrics fm = avTp.getFontMetrics();
            canvas.drawText(avLabel, avCx, avCy - (fm.ascent + fm.descent) / 2f, avTp);
        }

        float textLeft = 220f;
        float qrBoxLeft = 636f;
        float maxTextWidth = qrBoxLeft - textLeft - 24f;

        // Name
        TextPaint nameTp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        nameTp.setColor(theme.onSurface);
        nameTp.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        nameTp.setTextSize(36f);
        String fullName = (!c.prefix.isEmpty() ? c.prefix + " " : "") + repo.getFullName(c, true);
        CharSequence clippedName = TextUtils.ellipsize(fullName, nameTp, maxTextWidth, TextUtils.TruncateAt.END);
        canvas.drawText(clippedName, 0, clippedName.length(), textLeft, 118f, nameTp);

        // Subtitle: Job / Department / Organization
        StringBuilder subSb = new StringBuilder();
        if (!c.jobs.isEmpty()) subSb.append(c.jobs.get(0).val);
        if (!c.department.isEmpty()) {
            if (subSb.length() > 0) subSb.append(" • ");
            subSb.append(c.department);
        }
        if (!c.organizations.isEmpty()) {
            if (subSb.length() > 0) subSb.append(" • ");
            subSb.append(c.organizations.get(0));
        }
        TextPaint subTp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        subTp.setColor(theme.primary);
        subTp.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        subTp.setTextSize(22f);
        if (subSb.length() > 0) {
            CharSequence clippedSub = TextUtils.ellipsize(subSb.toString(), subTp, maxTextWidth, TextUtils.TruncateAt.END);
            canvas.drawText(clippedSub, 0, clippedSub.length(), textLeft, 156f, subTp);
        } else if (!c.nickname.isEmpty()) {
            CharSequence clippedNick = TextUtils.ellipsize("@" + c.nickname.replaceFirst("^@", ""), subTp, maxTextWidth, TextUtils.TruncateAt.END);
            canvas.drawText(clippedNick, 0, clippedNick.length(), textLeft, 156f, subTp);
        }

        // Info lines
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < Math.min(2, c.phones.size()); i++) {
            Contact.CatValue ph = c.phones.get(i);
            lines.add(ReferenceData.localizeLabel(ph.cat) + ": " + ph.val);
        }
        if (!c.emails.isEmpty()) {
            lines.add("Email: " + c.emails.get(0).val);
        }
        if (!c.sbpNumbers.isEmpty()) {
            Contact.SbpItem sbp = c.sbpNumbers.get(0);
            lines.add(I18n.t("sbp_short") + " (" + sbp.bank + "): " + sbp.val);
        } else if (!c.banks.isEmpty()) {
            lines.add(I18n.t("banks") + ": " + c.banks.get(0).val);
        }
        if (!c.websites.isEmpty()) {
            lines.add("Web: " + c.websites.get(0).val);
        }
        if (!c.inn.isEmpty()) {
            lines.add(I18n.t("inn") + ": " + c.inn);
        }

        TextPaint lineTp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        lineTp.setColor(theme.onSurfaceVariant);
        lineTp.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        lineTp.setTextSize(22f);

        float curY = 236f;
        float infoLeft = 92f;
        float maxInfoW = qrBoxLeft - infoLeft - 24f;
        for (int i = 0; i < Math.min(6, lines.size()); i++) {
            p.setColor(theme.primary);
            canvas.drawCircle(infoLeft, curY - 7f, 4.5f, p);
            CharSequence el = TextUtils.ellipsize(lines.get(i), lineTp, maxInfoW - 22f, TextUtils.TruncateAt.END);
            canvas.drawText(el, 0, el.length(), infoLeft + 18f, curY, lineTp);
            curY += 40f;
        }

        // Footer brand
        TextPaint brandTp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        brandTp.setColor(M3Theme.withAlpha(theme.onSurfaceVariant, 150));
        brandTp.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        brandTp.setTextSize(17f);
        canvas.drawText("Busya Contacts", 92f, H - 52f, brandTp);

        // Right-side White QR Frame + Embedded vCard QR
        String vcf = repo.exportContactsToVcf(Collections.singletonList(c), true);
        Bitmap qrBmp = QrCodeGenerator.generateBitmap(vcf, 250, 0xFF1A1B20, 0xFFFFFFFF);
        RectF qrCard = new RectF(qrBoxLeft, 108f, W - 56f, 376f);
        p.setColor(0xFFFFFFFF);
        canvas.drawRoundRect(qrCard, 26f, 26f, p);

        int pad = 16;
        Rect qrDst = new Rect((int) qrCard.left + pad, (int) qrCard.top + pad,
                (int) qrCard.right - pad, (int) qrCard.bottom - pad);
        Paint qrPaint = new Paint();
        qrPaint.setFilterBitmap(false);
        canvas.drawBitmap(qrBmp, null, qrDst, qrPaint);
        qrBmp.recycle();

        TextPaint qrCap = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        qrCap.setColor(theme.onSurfaceVariant);
        qrCap.setTextSize(18f);
        qrCap.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(I18n.t("qr_code"), qrCard.centerX(), qrCard.bottom + 36f, qrCap);

        return bmp;
    }

    /**
     * Generates a circular avatar/monogram Bitmap for RemoteViews (Home Screen Widget).
     */
    public static Bitmap renderWidgetAvatar(Context ctx, M3Theme theme, Contact c, ContactRepository repo, int sizePx) {
        if (c != null && "image".equals(c.avatarType) && !c.avatar.isEmpty()) {
            Bitmap raw = M3Views.decodeBase64Bitmap(c.avatar);
            if (raw != null) {
                Bitmap circ = M3Views.getCircularBitmap(raw);
                if (circ != raw) raw.recycle();
                if (circ != null) {
                    Bitmap scaled = Bitmap.createScaledBitmap(circ, sizePx, sizePx, true);
                    if (scaled != circ) circ.recycle();
                    return scaled;
                }
            }
        }
        Bitmap out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        int[] bgPalette = {theme.primaryContainer, theme.secondaryContainer, theme.tertiaryContainer};
        int[] fgPalette = {theme.onPrimaryContainer, theme.onSecondaryContainer, theme.onTertiaryContainer};
        String initials = (c != null && repo != null) ? repo.getInitials(c) : "#";
        int hash = (initials.hashCode() & 0x7FFFFFFF) % bgPalette.length;

        p.setColor(bgPalette[hash]);
        canvas.drawCircle(sizePx / 2f, sizePx / 2f, sizePx / 2f, p);

        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        tp.setColor(fgPalette[hash]);
        tp.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tp.setTextAlign(Paint.Align.CENTER);
        boolean isEmo = c != null && "emoji".equals(c.avatarType) && !c.avatar.isEmpty();
        tp.setTextSize(isEmo ? sizePx * 0.52f : sizePx * 0.38f);
        String txt = isEmo ? c.avatar : initials;
        Paint.FontMetrics fm = tp.getFontMetrics();
        canvas.drawText(txt, sizePx / 2f, sizePx / 2f - (fm.ascent + fm.descent) / 2f, tp);
        return out;
    }
}
