package org.busya.contacts.ui;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;

import org.busya.contacts.data.ContactRepository;

public class M3Theme {
    private static final String PREFS = "busya_contacts_prefs";
    private static boolean lifecycleHookRegistered = false;
    private static int startedActivityCount = 0;

    public static final String MODE_DYNAMIC = "dynamic";
    public static final String MODE_LIGHT = "light";
    public static final String MODE_DARK = "dark";
    public static final String MODE_AUTO = "auto";
    public static final String MODE_CUSTOM = "custom";

    public int surface;
    public int surfaceContainerLowest;
    public int surfaceContainerLow;
    public int surfaceContainer;
    public int surfaceContainerHigh;
    public int surfaceContainerHighest;

    public int onSurface;
    public int onSurfaceVariant;

    public int primary;
    public int onPrimary;
    public int primaryContainer;
    public int onPrimaryContainer;

    public int secondaryContainer;
    public int onSecondaryContainer;

    public int tertiaryContainer;
    public int onTertiaryContainer;

    public int outline;
    public int outlineVariant;

    public int error;
    public int errorContainer;
    public int onErrorContainer;

    public int starColor;
    public boolean isDark;

    public static String getThemeMode(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String def = Build.VERSION.SDK_INT >= 31 ? MODE_DYNAMIC : MODE_AUTO;
        return sp.getString("theme_mode", def);
    }

