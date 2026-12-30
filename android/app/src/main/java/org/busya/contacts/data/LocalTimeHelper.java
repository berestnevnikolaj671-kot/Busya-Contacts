package org.busya.contacts.data;

import org.busya.contacts.model.Contact;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/**
 * 100% offline pre-call context helper:
 * 1) Resolves contact's UTC timezone offset from Russian regions/cities, world countries, or phone prefixes.
 * 2) Computes turning age / anniversary years and Zodiac sign key from date strings.
 */
public class LocalTimeHelper {

    public static class LocalTimeInfo {
        public final int utcOffsetMinutes;
        public final String formattedTime;
        public final String utcLabel;
        public final boolean isNightHours;

        public LocalTimeInfo(int utcOffsetMinutes, String formattedTime, String utcLabel, boolean isNightHours) {
            this.utcOffsetMinutes = utcOffsetMinutes;
            this.formattedTime = formattedTime;
            this.utcLabel = utcLabel;
            this.isNightHours = isNightHours;
        }
    }

    public static LocalTimeInfo resolveForContact(Contact c) {
        if (c == null) return null;
        Integer offsetMin = null;

        // 1. Check addresses first (city -> region -> country)
        for (Contact.AddressItem a : c.addresses) {
            offsetMin = resolveFromAddress(a);
            if (offsetMin != null) break;
        }

        // 2. Fallback to phone country / Russian regional area code
        if (offsetMin == null) {
            for (Contact.CatValue p : c.phones) {
                offsetMin = resolveFromPhone(p.val);
                if (offsetMin != null) break;
            }
        }

        if (offsetMin == null) return null;
        return computeAtOffset(offsetMin);
    }

    public static LocalTimeInfo computeAtOffset(int offsetMinutes) {
        long utcNowMs = System.currentTimeMillis();
        Calendar cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        cal.setTimeInMillis(utcNowMs + offsetMinutes * 60_000L);
        int hour = cal.get(Calendar.HOUR_OF_DAY);
        int min = cal.get(Calendar.MINUTE);
        String hm = String.format(Locale.ROOT, "%02d:%02d", hour, min);

        int sign = offsetMinutes >= 0 ? 1 : -1;
        int abs = Math.abs(offsetMinutes);
        int oh = abs / 60;
        int om = abs % 60;
        String utcLbl = om == 0
                ? String.format(Locale.ROOT, "UTC%s%d", sign >= 0 ? "+" : "-", oh)
                : String.format(Locale.ROOT, "UTC%s%d:%02d", sign >= 0 ? "+" : "-", oh, om);

        boolean night = (hour >= 23 || hour < 8);
        return new LocalTimeInfo(offsetMinutes, hm, utcLbl, night);
    }

