package org.busya.contacts.ui;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.text.Editable;
import android.text.Html;
import android.text.TextWatcher;
import android.text.method.LinkMovementMethod;
import android.util.Base64;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.busya.contacts.R;
import org.busya.contacts.data.ContactRepository;
import org.busya.contacts.data.QrCodeGenerator;
import org.busya.contacts.data.ReferenceData;
import org.busya.contacts.data.VcfShareProvider;
import org.busya.contacts.i18n.I18n;
import org.busya.contacts.model.Contact;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class M3Views {

    public interface OnItemSelected {
        void onSelected(String item);
    }

    public interface OnIndexSelected {
        void onSelected(int index, String item);
    }

    private static final LruCache<String, Bitmap> AVATAR_CACHE = new LruCache<String, Bitmap>(4 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value != null ? Math.max(1, value.getByteCount()) : 1;
        }
    };

    public static int dp(Context ctx, float dp) {
        return Math.round(dp * ctx.getResources().getDisplayMetrics().density);
    }

    public static float sp(Context ctx, float baseSp) {
        return baseSp * M3Theme.getFontScale(ctx);
    }

    public static AlertDialog createM3Dialog(Context ctx, View rootView, boolean wrapInScroll) {
        View viewForDialog = rootView;
        if (wrapInScroll) {
            ScrollView sv = new ScrollView(ctx);
            sv.setFillViewport(true);
            sv.addView(rootView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            viewForDialog = sv;
        }
        AlertDialog dlg = new AlertDialog.Builder(ctx).setView(viewForDialog).create();
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }
        I18n.applyDialogLayoutDirection(dlg);
        return dlg;
    }

    public static AlertDialog showProgressDialog(Context ctx, M3Theme theme, String titleText) {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setBackground(roundedBg(ctx, theme.surfaceContainerHigh, 28));
        root.setPadding(dp(ctx, 24), dp(ctx, 22), dp(ctx, 24), dp(ctx, 22));

        ProgressBar pb = new ProgressBar(ctx);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(ctx, 32), dp(ctx, 32));
        plp.setMarginEnd(dp(ctx, 16));
        pb.setLayoutParams(plp);
        root.addView(pb);

        TextView tv = new TextView(ctx);
        tv.setText((titleText != null && !titleText.isEmpty() ? titleText + "\n" : "") + I18n.t("please_wait"));
        tv.setTextColor(theme.onSurface);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(ctx, 15));
        root.addView(tv);

        AlertDialog dlg = createM3Dialog(ctx, root, false);
        dlg.setCancelable(false);
        dlg.setCanceledOnTouchOutside(false);
        dlg.show();
        return dlg;
    }

    public static ImageView icon(Context ctx, int resId, int tintColor, int sizeDp) {
        ImageView iv = new ImageView(ctx);
        iv.setImageResource(resId);
        iv.setColorFilter(tintColor, PorterDuff.Mode.SRC_IN);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int px = dp(ctx, sizeDp);
        iv.setLayoutParams(new LinearLayout.LayoutParams(px, px));
        return iv;
    }

    public static ImageView iconButton(Context ctx, int resId, int tintColor, int rippleColor, int iconDp, int boxDp) {
        ImageView iv = new ImageView(ctx);
        iv.setImageResource(resId);
        iv.setColorFilter(tintColor, PorterDuff.Mode.SRC_IN);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int boxPx = dp(ctx, boxDp);
        int padPx = Math.max(0, (boxPx - dp(ctx, iconDp)) / 2);
        iv.setPadding(padPx, padPx, padPx, padPx);
        iv.setBackground(rippleBg(ctx, 0x00000000, rippleColor, 999));
        iv.setClickable(true);
        iv.setFocusable(true);
        iv.setLayoutParams(new LinearLayout.LayoutParams(boxPx, boxPx));
        return iv;
    }

    public static GradientDrawable roundedBg(Context ctx, int fillColor, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fillColor);
        d.setCornerRadius(dp(ctx, radiusDp));
        return d;
    }

    public static GradientDrawable outlinedBg(Context ctx, int fillColor, int strokeColor, float strokeDp, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fillColor);
        d.setStroke(dp(ctx, strokeDp), strokeColor);
        d.setCornerRadius(dp(ctx, radiusDp));
        return d;
    }

    /**
     * Proper Material RippleDrawable: uses an opaque white mask when fillColor is transparent
     * (never sharing the same Drawable instance across content and mask slots).
     */
    public static Drawable rippleBg(Context ctx, int fillColor, int rippleColor, float radiusDp) {
        GradientDrawable mask = roundedBg(ctx, 0xFFFFFFFF, radiusDp);
        if (Color.alpha(fillColor) == 0) {
            return new RippleDrawable(ColorStateList.valueOf(rippleColor), null, mask);
        }
        GradientDrawable content = roundedBg(ctx, fillColor, radiusDp);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    public static Drawable outlinedRippleBg(Context ctx, int fillColor, int strokeColor, int rippleColor, float radiusDp) {
        GradientDrawable content = outlinedBg(ctx, fillColor, strokeColor, 1f, radiusDp);
        GradientDrawable mask = roundedBg(ctx, 0xFFFFFFFF, radiusDp);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    public static LinearLayout card(Context ctx, M3Theme theme) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(roundedBg(ctx, theme.surfaceContainerLow, 20));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(ctx, 10);
        card.setLayoutParams(lp);
        card.setClipToOutline(true);
        return card;
    }

    public static TextView sectionTitle(Context ctx, M3Theme theme, String text) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(theme.primary);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(ctx, 13));
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setPadding(dp(ctx, 8), dp(ctx, 16), dp(ctx, 8), dp(ctx, 8));
        return tv;
    }

    public static View divider(Context ctx, M3Theme theme) {
        View v = new View(ctx);
        v.setBackgroundColor(theme.outlineVariant);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(ctx, 0.8f)));
        lp.setMarginStart(dp(ctx, 16));
        lp.setMarginEnd(dp(ctx, 16));
        v.setLayoutParams(lp);
        return v;
    }

    public static TextView filledButton(Context ctx, M3Theme theme, String text) {
        TextView btn = new TextView(ctx);
        btn.setText(text);
        btn.setTextColor(theme.onPrimary);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(ctx, 14));
        btn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(ctx, 20), dp(ctx, 11), dp(ctx, 20), dp(ctx, 11));
        btn.setBackground(rippleBg(ctx, theme.primary, M3Theme.withAlpha(theme.onPrimary, 45), 999));
        btn.setClickable(true);
        btn.setFocusable(true);
        return btn;
    }

    public static LinearLayout filledIconButton(Context ctx, M3Theme theme, int iconRes, String text) {
        return pillIconButton(ctx, iconRes, text, theme.primary, theme.onPrimary, M3Theme.withAlpha(theme.onPrimary, 45), true);
    }

    public static LinearLayout tonalIconButton(Context ctx, M3Theme theme, int iconRes, String text) {
        return pillIconButton(ctx, iconRes, text, theme.secondaryContainer, theme.onSecondaryContainer, M3Theme.withAlpha(theme.onSecondaryContainer, 35), false);
    }

    public static LinearLayout dangerTonalIconButton(Context ctx, M3Theme theme, int iconRes, String text) {
        return pillIconButton(ctx, iconRes, text, theme.errorContainer, theme.onErrorContainer, M3Theme.withAlpha(theme.onErrorContainer, 40), false);
    }

    private static LinearLayout pillIconButton(Context ctx, int iconRes, String text, int bg, int fg, int ripple, boolean bold) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER);
        box.setPaddingRelative(dp(ctx, 18), dp(ctx, 10), dp(ctx, 20), dp(ctx, 10));
        box.setBackground(rippleBg(ctx, bg, ripple, 999));
        box.setClickable(true);
        box.setFocusable(true);

        ImageView iv = icon(ctx, iconRes, fg, 18);
        ((LinearLayout.LayoutParams) iv.getLayoutParams()).setMarginEnd(dp(ctx, 8));
        box.addView(iv);

        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(fg);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(ctx, 14));
        tv.setTypeface(Typeface.create("sans-serif-medium", bold ? Typeface.BOLD : Typeface.NORMAL));
        box.addView(tv);
        return box;
    }

    public static TextView tonalButton(Context ctx, M3Theme theme, String text) {
        TextView btn = new TextView(ctx);
        btn.setText(text);
        btn.setTextColor(theme.onSecondaryContainer);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(ctx, 14));
        btn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(ctx, 18), dp(ctx, 10), dp(ctx, 18), dp(ctx, 10));
        btn.setBackground(rippleBg(ctx, theme.secondaryContainer, M3Theme.withAlpha(theme.onSecondaryContainer, 35), 999));
        btn.setClickable(true);
        btn.setFocusable(true);
        return btn;
    }

    public static TextView dangerTonalButton(Context ctx, M3Theme theme, String text) {
        TextView btn = new TextView(ctx);
        btn.setText(text);
        btn.setTextColor(theme.onErrorContainer);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(ctx, 14));
        btn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(ctx, 18), dp(ctx, 11), dp(ctx, 18), dp(ctx, 11));
        btn.setBackground(rippleBg(ctx, theme.errorContainer, M3Theme.withAlpha(theme.onErrorContainer, 40), 999));
        btn.setClickable(true);
        btn.setFocusable(true);
        return btn;
    }

    public static TextView chip(Context ctx, M3Theme theme, String text, boolean selected) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(ctx, 13));
        tv.setTypeface(Typeface.create("sans-serif-medium", selected ? Typeface.BOLD : Typeface.NORMAL));
        tv.setTextColor(selected ? theme.onSecondaryContainer : theme.onSurfaceVariant);
        tv.setPadding(dp(ctx, 14), dp(ctx, 7), dp(ctx, 14), dp(ctx, 7));
        if (selected) {
            tv.setBackground(rippleBg(ctx, theme.secondaryContainer, M3Theme.withAlpha(theme.onSecondaryContainer, 35), 10));
        } else {
            tv.setBackground(outlinedRippleBg(ctx, theme.surface, theme.outline, M3Theme.withAlpha(theme.onSurface, 25), 10));
        }
        tv.setClickable(true);
        tv.setFocusable(true);
        return tv;
    }

    public static LinearLayout iconChip(Context ctx, M3Theme theme, int iconRes, String text, boolean selected) {
        int fg = selected ? theme.onSecondaryContainer : theme.onSurfaceVariant;
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPaddingRelative(dp(ctx, 12), dp(ctx, 7), dp(ctx, 14), dp(ctx, 7));
        if (selected) {
            box.setBackground(rippleBg(ctx, theme.secondaryContainer, M3Theme.withAlpha(theme.onSecondaryContainer, 35), 10));
        } else {
            box.setBackground(outlinedRippleBg(ctx, theme.surface, theme.outline, M3Theme.withAlpha(theme.onSurface, 25), 10));
        }
        box.setClickable(true);
        box.setFocusable(true);

        ImageView iv = icon(ctx, iconRes, fg, 16);
        ((LinearLayout.LayoutParams) iv.getLayoutParams()).setMarginEnd(dp(ctx, 6));
        box.addView(iv);

        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(ctx, 13));
        tv.setTypeface(Typeface.create("sans-serif-medium", selected ? Typeface.BOLD : Typeface.NORMAL));
        tv.setTextColor(fg);
        box.addView(tv);
        return box;
    }

    public static EditText outlinedInput(Context ctx, M3Theme theme, String hint) {
        EditText et = new EditText(ctx);
        et.setHint(hint);
        et.setHintTextColor(theme.onSurfaceVariant);
        et.setTextColor(theme.onSurface);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(ctx, 15));
        et.setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12));
        et.setBackground(outlinedBg(ctx, theme.surfaceContainerLowest, theme.outlineVariant, 1f, 14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(ctx, 8);
        et.setLayoutParams(lp);
        return et;
    }

    public static View avatarView(Context ctx, M3Theme theme, Contact c, ContactRepository repo, int sizeDp) {
        int px = dp(ctx, sizeDp);
        FrameLayout frame = new FrameLayout(ctx);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px, px);
        frame.setLayoutParams(lp);

        if (c != null && "emoji".equals(c.avatarType) && !c.avatar.isEmpty()) {
            frame.setBackground(roundedBg(ctx, theme.primaryContainer, sizeDp));
            TextView tv = new TextView(ctx);
            tv.setText(c.avatar);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, sizeDp * 0.48f);
            tv.setGravity(Gravity.CENTER);
            frame.addView(tv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            return frame;
        }

        if (c != null && "image".equals(c.avatarType) && !c.avatar.isEmpty()) {
            Bitmap circ = getCachedCircularAvatar(c.avatar);
            if (circ != null) {
                ImageView iv = new ImageView(ctx);
                iv.setImageBitmap(circ);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                frame.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                return frame;
            }
        }

        // M3 Tonal Monogram Avatar
        int[] palette = {
                theme.primaryContainer,
                theme.secondaryContainer,
                theme.tertiaryContainer
        };
        int[] fgPalette = {
                theme.onPrimaryContainer,
                theme.onSecondaryContainer,
                theme.onTertiaryContainer
        };
        String initials = (c != null && repo != null) ? repo.getInitials(c) : "#";
        int hash = (initials.hashCode() & 0x7FFFFFFF) % palette.length;
        frame.setBackground(roundedBg(ctx, palette[hash], sizeDp));

        TextView tv = new TextView(ctx);
        tv.setText(initials);
        tv.setTextColor(fgPalette[hash]);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, sizeDp * 0.36f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setGravity(Gravity.CENTER);
        frame.addView(tv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return frame;
    }

    private static Bitmap getCachedCircularAvatar(String b64) {
        if (b64 == null || b64.isEmpty()) return null;
        String cacheKey = b64.length() + "_" + b64.hashCode();
        synchronized (AVATAR_CACHE) {
            Bitmap cached = AVATAR_CACHE.get(cacheKey);
            if (cached != null && !cached.isRecycled()) {
                return cached;
            }
        }
        Bitmap raw = decodeBase64Bitmap(b64);
        if (raw == null) return null;
        Bitmap circ = getCircularBitmap(raw);
        if (circ != raw) {
            raw.recycle();
        }
        if (circ != null) {
            synchronized (AVATAR_CACHE) {
                AVATAR_CACHE.put(cacheKey, circ);
            }
        }
        return circ;
    }

    public static Bitmap decodeBase64Bitmap(String b64) {
        try {
            String clean = b64.contains(",") ? b64.substring(b64.indexOf(",") + 1) : b64;
            byte[] data = Base64.decode(clean, Base64.DEFAULT);
            return BitmapFactory.decodeByteArray(data, 0, data.length);
        } catch (Exception e) {
            return null;
        }
    }

    public static Bitmap getCircularBitmap(Bitmap src) {
        if (src == null) return null;
        int size = Math.min(src.getWidth(), src.getHeight());
        if (size <= 0) return null;
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Rect rect = new Rect(0, 0, size, size);
        int left = (src.getWidth() - size) / 2;
        int top = (src.getHeight() - size) / 2;
        Rect srcRect = new Rect(left, top, left + size, top + size);
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint);
        paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
        canvas.drawBitmap(src, srcRect, rect, paint);
        return out;
    }

    public static void showSearchPickerDialog(Context ctx, M3Theme theme, String title, final List<String> items, final OnItemSelected callback) {
        showSearchIndexPickerDialog(ctx, theme, title, items, new OnIndexSelected() {
            @Override
            public void onSelected(int index, String item) {
                if (callback != null) callback.onSelected(item);
            }
        });
    }

    public static void showSearchIndexPickerDialog(final Context ctx, final M3Theme theme, String title,
                                                   final List<String> items, final OnIndexSelected callback) {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(roundedBg(ctx, theme.surfaceContainerHigh, 28));
        root.setPadding(dp(ctx, 20), dp(ctx, 20), dp(ctx, 20), dp(ctx, 16));

        TextView titleTv = new TextView(ctx);
        titleTv.setText(title);
        titleTv.setTextColor(theme.onSurface);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(ctx, 19));
        titleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        titleTv.setPadding(0, 0, 0, dp(ctx, 12));
        root.addView(titleTv);

        final EditText searchEt = outlinedInput(ctx, theme, I18n.t("search_hint"));
        root.addView(searchEt);

        int screenH = ctx.getResources().getDisplayMetrics().heightPixels;
        int maxListH = Math.max(dp(ctx, 150), Math.min(dp(ctx, 320), (int) (screenH * 0.42f)));
        final android.widget.ListView listView = new android.widget.ListView(ctx);
        listView.setDivider(null);
        listView.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxListH));
        root.addView(listView);

        final AlertDialog dlg = createM3Dialog(ctx, root, false);
        final List<Integer> merged = new ArrayList<>();
        final android.widget.BaseAdapter adapter = new android.widget.BaseAdapter() {
            @Override public int getCount() { return merged.isEmpty() ? 1 : merged.size(); }
            @Override public Object getItem(int i) { return i; }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int pos, View convert, ViewGroup parent) {
                if (merged.isEmpty()) {
                    TextView empty = new TextView(ctx);
                    empty.setText(I18n.t("nothing_found"));
                    empty.setTextColor(theme.onSurfaceVariant);
                    empty.setGravity(Gravity.CENTER);
                    empty.setPadding(0, dp(ctx, 24), 0, dp(ctx, 24));
                    return empty;
                }
                final int origIndex = merged.get(pos);
                String item = items.get(origIndex);
                boolean isPin = ReferenceData.isCustomOptionLabel(item);
                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(ctx, 12), dp(ctx, 12), dp(ctx, 12), dp(ctx, 12));
                row.setBackground(rippleBg(ctx, 0x00000000, M3Theme.withAlpha(theme.primary, 35), 12));
                if (isPin) {
                    ImageView iv = icon(ctx, R.drawable.ic_edit, theme.primary, 18);
                    ((LinearLayout.LayoutParams) iv.getLayoutParams()).setMarginEnd(dp(ctx, 10));
                    row.addView(iv);
                }
                TextView tv = new TextView(ctx);
                tv.setText(ReferenceData.localizeLabel(item));
                tv.setTextColor(isPin ? theme.primary : theme.onSurface);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(ctx, 15));
                if (isPin) tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                row.addView(tv);
                return row;
            }
        };
        listView.setAdapter(adapter);
        listView.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override public void onItemClick(android.widget.AdapterView<?> a, View v, int pos, long id) {
                if (merged.isEmpty()) return;
                int origIndex = merged.get(pos);
                dlg.dismiss();
                if (callback != null) callback.onSelected(origIndex, items.get(origIndex));
            }
        });

        final Runnable render = new Runnable() {
            @Override
            public void run() {
                String q = searchEt.getText().toString().trim().toLowerCase();
                List<Integer> pinnedIdx = new ArrayList<>();
                List<Integer> restIdx = new ArrayList<>();
                for (int idx = 0; idx < items.size(); idx++) {
                    String s = items.get(idx);
                    String disp = ReferenceData.localizeLabel(s);
                    if (ReferenceData.isCustomOptionLabel(s)) {
                        pinnedIdx.add(idx);
                    } else if (q.isEmpty() || s.toLowerCase().contains(q) || disp.toLowerCase().contains(q)) {
                        restIdx.add(idx);
                    }
                }
                merged.clear();
                merged.addAll(pinnedIdx);
                merged.addAll(restIdx);
                adapter.notifyDataSetChanged();
            }
        };

        render.run();
        searchEt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { render.run(); }
            @Override public void afterTextChanged(Editable s) {}
        });

        LinearLayout actions = new LinearLayout(ctx);
        actions.setGravity(Gravity.END);
        actions.setPadding(0, dp(ctx, 10), 0, 0);
        TextView cancelBtn = tonalButton(ctx, theme, I18n.t("cancel"));
        cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); }
        });
        actions.addView(cancelBtn);
        root.addView(actions);

        dlg.show();
    }

    public static AlertDialog showAlert(Context ctx, M3Theme theme, String title, String msg) {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(roundedBg(ctx, theme.surfaceContainerHigh, 28));
        root.setPadding(dp(ctx, 24), dp(ctx, 22), dp(ctx, 24), dp(ctx, 18));

        TextView tTv = new TextView(ctx);
        tTv.setText(title);
        tTv.setTextColor(theme.onSurface);
        tTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(ctx, 19));
        tTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        root.addView(tTv);

        TextView mTv = new TextView(ctx);
        mTv.setText(msg);
        mTv.setTextColor(theme.onSurfaceVariant);
        mTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(ctx, 15));
        mTv.setPadding(0, dp(ctx, 12), 0, dp(ctx, 18));
        root.addView(mTv);

        final AlertDialog dlg = createM3Dialog(ctx, root, true);

        LinearLayout actions = new LinearLayout(ctx);
        actions.setGravity(Gravity.END);
        TextView ok = filledButton(ctx, theme, I18n.t("ok"));
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); }
        });
        actions.addView(ok);
        root.addView(actions);
        dlg.show();
        return dlg;
    }

    public static AlertDialog showConfirm(Context ctx, M3Theme theme, String title, String msg, final Runnable onConfirm) {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(roundedBg(ctx, theme.surfaceContainerHigh, 28));
        root.setPadding(dp(ctx, 24), dp(ctx, 22), dp(ctx, 24), dp(ctx, 18));

        TextView tTv = new TextView(ctx);
        tTv.setText(title);
        tTv.setTextColor(theme.onSurface);
        tTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(ctx, 19));
        tTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        root.addView(tTv);

        TextView mTv = new TextView(ctx);
        mTv.setText(msg);
        mTv.setTextColor(theme.onSurfaceVariant);
        mTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(ctx, 15));
        mTv.setPadding(0, dp(ctx, 12), 0, dp(ctx, 18));
        root.addView(mTv);

        final AlertDialog dlg = createM3Dialog(ctx, root, true);

        LinearLayout actions = new LinearLayout(ctx);
        actions.setGravity(Gravity.END);

        TextView cancel = tonalButton(ctx, theme, I18n.t("cancel"));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMarginEnd(dp(ctx, 10));
        cancel.setLayoutParams(clp);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); }
        });

        TextView ok = dangerTonalButton(ctx, theme, I18n.t("ok"));
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
                if (onConfirm != null) onConfirm.run();
            }
        });

        actions.addView(cancel);
        actions.addView(ok);
        root.addView(actions);
        dlg.show();
        return dlg;
    }

    public static TextView buildLegalFooter(Context ctx, M3Theme theme) {
        TextView tv = new TextView(ctx);
        String html = TextUtilsEscape(I18n.t("legal_local_only")) + "<br><br>"
                + TextUtilsEscape(I18n.t("legal_rf_law")) + "<br>"
                + TextUtilsEscape(I18n.t("legal_trademarks")) + "<br>"
                + TextUtilsEscape(I18n.t("legal_no_copyright")) + "<br><br>"
                + TextUtilsEscape(I18n.t("legal_thanks_wiki"))
                + " (<a href=\"https://ru.wikipedia.org/wiki/%D0%A1%D0%BF%D0%B8%D1%81%D0%BE%D0%BA_%D0%B3%D0%BE%D1%81%D1%83%D0%B4%D0%B0%D1%80%D1%81%D1%82%D0%B2\">Wikipedia</a>).<br>"
                + TextUtilsEscape(I18n.t("legal_thanks_cbr"))
                + " (<a href=\"https://cbr.ru/banking_sector/credit/FullCoList/\">cbr.ru</a>).<br>"
                + TextUtilsEscape(I18n.t("legal_thanks_sbp"))
                + " (<a href=\"https://sbp.nspk.ru/participants?type=person\">sbp.nspk.ru</a>).<br><br>"
                + TextUtilsEscape(I18n.t("legal_meta_note1")) + "<br>"
                + TextUtilsEscape(I18n.t("legal_meta_note2")) + "<br><br>"
                + "<b>By BusyaTM — protect your privacy</b>";
        tv.setText(Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY));
        tv.setMovementMethod(LinkMovementMethod.getInstance());
        tv.setLinkTextColor(theme.primary);
        tv.setTextColor(theme.onSurfaceVariant);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(ctx, 11.5f));
        tv.setGravity(Gravity.CENTER_HORIZONTAL);
        tv.setPadding(dp(ctx, 16), dp(ctx, 28), dp(ctx, 16), dp(ctx, 32));
        return tv;
    }

    private static String TextUtilsEscape(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    public static void copyToClipboard(Context ctx, String label, String text) {
        ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText(label, text));
            Toast.makeText(ctx, I18n.t("copied"), Toast.LENGTH_SHORT).show();
        }
    }

    public static void showQrDialog(final Context ctx, M3Theme theme, final Contact c, final ContactRepository repo) {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackground(roundedBg(ctx, theme.surfaceContainerHigh, 28));
        root.setPadding(dp(ctx, 24), dp(ctx, 22), dp(ctx, 24), dp(ctx, 18));

        TextView title = new TextView(ctx);
        title.setText(I18n.t("qr_code"));
        title.setTextColor(theme.onSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(ctx, 19));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        root.addView(title);

        TextView nameTv = new TextView(ctx);
        nameTv.setText(repo.getFullName(c, true));
        nameTv.setTextColor(theme.primary);
        nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(ctx, 15));
        nameTv.setPadding(0, dp(ctx, 4), 0, dp(ctx, 14));
        root.addView(nameTv);

        String vcf = repo.exportContactsToVcf(Collections.singletonList(c), true);
        Bitmap qrBmp = QrCodeGenerator.generateBitmap(vcf, dp(ctx, 220), 0xFF1A1B20, 0xFFFFFFFF);

        FrameLayout qrFrame = new FrameLayout(ctx);
        qrFrame.setBackground(roundedBg(ctx, 0xFFFFFFFF, 20));
        qrFrame.setPadding(dp(ctx, 10), dp(ctx, 10), dp(ctx, 10), dp(ctx, 10));
        ImageView iv = new ImageView(ctx);
        iv.setImageBitmap(qrBmp);
        qrFrame.addView(iv, new FrameLayout.LayoutParams(dp(ctx, 210), dp(ctx, 210)));
        root.addView(qrFrame);

        final AlertDialog dlg = createM3Dialog(ctx, root, true);

        LinearLayout actions = new LinearLayout(ctx);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);
        actions.setPadding(0, dp(ctx, 16), 0, 0);

        LinearLayout shareBtn = tonalIconButton(ctx, theme, R.drawable.ic_share, I18n.t("share_as_vcf"));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMarginEnd(dp(ctx, 10));
        shareBtn.setLayoutParams(slp);
        shareBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                dlg.dismiss();
                shareContactsVcf(ctx, Collections.singletonList(c), repo);
            }
        });
        actions.addView(shareBtn);

        TextView close = filledButton(ctx, theme, I18n.t("done"));
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); }
        });
        actions.addView(close);

        root.addView(actions);
        dlg.show();
    }

    public static void showShareDialog(final Context ctx, final M3Theme theme, final Contact c, final ContactRepository repo) {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(roundedBg(ctx, theme.surfaceContainerHigh, 28));
        root.setPadding(dp(ctx, 24), dp(ctx, 22), dp(ctx, 24), dp(ctx, 18));

        TextView title = new TextView(ctx);
        title.setText(I18n.t("share_contact"));
        title.setTextColor(theme.onSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(ctx, 19));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPadding(0, 0, 0, dp(ctx, 14));
        root.addView(title);

        final AlertDialog dlg = createM3Dialog(ctx, root, true);

        LinearLayout vcfBtn = filledIconButton(ctx, theme, R.drawable.ic_share, I18n.t("share_as_vcf"));
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.bottomMargin = dp(ctx, 10);
        vcfBtn.setLayoutParams(vlp);
        vcfBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                dlg.dismiss();
                shareContactsVcf(ctx, Collections.singletonList(c), repo);
            }
        });
        root.addView(vcfBtn);

        LinearLayout txtBtn = tonalIconButton(ctx, theme, R.drawable.ic_copy, I18n.t("share_as_text"));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.bottomMargin = dp(ctx, 10);
        txtBtn.setLayoutParams(tlp);
        txtBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                dlg.dismiss();
                try {
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("text/plain");
                    send.putExtra(Intent.EXTRA_TEXT, repo.formatContactAsShareText(c));
                    ctx.startActivity(Intent.createChooser(send, I18n.t("share_contact")));
                } catch (Exception e) {
                    showAlert(ctx, theme, I18n.t("share_contact"), I18n.t("app_not_installed"));
                }
            }
        });
        root.addView(txtBtn);

        LinearLayout qrBtn = tonalIconButton(ctx, theme, R.drawable.ic_qr_code, I18n.t("qr_code"));
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qlp.bottomMargin = dp(ctx, 12);
        qrBtn.setLayoutParams(qlp);
        qrBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                dlg.dismiss();
                showQrDialog(ctx, theme, c, repo);
            }
        });
        root.addView(qrBtn);

        LinearLayout actions = new LinearLayout(ctx);
        actions.setGravity(Gravity.END);
        TextView cancel = tonalButton(ctx, theme, I18n.t("cancel"));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); }
        });
        actions.addView(cancel);
        root.addView(actions);

        dlg.show();
    }

    public static void shareContactsVcf(Context ctx, List<Contact> list, ContactRepository repo) {
        try {
            String vcf = repo.exportContactsToVcf(list, false);
            boolean hasPrivate = false;
            for (Contact item : list) {
                if (item.isPrivate) { hasPrivate = true; break; }
            }
            String fname = (list.size() == 1 && !hasPrivate)
                    ? repo.getFullName(list.get(0), true) + ".vcf"
                    : "BusyaContacts.vcf";
            Uri uri = VcfShareProvider.writeSharedVcf(ctx, fname, vcf);
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/x-vcard");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.setClipData(ClipData.newRawUri(fname, uri));
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            ctx.startActivity(Intent.createChooser(send, I18n.t("share_contact")));
        } catch (Exception e) {
            Toast.makeText(ctx, "Share error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }
}