    public static void setThemeMode(Context ctx, String mode) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString("theme_mode", mode).apply();
        org.busya.contacts.FavoritesWidgetProvider.refreshAllWidgets(ctx);
    }

    public static String getCustomColor(Context ctx, String key, String defHex) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString("custom_color_" + key, defHex);
    }

    public static void setCustomColor(Context ctx, String key, String hex) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString("custom_color_" + key, hex).apply();
        org.busya.contacts.FavoritesWidgetProvider.refreshAllWidgets(ctx);
    }

    public static String getFontPreset(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString("font_preset", "medium");
    }

    public static void setFontPreset(Context ctx, String preset) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString("font_preset", preset).apply();
    }

    public static int getCustomFontPercent(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt("font_custom_pct", 100);
    }

    public static void setCustomFontPercent(Context ctx, int pct) {
        int clamped = Math.max(65, Math.min(175, pct));
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putInt("font_custom_pct", clamped).apply();
    }

    public static float getFontScale(Context ctx) {
        String p = getFontPreset(ctx);
        switch (p) {
            case "small": return 0.85f;
            case "large": return 1.15f;
            case "xlarge": return 1.32f;
            case "custom": return getCustomFontPercent(ctx) / 100f;
            default: return 1.0f;
        }
    }

    public static M3Theme of(Context ctx) {
        M3Theme t = new M3Theme();
        String mode = getThemeMode(ctx);
        boolean sysDark = (ctx.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;

        if (MODE_CUSTOM.equals(mode)) {
            int bg = parseHex(getCustomColor(ctx, "bg", "#FAF8FF"), 0xFFFAF8FF);
            int card = parseHex(getCustomColor(ctx, "card", "#FFFFFF"), 0xFFFFFFFF);
            int text = parseHex(getCustomColor(ctx, "text", "#1A1B20"), 0xFF1A1B20);
            int accent = parseHex(getCustomColor(ctx, "accent", "#4355B9"), 0xFF4355B9);

            t.isDark = isColorDark(bg);
            t.surface = bg;
            t.surfaceContainerLowest = card;
            t.surfaceContainerLow = card;
            t.surfaceContainer = blend(card, bg, 0.25f);
            t.surfaceContainerHigh = blend(card, text, 0.06f);
            t.surfaceContainerHighest = blend(card, text, 0.12f);

            t.onSurface = text;
            t.onSurfaceVariant = withAlpha(text, 170);

            t.primary = accent;
            t.onPrimary = isColorDark(accent) ? 0xFFFFFFFF : 0xFF000000;
            t.primaryContainer = blend(accent, bg, 0.78f);
            t.onPrimaryContainer = t.isDark ? 0xFFFFFFFF : accent;

            t.secondaryContainer = blend(accent, card, 0.84f);
            t.onSecondaryContainer = text;

            t.tertiaryContainer = blend(accent, card, 0.76f);
            t.onTertiaryContainer = text;

            t.outline = withAlpha(text, 95);
            t.outlineVariant = withAlpha(text, 40);

            t.error = t.isDark ? 0xFFFFB4AB : 0xFFBA1A1A;
            t.errorContainer = t.isDark ? 0xFF93000A : 0xFFFFDAD6;
            t.onErrorContainer = t.isDark ? 0xFFFFDAD6 : 0xFF410002;
            t.starColor = t.isDark ? 0xFFFFD60A : 0xFFE5A000;
            return t;
        }

        boolean dark = MODE_DARK.equals(mode)
                || (MODE_AUTO.equals(mode) && sysDark)
                || (MODE_DYNAMIC.equals(mode) && sysDark);
        t.isDark = dark;

        if (MODE_DYNAMIC.equals(mode) && Build.VERSION.SDK_INT >= 31) {
            try {
                if (dark) {
                    t.surface = ctx.getColor(android.R.color.system_neutral1_900);
                    t.surfaceContainerLowest = ctx.getColor(android.R.color.system_neutral1_1000);
                    t.surfaceContainerLow = blend(t.surface, 0xFFFFFFFF, 0.05f);
                    t.surfaceContainer = ctx.getColor(android.R.color.system_neutral1_800);
                    t.surfaceContainerHigh = blend(t.surfaceContainer, 0xFFFFFFFF, 0.06f);
                    t.surfaceContainerHighest = ctx.getColor(android.R.color.system_neutral1_700);
                    t.onSurface = ctx.getColor(android.R.color.system_neutral1_100);
                    t.onSurfaceVariant = ctx.getColor(android.R.color.system_neutral2_300);
                    t.primary = ctx.getColor(android.R.color.system_accent1_200);
                    t.onPrimary = ctx.getColor(android.R.color.system_accent1_800);
                    t.primaryContainer = ctx.getColor(android.R.color.system_accent1_700);
                    t.onPrimaryContainer = ctx.getColor(android.R.color.system_accent1_100);
                    t.secondaryContainer = ctx.getColor(android.R.color.system_accent2_700);
                    t.onSecondaryContainer = ctx.getColor(android.R.color.system_accent2_100);
                    t.tertiaryContainer = ctx.getColor(android.R.color.system_accent3_700);
                    t.onTertiaryContainer = ctx.getColor(android.R.color.system_accent3_100);
                    t.outline = ctx.getColor(android.R.color.system_neutral2_400);
                    t.outlineVariant = ctx.getColor(android.R.color.system_neutral2_700);
                } else {
                    t.surface = ctx.getColor(android.R.color.system_neutral1_50);
                    t.surfaceContainerLowest = ctx.getColor(android.R.color.system_neutral1_0);
                    t.surfaceContainerLow = blend(t.surface, 0xFFFFFFFF, 0.45f);
                    t.surfaceContainer = ctx.getColor(android.R.color.system_neutral1_100);
                    t.surfaceContainerHigh = blend(t.surfaceContainer, 0xFF000000, 0.04f);
                    t.surfaceContainerHighest = ctx.getColor(android.R.color.system_neutral1_200);
                    t.onSurface = ctx.getColor(android.R.color.system_neutral1_900);
                    t.onSurfaceVariant = ctx.getColor(android.R.color.system_neutral2_700);
                    t.primary = ctx.getColor(android.R.color.system_accent1_600);
                    t.onPrimary = ctx.getColor(android.R.color.system_neutral1_0);
                    t.primaryContainer = ctx.getColor(android.R.color.system_accent1_100);
                    t.onPrimaryContainer = ctx.getColor(android.R.color.system_accent1_900);
                    t.secondaryContainer = ctx.getColor(android.R.color.system_accent2_100);
                    t.onSecondaryContainer = ctx.getColor(android.R.color.system_accent2_900);
                    t.tertiaryContainer = ctx.getColor(android.R.color.system_accent3_100);
                    t.onTertiaryContainer = ctx.getColor(android.R.color.system_accent3_900);
                    t.outline = ctx.getColor(android.R.color.system_neutral2_500);
                    t.outlineVariant = ctx.getColor(android.R.color.system_neutral2_200);
                }
                t.error = dark ? 0xFFFFB4AB : 0xFFBA1A1A;
                t.errorContainer = dark ? 0xFF93000A : 0xFFFFDAD6;
                t.onErrorContainer = dark ? 0xFFFFDAD6 : 0xFF410002;
                t.starColor = dark ? 0xFFFFD60A : 0xFFE5A000;
                return t;
            } catch (Exception ignored) {}
        }

        if (dark) {
            t.surface = 0xFF121318;
            t.surfaceContainerLowest = 0xFF0D0E13;
            t.surfaceContainerLow = 0xFF1A1B20;
            t.surfaceContainer = 0xFF1E1F25;
            t.surfaceContainerHigh = 0xFF282A2F;
            t.surfaceContainerHighest = 0xFF33353A;
            t.onSurface = 0xFFE3E2E9;
            t.onSurfaceVariant = 0xFFC5C6D0;
            t.primary = 0xFFB8C4FF;
            t.onPrimary = 0xFF0C2389;
            t.primaryContainer = 0xFF293C9F;
            t.onPrimaryContainer = 0xFFDDE1FF;
            t.secondaryContainer = 0xFF404659;
            t.onSecondaryContainer = 0xFFDCE2F9;
            t.tertiaryContainer = 0xFF5A3D57;
            t.onTertiaryContainer = 0xFFFFD7F6;
            t.outline = 0xFF8F909A;
            t.outlineVariant = 0xFF45464F;
            t.error = 0xFFFFB4AB;
            t.errorContainer = 0xFF93000A;
            t.onErrorContainer = 0xFFFFDAD6;
            t.starColor = 0xFFFFD60A;
        } else {
            t.surface = 0xFFFAF8FF;
            t.surfaceContainerLowest = 0xFFFFFFFF;
            t.surfaceContainerLow = 0xFFF3F3FA;
            t.surfaceContainer = 0xFFEDEDF4;
            t.surfaceContainerHigh = 0xFFE7E8EE;
            t.surfaceContainerHighest = 0xFFE2E2E9;
            t.onSurface = 0xFF1A1B20;
            t.onSurfaceVariant = 0xFF45464F;
            t.primary = 0xFF4355B9;
            t.onPrimary = 0xFFFFFFFF;
            t.primaryContainer = 0xFFDDE1FF;
            t.onPrimaryContainer = 0xFF001258;
            t.secondaryContainer = 0xFFDCE2F9;
            t.onSecondaryContainer = 0xFF151B2C;
            t.tertiaryContainer = 0xFFFFD7F6;
            t.onTertiaryContainer = 0xFF2B122A;
            t.outline = 0xFF767680;
            t.outlineVariant = 0xFFC5C6D0;
            t.error = 0xFFBA1A1A;
            t.errorContainer = 0xFFFFDAD6;
            t.onErrorContainer = 0xFF410002;
            t.starColor = 0xFFE5A000;
        }
        return t;
    }

    private static synchronized void ensureLifecycleAutoLockHook(Activity activity) {
        if (lifecycleHookRegistered || activity == null) return;
        Application app = activity.getApplication();
        if (app == null) return;
        lifecycleHookRegistered = true;
        startedActivityCount = 1; // Current activity is creating/starting
        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(Activity a, Bundle b) {}
            @Override public void onActivityStarted(Activity a) {
                startedActivityCount++;
            }
            @Override public void onActivityResumed(Activity a) {
                if (startedActivityCount <= 0) startedActivityCount = 1;
            }
            @Override public void onActivityPaused(Activity a) {}
            @Override public void onActivityStopped(Activity a) {
                startedActivityCount = Math.max(0, startedActivityCount - 1);
                if (startedActivityCount == 0 && a != null && !a.isChangingConfigurations()) {
                    ContactRepository r = ContactRepository.get(a.getApplicationContext());
                    if (r.isVaultProtected() && r.isAutoLockVaultOnBackground()) {
                        r.setPrivateVaultUnlocked(false);
                    }
                }
            }
            @Override public void onActivitySaveInstanceState(Activity a, Bundle out) {}
            @Override public void onActivityDestroyed(Activity a) {}
        });
    }

    public static void applyWindowChrome(Activity activity, M3Theme theme, View rootView) {
        ensureLifecycleAutoLockHook(activity);
        Window w = activity.getWindow();
        if (ContactRepository.get(activity).isFlagSecureEnabled()) {
            w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        } else {
            w.clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
        w.setStatusBarColor(theme.surface);
        w.setNavigationBarColor(theme.surfaceContainer);
        if (rootView != null) {
            rootView.setBackgroundColor(theme.surface);
            rootView.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override
                public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                    if (Build.VERSION.SDK_INT >= 30) {
                        android.graphics.Insets sys = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                        v.setPadding(sys.left, sys.top, sys.right, sys.bottom);
                    } else {
                        v.setPadding(
                                insets.getSystemWindowInsetLeft(),
                                insets.getSystemWindowInsetTop(),
                                insets.getSystemWindowInsetRight(),
                                insets.getSystemWindowInsetBottom()
                        );
                    }
                    return insets;
                }
            });
        }
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController ctrl = w.getInsetsController();
            if (ctrl != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                ctrl.setSystemBarsAppearance(theme.isDark ? 0 : mask, mask);
            }
        } else {
            int flags = w.getDecorView().getSystemUiVisibility();
            if (theme.isDark) {
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (Build.VERSION.SDK_INT >= 26) flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            } else {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            w.getDecorView().setSystemUiVisibility(flags);
        }
    }

    public static int parseHex(String hex, int fallback) {
        try {
            return 0xFF000000 | Color.parseColor(hex);
        } catch (Exception e) {
            return fallback;
        }
    }

    public static double luminance(int color) {
        return (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)) / 255.0;
    }

    public static double luminanceDifference(int c1, int c2) {
        return Math.abs(luminance(c1) - luminance(c2));
    }

    public static boolean isColorDark(int color) {
        return luminance(color) < 0.5;
    }

    public static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }

    public static int blend(int c1, int c2, float ratio) {
        float inv = 1f - ratio;
        int r = Math.round(Color.red(c1) * inv + Color.red(c2) * ratio);
        int g = Math.round(Color.green(c1) * inv + Color.green(c2) * ratio);
        int b = Math.round(Color.blue(c1) * inv + Color.blue(c2) * ratio);
        return Color.rgb(r, g, b);
    }
}