    private static Integer resolveFromAddress(Contact.AddressItem a) {
        if (a == null) return null;
        String city = a.city != null ? a.city.trim().toLowerCase(Locale.ROOT) : "";
        String reg = a.region != null ? a.region.trim().toLowerCase(Locale.ROOT) : "";
        String country = a.country != null ? a.country.trim().toLowerCase(Locale.ROOT) : "";

        // Russian timezones by region / city (UTC+2 .. UTC+12)
        String ruLoc = city + " " + reg;
        if (!ruLoc.trim().isEmpty()) {
            if (containsAny(ruLoc, "калининград")) return 120; // UTC+2
            if (containsAny(ruLoc, "камчат", "чукот", "анадырь", "петропавловск-камчат")) return 720; // UTC+12
            if (containsAny(ruLoc, "магадан", "сахалин", "южно-сахалинск", "среднеколымск")) return 660; // UTC+11
            if (containsAny(ruLoc, "владивосток", "приморск", "хабаровск", "еврейск", "биробиджан")) return 600; // UTC+10
            if (containsAny(ruLoc, "якутск", "саха", "якути", "амурск", "благовещенск", "забайкаль", "чита")) return 540; // UTC+9
            if (containsAny(ruLoc, "иркутск", "буряти", "улан-удэ")) return 480; // UTC+8
            if (containsAny(ruLoc, "новосибирск", "красноярск", "кемеров", "кузбасс", "томск", "барнаул", "алтай", "хакаси", "абакан", "тыва", "тува", "кызыл")) return 420; // UTC+7
            if (containsAny(ruLoc, "омск")) return 360; // UTC+6
            if (containsAny(ruLoc, "екатеринбург", "свердловск", "челябинск", "тюмен", "перм", "башкортостан", "башкир", "уфа", "оренбург", "курган", "ханты-манс", "ямало-ненец", "сургут", "салехард")) return 300; // UTC+5
            if (containsAny(ruLoc, "самар", "саратов", "удмурт", "ижевск", "ульяновск", "астрахан", "тольятти")) return 240; // UTC+4
            if (containsAny(ruLoc, "москв", "санкт-петербург", "петербург", "казань", "татарстан", "нижний новгород", "нижегород", "ростов", "краснодар", "сочи", "воронеж", "волгоград", "крым", "севастополь", "минск", "брест", "гродно", "гомель", "витебск", "могилев", "могилёв")) return 180; // UTC+3
        }

        if (!country.isEmpty()) {
            if (containsAny(country, "росси", "russia", "беларус", "белорус", "belarus", "турци", "turkey", "саудовск", "saudi")) return 180;
            if (containsAny(country, "украин", "ukraine", "финлянд", "finland", "египет", "egypt", "израил", "israel", "греци", "greece", "литв", "латви", "эстони", "молдов")) return 120;
            if (containsAny(country, "иран", "iran")) return 210; // UTC+3:30
            if (containsAny(country, "азербайджан", "azerbaijan", "армени", "armenia", "грузи", "georgia", "оаэ", "эмират", "uae")) return 240; // UTC+4
            if (containsAny(country, "казахстан", "kazakhstan", "узбекистан", "uzbekistan", "таджикистан", "туркменистан", "пакистан")) return 300; // UTC+5
            if (containsAny(country, "индия", "индии", "india")) return 330; // UTC+5:30
            if (containsAny(country, "кыргыз", "киргиз", "kyrgyz")) return 360; // UTC+6
            if (containsAny(country, "таиланд", "вьетнам", "индонези")) return 420; // UTC+7
            if (containsAny(country, "китай", "china", "тайвань", "taiwan", "монголи", "mongolia", "сингапур", "гонконг")) return 480; // UTC+8
            if (containsAny(country, "япони", "japan", "коре", "korea")) return 540; // UTC+9
            if (containsAny(country, "германи", "germany", "итали", "italy", "испани", "spain", "франци", "france", "польш", "poland", "швеци", "sweden", "словени", "slovenia", "серби", "serbia", "словаки", "slovakia", "македони", "macedonia", "чехи", "австри", "швейцари", "норвеги")) return 60; // UTC+1
            if (containsAny(country, "великобритан", "united kingdom", "англи", "шотланд", "уэльс", "ирланди", "ireland", "португали", "portugal", "фарер", "faroe", "исланди")) return 0; // UTC+0
            if (containsAny(country, "бразили", "аргентин")) return -180; // UTC-3
            if (containsAny(country, "сша", "usa", "соединенные штаты", "соединённые штаты", "канад", "canada")) return -300; // UTC-5
        }
        return null;
    }

    public static Integer resolveFromPhone(String rawPhone) {
        if (rawPhone == null) return null;
        String trimmed = rawPhone.trim();
        String d = trimmed.replaceAll("\\D", "");
        if (d.isEmpty()) return null;

        boolean hasPlus = trimmed.startsWith("+") || trimmed.startsWith("00");
        if (!hasPlus && d.length() == 11 && d.startsWith("8")) {
            d = "7" + d.substring(1);
            hasPlus = true;
        } else if (!hasPlus && d.length() == 11 && d.startsWith("7")) {
            hasPlus = true;
        }
        if (!hasPlus) return null;

        if (d.startsWith("7") && d.length() >= 4) {
            String sub3 = d.substring(1, 4);
            // Kazakhstan +7 6xx / +7 7xx
            if (sub3.startsWith("6") || sub3.startsWith("7")) return 300; // UTC+5
            // Russian city / regional landlines
            if ("401".equals(sub3)) return 120; // Kaliningrad UTC+2
            if (containsExact(sub3, "846", "848", "845", "341", "842", "851")) return 240; // UTC+4
            if (containsExact(sub3, "343", "351", "345", "342", "347", "353", "352", "346", "349")) return 300; // UTC+5
            if ("381".equals(sub3)) return 360; // Omsk UTC+6
            if (containsExact(sub3, "383", "391", "384", "382", "385", "388", "390", "394")) return 420; // UTC+7
            if (containsExact(sub3, "395", "301")) return 480; // UTC+8
            if (containsExact(sub3, "411", "416", "302")) return 540; // UTC+9
            if (containsExact(sub3, "423", "421", "426")) return 600; // UTC+10
            if (containsExact(sub3, "413", "424")) return 660; // UTC+11
            if (containsExact(sub3, "415", "427")) return 720; // UTC+12
            return 180; // Default Russia (Moscow UTC+3)
        }

        if (d.startsWith("375")) return 180; // Belarus
        if (d.startsWith("380")) return 120; // Ukraine
        if (d.startsWith("998") || d.startsWith("992") || d.startsWith("993")) return 300; // UZ/TJ/TM
        if (d.startsWith("996")) return 360; // KG
        if (d.startsWith("994") || d.startsWith("374") || d.startsWith("995") || d.startsWith("971")) return 240; // AZ/AM/GE/UAE
        if (d.startsWith("976") || d.startsWith("886") || d.startsWith("852") || d.startsWith("86") || d.startsWith("65")) return 480; // MN/TW/HK/CN/SG
        if (d.startsWith("850") || d.startsWith("82") || d.startsWith("81")) return 540; // KP/KR/JP
        if (d.startsWith("98")) return 210; // Iran UTC+3:30
        if (d.startsWith("91")) return 330; // India UTC+5:30
        if (d.startsWith("90") || d.startsWith("966")) return 180; // TR / SA
        if (d.startsWith("20") || d.startsWith("358") || d.startsWith("972")) return 120; // EG / FI / IL
        if (d.startsWith("298") || d.startsWith("353") || d.startsWith("351") || d.startsWith("44")) return 0; // FO / IE / PT / UK
        if (d.startsWith("389") || d.startsWith("386") || d.startsWith("381") || d.startsWith("421")
                || d.startsWith("49") || d.startsWith("48") || d.startsWith("46")
                || d.startsWith("39") || d.startsWith("34") || d.startsWith("33")) return 60; // Central Europe UTC+1
        if (d.startsWith("1") && d.length() >= 11) return -300; // US / Canada EST baseline
        return null;
    }

