package org.busya.contacts.model;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class Contact {
    public String id = "";
    public long systemContactId = -1;
    public boolean systemDirty = false;
    public boolean isMeCard = false;
    public boolean isPrivate = false;
    public long deletedAt = 0L; // >0 means in Trash (auto-purged after 30 days)
    public String customRingtoneUri = "";
    public String customRingtoneTitle = "";

    public String prefix = "";
    public String firstName = "";
    public String lastName = "";
    public String middleName = "";
    public String nickname = "";
    public String phoneticName = "";
    public String department = "";
    public int preferredSimSlot = -1; // -1 = default/ask, 0 = SIM 1, 1 = SIM 2
    public int importance = 5;
    public String dob = "";
    public boolean favorite = false;
    public String avatarType = ""; // "", "image", "emoji"
    public String avatar = "";     // base64 jpeg or emoji char

    // Business Requisites (for legal entities / sole proprietors)
    public String inn = "";
    public String ogrn = "";
    public String bik = "";
    public String checkingAccount = "";

    // Personal CRM: Keep-in-Touch & Interaction Timeline
    public int keepInTouchDays = 0; // 0 = off, 7, 14, 30, 90, 180
    public long lastContactedAt = 0L;
    public List<TimelineNote> timeline = new ArrayList<>();

    // ICE (In Case of Emergency) & Medical ID
    public boolean isIceEmergency = false;
    public String bloodType = "";
    public String allergies = "";
    public String medications = "";
    public String medicalConditions = "";
    public String omsPolicy = "";

    public List<String> organizations = new ArrayList<>();
    public List<TypedValue> jobs = new ArrayList<>();
    public List<TypedValue> websites = new ArrayList<>();
    public List<TypedValue> banks = new ArrayList<>();
    public List<TypedValue> paymentSystems = new ArrayList<>();
    public List<TypedValue> bankCards = new ArrayList<>();
    public boolean bankCardsProtected = false;
    public String bankCardsPinHash = "";
    public List<SbpItem> sbpNumbers = new ArrayList<>();

    public List<CatValue> phones = new ArrayList<>();
    public List<CatValue> messengers = new ArrayList<>();
    public List<EmailItem> emails = new ArrayList<>();
    public List<CatValue> socials = new ArrayList<>();

    public List<TypedValue> events = new ArrayList<>();
    public List<RelatedPerson> relations = new ArrayList<>();
    public List<AddressItem> addresses = new ArrayList<>();
    public List<String> groups = new ArrayList<>();
    public String notes = "";

    public boolean isBankCardsPinProtected() {
        return bankCardsProtected && bankCardsPinHash != null && !bankCardsPinHash.isEmpty();
    }

    public static String maskCardNumber(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "•••• ••••";
        String digits = raw.replaceAll("[^0-9]", "");
        if (digits.length() >= 4) {
            return "•••• •••• •••• " + digits.substring(digits.length() - 4);
        }
        return "•••• ••••";
    }

    public boolean hasBusinessRequisites() {
        return !inn.isEmpty() || !ogrn.isEmpty() || !bik.isEmpty() || !checkingAccount.isEmpty();
    }

    public boolean hasMedicalInfo() {
        return !bloodType.isEmpty() || !allergies.isEmpty() || !medications.isEmpty()
                || !medicalConditions.isEmpty() || !omsPolicy.isEmpty();
    }

    public static class TimelineNote {
        public long timestamp;
        public String text;

        public TimelineNote(long timestamp, String text) {
            this.timestamp = timestamp;
            this.text = text != null ? text : "";
        }
    }

    public static class TypedValue {
        public String type;
        public String val;
        public TypedValue(String type, String val) {
            this.type = type != null ? type : "";
            this.val = val != null ? val : "";
        }
    }

    public static class CatValue {
        public String cat;
        public String val;
        public CatValue(String cat, String val) {
            this.cat = cat != null ? cat : "";
            this.val = val != null ? val : "";
        }
    }

    public static class EmailItem {
        public String cat;
        public String emailType;
        public String val;
        public EmailItem(String cat, String emailType, String val) {
            this.cat = cat != null ? cat : "Gmail";
            this.emailType = emailType != null ? emailType : "Домашняя";
            this.val = val != null ? val : "";
        }
    }

    public static class SbpItem {
        public String type;
        public String bank;
        public String val;
        public SbpItem(String type, String bank, String val) {
            this.type = type != null ? type : "Основной";
            this.bank = bank != null ? bank : "";
            this.val = val != null ? val : "";
        }
    }

    public static class RelatedPerson {
        public String type;
        public String targetId;
        public String targetName;
        public RelatedPerson(String type, String targetId, String targetName) {
            this.type = type != null ? type : "Друг";
            this.targetId = targetId != null ? targetId : "";
            this.targetName = targetName != null ? targetName : "";
        }
    }

    public static class AddressItem {
        public String type = "Домашний";
        public String country = "";
        public String district = "";
        public String region = "";
        public String city = "";
        public String village = "";
        public String street = "";
        public String house = "";
        public String entrance = "";
        public String floor = "";
        public String apt = "";
        public String zip = "";
        public String pobox = "";

        public boolean hasAnyValue() {
            return !country.isEmpty() || !district.isEmpty() || !region.isEmpty()
                    || !city.isEmpty() || !village.isEmpty() || !street.isEmpty()
                    || !house.isEmpty() || !entrance.isEmpty() || !floor.isEmpty()
                    || !apt.isEmpty() || !zip.isEmpty() || !pobox.isEmpty();
        }

        public String toMapQuery() {
            StringBuilder sb = new StringBuilder();
            String[] parts = {country, region, district, city, village, street, house, zip};
            for (String p : parts) {
                if (p != null && !p.trim().isEmpty()) {
                    if (sb.length() > 0) sb.append(", ");
                    sb.append(p.trim());
                }
            }
            return sb.toString();
        }

        public JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("type", type);
            o.put("country", country);
            o.put("district", district);
            o.put("region", region);
            o.put("city", city);
            o.put("village", village);
            o.put("street", street);
            o.put("house", house);
            o.put("entrance", entrance);
            o.put("floor", floor);
            o.put("apt", apt);
            o.put("zip", zip);
            o.put("pobox", pobox);
            return o;
        }

        public static AddressItem fromJson(JSONObject o) {
            AddressItem a = new AddressItem();
            if (o == null) return a;
            a.type = o.optString("type", "Домашний");
            a.country = o.optString("country", "");
            a.district = o.optString("district", "");
            a.region = o.optString("region", "");
            a.city = o.optString("city", "");
            a.village = o.optString("village", "");
            a.street = o.optString("street", "");
            a.house = o.optString("house", "");
            a.entrance = o.optString("entrance", "");
            a.floor = o.optString("floor", "");
            a.apt = o.optString("apt", "");
            a.zip = o.optString("zip", "");
            a.pobox = o.optString("pobox", "");
            return a;
        }
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("systemContactId", systemContactId);
        o.put("systemDirty", systemDirty);
        o.put("isMeCard", isMeCard);
        o.put("isPrivate", isPrivate);
        o.put("deletedAt", deletedAt);
        o.put("customRingtoneUri", customRingtoneUri);
        o.put("customRingtoneTitle", customRingtoneTitle);
        o.put("prefix", prefix);
        o.put("firstName", firstName);
        o.put("lastName", lastName);
        o.put("middleName", middleName);
        o.put("nickname", nickname);
        o.put("phoneticName", phoneticName);
        o.put("department", department);
        o.put("preferredSimSlot", preferredSimSlot);
        o.put("importance", importance);
        o.put("dob", dob);
        o.put("favorite", favorite);
        o.put("avatarType", avatarType);
        o.put("avatar", avatar);
        o.put("notes", notes);

        o.put("inn", inn);
        o.put("ogrn", ogrn);
        o.put("bik", bik);
        o.put("checkingAccount", checkingAccount);

        o.put("keepInTouchDays", keepInTouchDays);
        o.put("lastContactedAt", lastContactedAt);
        JSONArray tlArr = new JSONArray();
        for (TimelineNote tn : timeline) {
            JSONObject to = new JSONObject();
            to.put("ts", tn.timestamp);
            to.put("text", tn.text);
            tlArr.put(to);
        }
        o.put("timeline", tlArr);

        o.put("isIceEmergency", isIceEmergency);
        o.put("bloodType", bloodType);
        o.put("allergies", allergies);
        o.put("medications", medications);
        o.put("medicalConditions", medicalConditions);
        o.put("omsPolicy", omsPolicy);

        JSONArray orgsArr = new JSONArray();
        for (String s : organizations) orgsArr.put(s);
        o.put("organizations", orgsArr);
        o.put("organization", organizations.isEmpty() ? "" : organizations.get(0));

        o.put("jobs", typedListToJson(jobs));
        o.put("websites", typedListToJson(websites));
        o.put("banks", typedListToJson(banks));
        o.put("paymentSystems", typedListToJson(paymentSystems));
        o.put("bankCards", typedListToJson(bankCards));
        o.put("bankCardsProtected", bankCardsProtected);
        o.put("bankCardsPinHash", bankCardsPinHash);
        o.put("events", typedListToJson(events));

        JSONArray relArr = new JSONArray();
        for (RelatedPerson r : relations) {
            JSONObject ro = new JSONObject();
            ro.put("type", r.type);
            ro.put("targetId", r.targetId);
            ro.put("targetName", r.targetName);
            relArr.put(ro);
        }
        o.put("relations", relArr);

        JSONArray sbpArr = new JSONArray();
        for (SbpItem s : sbpNumbers) {
            JSONObject so = new JSONObject();
            so.put("type", s.type);
            so.put("bank", s.bank);
            so.put("val", s.val);
            sbpArr.put(so);
        }
        o.put("sbpNumbers", sbpArr);

        o.put("phones", catListToJson(phones));
        o.put("messengers", catListToJson(messengers));

        JSONArray emArr = new JSONArray();
        for (EmailItem e : emails) {
            JSONObject eo = new JSONObject();
            eo.put("cat", e.cat);
            eo.put("emailType", e.emailType);
            eo.put("val", e.val);
            emArr.put(eo);
        }
        o.put("emails", emArr);
        o.put("socials", catListToJson(socials));

        JSONArray addrArr = new JSONArray();
        for (AddressItem a : addresses) addrArr.put(a.toJson());
        o.put("addresses", addrArr);

        JSONArray grpArr = new JSONArray();
        for (String g : groups) grpArr.put(g);
        o.put("groups", grpArr);

        return o;
    }

    public static Contact fromJson(JSONObject o) {
        Contact c = new Contact();
        if (o == null) return c;
        c.id = o.optString("id", String.valueOf(System.currentTimeMillis()));
        c.systemContactId = o.optLong("systemContactId", -1);
        c.systemDirty = o.optBoolean("systemDirty", false);
        c.isMeCard = o.optBoolean("isMeCard", false);
        c.isPrivate = o.optBoolean("isPrivate", false);
        c.deletedAt = o.optLong("deletedAt", 0L);
        c.customRingtoneUri = o.optString("customRingtoneUri", "");
        c.customRingtoneTitle = o.optString("customRingtoneTitle", "");
        c.prefix = o.optString("prefix", "");
        c.firstName = o.optString("firstName", "");
        c.lastName = o.optString("lastName", "");
        c.middleName = o.optString("middleName", "");
        if (c.firstName.isEmpty() && c.lastName.isEmpty() && o.has("name")) {
            String full = o.optString("name", "").trim();
            if (!full.isEmpty()) {
                String[] parts = full.split("\\s+");
                c.firstName = parts[0];
                if (parts.length > 1) {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 1; i < parts.length; i++) {
                        if (i > 1) sb.append(" ");
                        sb.append(parts[i]);
                    }
                    c.lastName = sb.toString();
                }
            }
        }
        c.nickname = o.optString("nickname", "");
        c.phoneticName = o.optString("phoneticName", "");
        c.department = o.optString("department", "");
        c.preferredSimSlot = o.optInt("preferredSimSlot", -1);
        c.importance = o.optInt("importance", 5);
        c.dob = o.optString("dob", "");
        c.favorite = o.optBoolean("favorite", false);
        c.avatarType = o.optString("avatarType", "");
        c.avatar = o.optString("avatar", "");
        if (c.avatarType.isEmpty() && !c.avatar.isEmpty()) {
            c.avatarType = "image";
        }
        c.notes = o.optString("notes", "");

        c.inn = o.optString("inn", "");
        c.ogrn = o.optString("ogrn", "");
        c.bik = o.optString("bik", "");
        c.checkingAccount = o.optString("checkingAccount", "");

        c.keepInTouchDays = o.optInt("keepInTouchDays", 0);
        c.lastContactedAt = o.optLong("lastContactedAt", 0L);
        JSONArray tlArr = o.optJSONArray("timeline");
        if (tlArr != null) {
            for (int i = 0; i < tlArr.length(); i++) {
                JSONObject to = tlArr.optJSONObject(i);
                if (to != null) {
                    String txt = to.optString("text", "").trim();
                    if (!txt.isEmpty()) {
                        c.timeline.add(new TimelineNote(to.optLong("ts", System.currentTimeMillis()), txt));
                    }
                }
            }
        }

        c.isIceEmergency = o.optBoolean("isIceEmergency", false);
        c.bloodType = o.optString("bloodType", "");
        c.allergies = o.optString("allergies", "");
        c.medications = o.optString("medications", "");
        c.medicalConditions = o.optString("medicalConditions", "");
        c.omsPolicy = o.optString("omsPolicy", "");

        JSONArray orgs = o.optJSONArray("organizations");
        if (orgs != null) {
            for (int i = 0; i < orgs.length(); i++) {
                String v = orgs.optString(i, "").trim();
                if (!v.isEmpty()) c.organizations.add(v);
            }
        } else {
            String legacyOrg = o.optString("organization", "").trim();
            if (!legacyOrg.isEmpty()) c.organizations.add(legacyOrg);
        }

        c.jobs = jsonToTypedList(o.optJSONArray("jobs"));
        if (c.jobs.isEmpty()) {
            String jt = o.optString("jobTitle", "").trim();
            if (!jt.isEmpty()) c.jobs.add(new TypedValue("Основная", jt));
        }
        c.websites = jsonToTypedList(o.optJSONArray("websites"));
        if (c.websites.isEmpty()) {
            String ws = o.optString("website", "").trim();
            if (!ws.isEmpty()) c.websites.add(new TypedValue("Личный", ws));
        }
        c.banks = jsonToTypedList(o.optJSONArray("banks"));
        if (c.banks.isEmpty()) {
            String bk = o.optString("bank", "").trim();
            if (!bk.isEmpty()) c.banks.add(new TypedValue("Основной", bk));
        }
        c.paymentSystems = jsonToTypedList(o.optJSONArray("paymentSystems"));
        c.bankCards = jsonToTypedList(o.optJSONArray("bankCards"));
        c.bankCardsProtected = o.optBoolean("bankCardsProtected", false);
        c.bankCardsPinHash = o.optString("bankCardsPinHash", "");
        c.events = jsonToTypedList(o.optJSONArray("events"));

        JSONArray rels = o.optJSONArray("relations");
        if (rels != null) {
            for (int i = 0; i < rels.length(); i++) {
                JSONObject ro = rels.optJSONObject(i);
                if (ro != null) {
                    String tn = ro.optString("targetName", "").trim();
                    String tid = ro.optString("targetId", "").trim();
                    if (!tn.isEmpty() || !tid.isEmpty()) {
                        c.relations.add(new RelatedPerson(ro.optString("type", "Друг"), tid, tn));
                    }
                }
            }
        }

        JSONArray sbps = o.optJSONArray("sbpNumbers");
        if (sbps != null) {
            for (int i = 0; i < sbps.length(); i++) {
                JSONObject so = sbps.optJSONObject(i);
                if (so != null) {
                    String v = so.optString("val", "").trim();
                    if (!v.isEmpty()) {
                        c.sbpNumbers.add(new SbpItem(so.optString("type", "Основной"), so.optString("bank", ""), v));
                    }
                }
            }
        }

        c.phones = jsonToCatList(o.optJSONArray("phones"), "Мобильный");
        c.messengers = jsonToCatList(o.optJSONArray("messengers"), "WhatsApp*");

        JSONArray ems = o.optJSONArray("emails");
        if (ems != null) {
            for (int i = 0; i < ems.length(); i++) {
                JSONObject eo = ems.optJSONObject(i);
                if (eo != null) {
                    String v = eo.optString("val", "").trim();
                    if (!v.isEmpty()) {
                        c.emails.add(new EmailItem(eo.optString("cat", "Gmail"), eo.optString("emailType", "Домашняя"), v));
                    }
                }
            }
        }
        c.socials = jsonToCatList(o.optJSONArray("socials"), "VK");

        JSONArray addrs = o.optJSONArray("addresses");
        if (addrs != null) {
            for (int i = 0; i < addrs.length(); i++) {
                AddressItem a = AddressItem.fromJson(addrs.optJSONObject(i));
                if (a.hasAnyValue()) c.addresses.add(a);
            }
        } else if (o.has("addressObj")) {
            AddressItem a = AddressItem.fromJson(o.optJSONObject("addressObj"));
            if (a.hasAnyValue()) c.addresses.add(a);
        }

        JSONArray grps = o.optJSONArray("groups");
        if (grps != null) {
            for (int i = 0; i < grps.length(); i++) {
                String g = grps.optString(i, "").trim();
                if (!g.isEmpty()) c.groups.add(g);
            }
        }
        return c;
    }

    private static JSONArray typedListToJson(List<TypedValue> list) throws JSONException {
        JSONArray arr = new JSONArray();
        for (TypedValue tv : list) {
            JSONObject o = new JSONObject();
            o.put("type", tv.type);
            o.put("val", tv.val);
            arr.put(o);
        }
        return arr;
    }

    private static List<TypedValue> jsonToTypedList(JSONArray arr) {
        List<TypedValue> list = new ArrayList<>();
        if (arr == null) return list;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null) {
                String v = o.optString("val", "").trim();
                if (!v.isEmpty()) list.add(new TypedValue(o.optString("type", ""), v));
            }
        }
        return list;
    }

    private static JSONArray catListToJson(List<CatValue> list) throws JSONException {
        JSONArray arr = new JSONArray();
        for (CatValue cv : list) {
            JSONObject o = new JSONObject();
            o.put("cat", cv.cat);
            o.put("val", cv.val);
            arr.put(o);
        }
        return arr;
    }

    private static List<CatValue> jsonToCatList(JSONArray arr, String defCat) {
        List<CatValue> list = new ArrayList<>();
        if (arr == null) return list;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null) {
                String v = o.optString("val", "").trim();
                if (!v.isEmpty()) list.add(new CatValue(o.optString("cat", defCat), v));
            }
        }
        return list;
    }
}
