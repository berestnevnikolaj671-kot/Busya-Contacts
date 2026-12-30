package org.busya.contacts.data;

import android.content.Context;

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

public class ReferenceData {
    private static boolean loaded = false;

    public static List<String> countries = new ArrayList<>();
    public static List<String> banks = new ArrayList<>();
    public static List<String> sbpBanks = new ArrayList<>();
    public static List<String> paymentSystems = new ArrayList<>();
    public static List<String> districts = new ArrayList<>();
    public static List<String> regions = new ArrayList<>();
    public static List<String> cities = new ArrayList<>();
    public static List<String> villages = new ArrayList<>();
    public static List<String> defaultGroups = new ArrayList<>();
    public static List<String> emojis = new ArrayList<>();

    public static Map<String, List<String>> fieldTypes = new HashMap<>();
    public static Map<String, List<String>> categories = new HashMap<>();
    public static Map<String, String> emailDomains = new HashMap<>();

    public static synchronized void init(Context ctx) {
        if (loaded) return;
        try {
            BufferedReader br = new BufferedReader(
                    new InputStreamReader(ctx.getAssets().open("reference_data.json"), StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();

            JSONObject root = new JSONObject(sb.toString());
            countries = toList(root.optJSONArray("countries"));
            banks = toList(root.optJSONArray("banks"));
            sbpBanks = toList(root.optJSONArray("sbpBanks"));
            paymentSystems = toList(root.optJSONArray("paymentSystems"));
            districts = toList(root.optJSONArray("districts"));
            regions = toList(root.optJSONArray("regions"));
            cities = toList(root.optJSONArray("cities"));
            villages = toList(root.optJSONArray("villages"));
            defaultGroups = toList(root.optJSONArray("defaultGroups"));
            emojis = toList(root.optJSONArray("emojis"));

            parseMapOfLists(root.optJSONObject("fieldTypes"), fieldTypes);
            parseMapOfLists(root.optJSONObject("categories"), categories);

            JSONObject doms = root.optJSONObject("emailDomains");
            if (doms != null) {
                Iterator<String> it = doms.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    emailDomains.put(k, doms.optString(k, ""));
                }
            }
            loaded = true;
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private static List<String> toList(JSONArray arr) {
        List<String> list = new ArrayList<>();
        if (arr == null) return list;
        for (int i = 0; i < arr.length(); i++) {
            list.add(arr.optString(i, ""));
        }
        return list;
    }

    private static void parseMapOfLists(JSONObject obj, Map<String, List<String>> target) {
        if (obj == null) return;
        Iterator<String> it = obj.keys();
        while (it.hasNext()) {
            String k = it.next();
            target.put(k, toList(obj.optJSONArray(k)));
        }
    }

    public static List<String> getFieldTypes(String kind) {
        List<String> l = fieldTypes.get(kind);
        return l != null ? l : new ArrayList<>();
    }

    public static List<String> getCategories(String kind) {
        List<String> l = categories.get(kind);
        return l != null ? l : new ArrayList<>();
    }

    private static boolean villagesLoaded = false;

    public static synchronized List<String> getVillages(Context ctx) {
        if (villagesLoaded && !villages.isEmpty()) return villages;
        List<String> loadedList = new ArrayList<>();
        try {
            BufferedReader br = new BufferedReader(
                    new InputStreamReader(ctx.getAssets().open("villages.txt"), StandardCharsets.UTF_8));
            String line;
            while ((line = br.readLine()) != null) {
                String t = line.trim();
                if (!t.isEmpty()) loadedList.add(t);
            }
            br.close();
        } catch (Exception e) {
            e.printStackTrace();
        }
        if (!loadedList.isEmpty()) {
            villages = loadedList;
            villagesLoaded = true;
        }
        return villages;
    }

    public static boolean isCustomOptionLabel(String val) {
        if (val == null) return false;
        String low = val.trim().toLowerCase();
        String locOther = org.busya.contacts.i18n.I18n.t("other_option").trim().toLowerCase();
        String locCustom = org.busya.contacts.i18n.I18n.t("custom_option").trim().toLowerCase();
        return low.equals("свой") || low.equals("своя") || low.equals("своё")
                || low.equals("свой банк") || low.equals("другой банк")
                || low.equals("другой") || low.equals("другая") || low.equals("другое")
                || (!locOther.isEmpty() && low.equals(locOther))
                || (!locCustom.isEmpty() && low.equals(locCustom))
                || low.startsWith("свой ") || low.startsWith("своя ") || low.startsWith("своё ")
                || low.startsWith("другой ") || low.startsWith("другая ") || low.startsWith("другое ");
    }

    public static String localizeLabel(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String t = raw.trim();
        switch (t) {
            case "Мобильный":
            case "Мобильная":
                return org.busya.contacts.i18n.I18n.t("lbl_mobile");
            case "Основной":
            case "Основная":
                return org.busya.contacts.i18n.I18n.t("lbl_main");
            case "Второстепенный":
            case "Второстепенная":
                return org.busya.contacts.i18n.I18n.t("lbl_secondary");
            case "Домашний":
            case "Домашняя":
                return org.busya.contacts.i18n.I18n.t("lbl_home");
            case "Рабочий":
            case "Рабочая":
                return org.busya.contacts.i18n.I18n.t("lbl_work");
            case "Личный":
                return org.busya.contacts.i18n.I18n.t("lbl_personal");
            case "Бизнес":
            case "Для бизнеса":
                return org.busya.contacts.i18n.I18n.t("lbl_business");
            case "Зарплатный":
                return org.busya.contacts.i18n.I18n.t("lbl_salary");
            case "Пенсионный":
                return org.busya.contacts.i18n.I18n.t("lbl_pension");
            case "Проводной":
                return org.busya.contacts.i18n.I18n.t("lbl_landline");
            case "Домашний факс":
                return org.busya.contacts.i18n.I18n.t("lbl_fax_home");
            case "Рабочий факс":
                return org.busya.contacts.i18n.I18n.t("lbl_fax_work");
            case "Факс":
                return org.busya.contacts.i18n.I18n.t("lbl_fax");
            case "Пейджер":
                return org.busya.contacts.i18n.I18n.t("lbl_pager");
            case "Виртуальный номер":
                return org.busya.contacts.i18n.I18n.t("lbl_virtual");
            case "Короткий номер":
                return org.busya.contacts.i18n.I18n.t("lbl_short_num");
            case "Горячая линия":
                return org.busya.contacts.i18n.I18n.t("lbl_hotline");
            case "Государственный":
            case "Государственная":
                return org.busya.contacts.i18n.I18n.t("lbl_gov");
            case "На ПК":
                return org.busya.contacts.i18n.I18n.t("lbl_pc");
            case "Дача":
                return org.busya.contacts.i18n.I18n.t("lbl_dacha");
            case "Квартира":
                return org.busya.contacts.i18n.I18n.t("lbl_apartment");
            case "Частный дом":
                return org.busya.contacts.i18n.I18n.t("lbl_private_house");
            case "Годовщина":
                return org.busya.contacts.i18n.I18n.t("lbl_anniversary");
            case "День знакомства":
                return org.busya.contacts.i18n.I18n.t("lbl_first_met");
            case "Свадьба":
                return org.busya.contacts.i18n.I18n.t("lbl_wedding");
            case "Профессиональный праздник":
                return org.busya.contacts.i18n.I18n.t("lbl_prof_holiday");
            case "Важная дата":
                return org.busya.contacts.i18n.I18n.t("lbl_important_date");
            case "Супруг(а)":
                return org.busya.contacts.i18n.I18n.t("rel_spouse");
            case "Мама":
                return org.busya.contacts.i18n.I18n.t("rel_mother");
            case "Папа":
                return org.busya.contacts.i18n.I18n.t("rel_father");
            case "Ребёнок":
                return org.busya.contacts.i18n.I18n.t("rel_child");
            case "Брат / Сестра":
                return org.busya.contacts.i18n.I18n.t("rel_sibling");
            case "Руководитель":
                return org.busya.contacts.i18n.I18n.t("rel_boss");
            case "Ассистент":
                return org.busya.contacts.i18n.I18n.t("rel_assistant");
            case "Коллега":
                return org.busya.contacts.i18n.I18n.t("rel_colleague");
            case "Партнёр":
                return org.busya.contacts.i18n.I18n.t("rel_partner");
            case "Друг":
                return org.busya.contacts.i18n.I18n.t("rel_friend");
            case "Коллеги по работе":
                return org.busya.contacts.i18n.I18n.t("grp_colleagues");
            case "Родственники":
                return org.busya.contacts.i18n.I18n.t("grp_relatives");
            case "Экстренные службы":
                return org.busya.contacts.i18n.I18n.t("grp_emergency");
            case "Важное":
                return org.busya.contacts.i18n.I18n.t("grp_important");
            case "Организации":
                return org.busya.contacts.i18n.I18n.t("grp_orgs");
            case "другой":
            case "Другой":
            case "Другая":
            case "Другое":
            case "Другой банк":
                return org.busya.contacts.i18n.I18n.t("other_option");
            case "Свой":
            case "Своя":
            case "Своё":
            case "Свой банк":
                return org.busya.contacts.i18n.I18n.t("custom_option");
            default:
                return raw;
        }
    }
}