    private static boolean containsAny(String haystack, String... needles) {
        for (String n : needles) {
            if (haystack.contains(n)) return true;
        }
        return false;
    }

    private static boolean containsExact(String val, String... candidates) {
        for (String c : candidates) {
            if (val.equals(c)) return true;
        }
        return false;
    }

    /**
     * Extracts [day, month, year] where year is 0 if year-less. Returns null if invalid.
     */
    public static int[] parseDayMonthYear(String s) {
        if (s == null) return null;
        String t = s.trim();
        if (t.isEmpty()) return null;
        int[] dm = BirthdayReminderReceiver.parseDayMonth(t);
        if (dm == null) return null;
        int year = 0;
        try {
            if (!t.startsWith("--")) {
                if (t.matches("^\\d{8}([T ].*)?$")) {
                    year = Integer.parseInt(t.substring(0, 4));
                } else if (t.matches("^\\d{4}-\\d{1,2}-\\d{1,2}.*")) {
                    year = Integer.parseInt(t.substring(0, 4));
                } else {
                    String[] p = t.split("[./-]");
                    if (p.length >= 3) {
                        String yPart = p[2].replaceAll("\\D.*$", "");
                        if (yPart.length() == 4) {
                            year = Integer.parseInt(yPart);
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
        if (year < 1850 || year > 2200) year = 0;
        return new int[]{dm[0], dm[1], year};
    }

    /**
     * Returns how many years the person/event turns on their next occurrence (or today if today is the date),
     * or -1 if year is unknown.
     */
    public static int computeTurningYears(String dateStr) {
        int[] dmy = parseDayMonthYear(dateStr);
        if (dmy == null || dmy[2] <= 0) return -1;
        Calendar now = Calendar.getInstance();
        int curYear = now.get(Calendar.YEAR);
        int curMonth = now.get(Calendar.MONTH) + 1;
        int curDay = now.get(Calendar.DAY_OF_MONTH);
        int eventYear = curYear;
        if (curMonth > dmy[1] || (curMonth == dmy[1] && curDay > dmy[0])) {
            eventYear = curYear + 1;
        }
        int turning = eventYear - dmy[2];
        return turning >= 0 ? turning : -1;
    }

    /**
     * Returns i18n key zodiac_1 (Aries) .. zodiac_12 (Pisces).
     */
    public static String computeZodiacKey(int day, int month) {
        if (!BirthdayReminderReceiver.isValidDayMonth(day, month)) return "";
        switch (month) {
            case 1: return day >= 20 ? "zodiac_11" : "zodiac_10"; // Aquarius / Capricorn
            case 2: return day >= 19 ? "zodiac_12" : "zodiac_11"; // Pisces / Aquarius
            case 3: return day >= 21 ? "zodiac_1"  : "zodiac_12"; // Aries / Pisces
            case 4: return day >= 20 ? "zodiac_2"  : "zodiac_1";  // Taurus / Aries
            case 5: return day >= 21 ? "zodiac_3"  : "zodiac_2";  // Gemini / Taurus
            case 6: return day >= 21 ? "zodiac_4"  : "zodiac_3";  // Cancer / Gemini
            case 7: return day >= 23 ? "zodiac_5"  : "zodiac_4";  // Leo / Cancer
            case 8: return day >= 23 ? "zodiac_6"  : "zodiac_5";  // Virgo / Leo
            case 9: return day >= 23 ? "zodiac_7"  : "zodiac_6";  // Libra / Virgo
            case 10: return day >= 23 ? "zodiac_8" : "zodiac_7";  // Scorpio / Libra
            case 11: return day >= 22 ? "zodiac_9" : "zodiac_8";  // Sagittarius / Scorpio
            case 12: return day >= 22 ? "zodiac_10" : "zodiac_9"; // Capricorn / Sagittarius
            default: return "";
        }
    }
}
