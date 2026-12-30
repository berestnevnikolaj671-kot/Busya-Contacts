package org.busya.contacts.i18n;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

public class I18n {
    private static final String PREFS = "busya_contacts_prefs";
    private static final String KEY_LANG = "contacts_lang";

    public static class LangMeta {
        public final String code;
        public final String flag;
        public final String name;
        public final boolean rtl;

        public LangMeta(String code, String flag, String name, boolean rtl) {
            this.code = code;
            this.flag = flag;
            this.name = name;
            this.rtl = rtl;
        }

        public String displayLabel() {
            return flag + " " + name;
        }
    }

    private static boolean initialized = false;
    private static final List<LangMeta> languageList = new ArrayList<>();
    private static final Map<String, LangMeta> languageMap = new HashMap<>();
    private static final Map<String, Map<String, String>> translations = new HashMap<>();
    private static String currentLang = "ru";

    public static synchronized void init(Context ctx) {
        if (initialized) return;
        try {
            BufferedReader br = new BufferedReader(
                    new InputStreamReader(ctx.getAssets().open("i18n.json"), StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();

            JSONObject root = new JSONObject(sb.toString());
            JSONArray order = root.getJSONArray("order");
            JSONObject langs = root.getJSONObject("languages");

            for (int i = 0; i < order.length(); i++) {
                String code = order.getString(i);
                JSONObject lo = langs.getJSONObject(code);
                LangMeta meta = new LangMeta(
                        code,
                        lo.getString("flag"),
                        lo.getString("name"),
                        lo.optBoolean("rtl", false)
                );
                languageList.add(meta);
                languageMap.put(code, meta);

                Map<String, String> map = new HashMap<>();
                JSONObject strObj = lo.getJSONObject("strings");
                Iterator<String> it = strObj.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    map.put(k, strObj.optString(k, ""));
                }
                translations.put(code, map);
            }
            initialized = true;
        } catch (Exception e) {
            e.printStackTrace();
        }

        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String saved = sp.getString(KEY_LANG, "ru");
        if (languageMap.containsKey(saved)) {
            currentLang = saved;
        } else {
            currentLang = "ru";
        }
    }

    public static String t(String key) {
        Map<String, String> cur = translations.get(currentLang);
        if (cur != null) {
            String val = cur.get(key);
            if (val != null && !val.isEmpty()) return val;
        }
        Map<String, String> fallback = translations.get("ru");
        if (fallback != null) {
            String val = fallback.get(key);
            if (val != null && !val.isEmpty()) return val;
        }
        return key;
    }

    public static String getCurrentLang() {
        return currentLang;
    }

    public static LangMeta getCurrentLangMeta() {
        LangMeta m = languageMap.get(currentLang);
        if (m != null) return m;
        return new LangMeta("ru", "🇷🇺", "Русский", false);
    }

    public static List<LangMeta> getLanguages() {
        return languageList;
    }

    public static boolean isRtl() {
        LangMeta m = languageMap.get(currentLang);
        return m != null && m.rtl;
    }

    public static void setLanguage(Context ctx, String code) {
        if (languageMap.containsKey(code)) {
            currentLang = code;
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_LANG, code)
                    .apply();
            org.busya.contacts.FavoritesWidgetProvider.refreshAllWidgets(ctx);
        }
    }

    public static void applyLayoutDirection(Activity activity) {
        if (activity == null || activity.getWindow() == null) return;
        View decor = activity.getWindow().getDecorView();
        decor.setLayoutDirection(isRtl() ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
    }

    public static void applyDialogLayoutDirection(Dialog dlg) {
        if (dlg == null || dlg.getWindow() == null) return;
        View decor = dlg.getWindow().getDecorView();
        decor.setLayoutDirection(isRtl() ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
    }
}
