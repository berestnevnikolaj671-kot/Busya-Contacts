package org.busya.contacts.data;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.util.AtomicFile;

import org.busya.contacts.FavoritesWidgetProvider;
import org.busya.contacts.MainActivity;
import org.busya.contacts.R;
import org.busya.contacts.i18n.I18n;
import org.busya.contacts.model.Contact;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class ContactRepository {
    private static final String PREFS = "busya_contacts_prefs";
    private static final String CONTACTS_FILE = "contacts_db.json";
    private static final String GROUPS_FILE = "groups_db.json";
    private static final String AUTO_BACKUP_DIR = "auto_backups";
    private static final int MAX_AUTO_BACKUPS = 7;
    private static final long TRASH_RETENTION_MS = 30L * 24L * 3600L * 1000L;

    private static ContactRepository instance;
    private final Context appCtx;
    private final SharedPreferences prefs;
    private final String internalNavToken = UUID.randomUUID().toString();

    private final List<Contact> contacts = new ArrayList<>();
    private final List<String> groups = new ArrayList<>();
    private boolean privateVaultUnlocked = false;
    private boolean decoyVaultActive = false;

    public static final String[] ALL_FIELD_KEYS = {
            "firstName", "lastName", "middleName", "address", "notes",
            "messengers", "socials", "phones", "emails", "dob",
            "organization", "website", "groups"
    };

    public static class DuplicatePair {
        public final Contact primary;
        public final Contact secondary;
        public final String reasonKey;

        public DuplicatePair(Contact primary, Contact secondary, String reasonKey) {
            this.primary = primary;
            this.secondary = secondary;
            this.reasonKey = reasonKey;
        }
    }

    public static class ShareFieldSelection {
        public boolean phones = true;
        public boolean emails = true;
        public boolean messengersSocials = true;
        public boolean orgWorkRequisites = true;
        public boolean financeSbp = true;
        public boolean addresses = true;
        public boolean notesDates = true;
    }

    private ContactRepository(Context ctx) {
        this.appCtx = ctx.getApplicationContext();
        this.prefs = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        ReferenceData.init(appCtx);
        I18n.init(appCtx);
        loadAll();
        purgeExpiredTrash();
    }

    public static synchronized ContactRepository get(Context ctx) {
        if (instance == null) {
            instance = new ContactRepository(ctx);
        }
        return instance;
    }

    public String getInternalNavToken() {
        return internalNavToken;
    }

    public synchronized void loadAll() {
        File cf = new File(appCtx.getFilesDir(), CONTACTS_FILE);
        if (cf.exists() || new File(appCtx.getFilesDir(), CONTACTS_FILE + ".bak").exists()) {
            try {
                String raw = readTextFile(cf);
                JSONArray arr = new JSONArray(raw);
                List<Contact> loaded = new ArrayList<>(arr.length());
                for (int i = 0; i < arr.length(); i++) {
                    loaded.add(Contact.fromJson(arr.optJSONObject(i)));
                }
                contacts.clear();
                contacts.addAll(loaded);
            } catch (Exception e) {
                e.printStackTrace();
            }
        } else {
            contacts.clear();
        }

        File gf = new File(appCtx.getFilesDir(), GROUPS_FILE);
        if (gf.exists() || new File(appCtx.getFilesDir(), GROUPS_FILE + ".bak").exists()) {
            try {
                String raw = readTextFile(gf);
                JSONArray arr = new JSONArray(raw);
                List<String> loadedGroups = new ArrayList<>();
                for (int i = 0; i < arr.length(); i++) {
                    String g = arr.optString(i, "").trim();
                    if (!g.isEmpty() && !containsGroupIgnoreCase(loadedGroups, g)) {
                        loadedGroups.add(g);
                    }
                }
                groups.clear();
                groups.addAll(loadedGroups);
            } catch (Exception e) {
                e.printStackTrace();
            }
        } else {
            groups.clear();
            groups.addAll(ReferenceData.defaultGroups);
            saveGroups();
        }
    }

    public synchronized void saveContacts() {
        try {
            JSONArray arr = new JSONArray();
            for (Contact c : contacts) arr.put(c.toJson());
            writeTextFile(new File(appCtx.getFilesDir(), CONTACTS_FILE), arr.toString());
            FavoritesWidgetProvider.refreshAllWidgets(appCtx);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public synchronized void saveGroups() {
        try {
            JSONArray arr = new JSONArray();
            for (String g : groups) arr.put(g);
            writeTextFile(new File(appCtx.getFilesDir(), GROUPS_FILE), arr.toString());
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public void disablePinnedShortcut(String contactId) {
        if (contactId == null || contactId.isEmpty()) return;
        if (Build.VERSION.SDK_INT >= 25) {
            try {
                ShortcutManager sm = appCtx.getSystemService(ShortcutManager.class);
                if (sm != null) {
                    sm.disableShortcuts(Collections.singletonList("contact_" + contactId), I18n.t("no_contacts"));
                }
            } catch (Exception ignored) {}
        }
    }

    public void refreshDynamicShortcuts() {
        if (Build.VERSION.SDK_INT < 25) return;
        try {
            ShortcutManager sm = appCtx.getSystemService(ShortcutManager.class);
            if (sm == null) return;

            ShortcutInfo sNew = new ShortcutInfo.Builder(appCtx, "dyn_new_contact")
                    .setShortLabel(I18n.t("new_contact"))
                    .setLongLabel(I18n.t("new_contact"))
                    .setIcon(Icon.createWithResource(appCtx, R.drawable.ic_sc_add))
                    .setIntent(new Intent("org.busya.contacts.SHORTCUT_NEW_CONTACT", null, appCtx, MainActivity.class))
                    .build();

            ShortcutInfo sDial = new ShortcutInfo.Builder(appCtx, "dyn_dialpad")
                    .setShortLabel(I18n.t("dialpad"))
                    .setLongLabel(I18n.t("dialpad"))
                    .setIcon(Icon.createWithResource(appCtx, R.drawable.ic_sc_dialpad))
                    .setIntent(new Intent("org.busya.contacts.SHORTCUT_DIALPAD", null, appCtx, MainActivity.class))
                    .build();

            ShortcutInfo sQr = new ShortcutInfo.Builder(appCtx, "dyn_my_qr")
                    .setShortLabel(I18n.t("my_qr_shortcut"))
                    .setLongLabel(I18n.t("my_qr_shortcut"))
                    .setIcon(Icon.createWithResource(appCtx, R.drawable.ic_sc_qr))
                    .setIntent(new Intent("org.busya.contacts.SHORTCUT_MY_QR", null, appCtx, MainActivity.class))
                    .build();

            ShortcutInfo sEv = new ShortcutInfo.Builder(appCtx, "dyn_events")
                    .setShortLabel(I18n.t("events_hub"))
                    .setLongLabel(I18n.t("events_hub"))
                    .setIcon(Icon.createWithResource(appCtx, R.drawable.ic_sc_events))
                    .setIntent(new Intent("org.busya.contacts.SHORTCUT_EVENTS", null, appCtx, MainActivity.class))
                    .build();

            sm.setDynamicShortcuts(Arrays.asList(sNew, sDial, sQr, sEv));
        } catch (Exception ignored) {}
    }

    // ==================== ACTIVE, TRASH, PRIVATE, ICE & ME CARD ====================

    public synchronized List<Contact> getContacts() {
        return getActiveContacts(isPrivateVaultAccessible());
    }

    public synchronized List<Contact> getAllRawActiveNonMeContacts() {
        List<Contact> out = new ArrayList<>();
        for (Contact c : contacts) {
            if (c.deletedAt == 0L && !c.isMeCard) {
                out.add(c);
            }
        }
        return out;
    }

    public synchronized List<Contact> getActiveContacts(boolean includePrivate) {
        List<Contact> out = new ArrayList<>();
        for (Contact c : contacts) {
            if (c.deletedAt > 0 || c.isMeCard) continue;
            if (c.isPrivate && !includePrivate) continue;
            out.add(c);
        }
        return out;
    }

    public synchronized List<Contact> getIceEmergencyContacts() {
        List<Contact> out = new ArrayList<>();
        boolean allowPrivate = isPrivateVaultAccessible();
        for (Contact c : contacts) {
            if (c.deletedAt > 0 || c.isMeCard) continue;
            if (c.isPrivate && !allowPrivate) continue;
            if (c.isIceEmergency) out.add(c);
        }
        sortContacts(out);
        return out;
    }

    public synchronized Contact findContactByPhone(String rawPhone, boolean includePrivate) {
        String norm = normalizePhoneDigits(rawPhone);
        if (norm.isEmpty()) return null;
        for (Contact c : contacts) {
            if (c.deletedAt > 0 || c.isMeCard) continue;
            if (c.isPrivate && !includePrivate) continue;
            for (Contact.CatValue p : c.phones) {
                if (SystemContactsManager.isSamePhoneNumber(rawPhone, p.val)) {
                    return c;
                }
            }
        }
        return null;
    }

    public synchronized void recordContactedNow(String contactId) {
        Contact c = findActiveById(contactId);
        if (c != null && !c.isMeCard) {
            c.lastContactedAt = System.currentTimeMillis();
            saveContacts();
        }
    }

    public synchronized List<Contact> getTrashContacts() {
        boolean allowPrivate = isPrivateVaultAccessible();
        List<Contact> out = new ArrayList<>();
        for (Contact c : contacts) {
            if (c.deletedAt > 0 && !c.isMeCard) {
                if (c.isPrivate && !allowPrivate) continue;
                out.add(c);
            }
        }
        Collections.sort(out, new Comparator<Contact>() {
            @Override public int compare(Contact a, Contact b) {
                return Long.compare(b.deletedAt, a.deletedAt);
            }
        });
        return out;
    }

    public synchronized int getTrashCount() {
        boolean allowPrivate = isPrivateVaultAccessible();
        int n = 0;
        for (Contact c : contacts) {
            if (c.deletedAt > 0 && !c.isMeCard) {
                if (c.isPrivate && !allowPrivate) continue;
                n++;
            }
        }
        return n;
    }

    public synchronized void purgeExpiredTrash() {
        long now = System.currentTimeMillis();
        boolean changed = false;
        final boolean autoSync = isAutoSyncSystem();
        final List<Long> sysIdsToDelete = new ArrayList<>();
        Iterator<Contact> it = contacts.iterator();
        while (it.hasNext()) {
            Contact c = it.next();
            if (c.deletedAt > 0 && (now - c.deletedAt) > TRASH_RETENTION_MS) {
                if (c.systemContactId > 0 && autoSync) {
                    sysIdsToDelete.add(c.systemContactId);
                }
                disablePinnedShortcut(c.id);
                it.remove();
                changed = true;
            }
        }
        if (changed) saveContacts();
        if (!sysIdsToDelete.isEmpty()) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    for (Long sysId : sysIdsToDelete) {
                        SystemContactsManager.deleteFromSystem(appCtx, sysId);
                    }
                }
            }).start();
        }
    }

    public synchronized Contact getMeContact() {
        for (Contact c : contacts) {
            if (c.isMeCard) return c;
        }
        return null;
    }

    public synchronized Contact getOrCreateMeContact() {
        Contact me = getMeContact();
        if (me == null) {
            me = new Contact();
            me.id = "me_profile";
            me.isMeCard = true;
            me.firstName = I18n.t("my_profile");
            contacts.add(me);
            saveContacts();
        }
        return me;
    }

    public synchronized Contact findById(String id) {
        if (id == null) return null;
        for (Contact c : contacts) {
            if (id.equals(c.id)) return c;
        }
        return null;
    }

    public synchronized Contact findActiveById(String id) {
        if (id == null) return null;
        for (Contact c : contacts) {
            if (id.equals(c.id) && c.deletedAt == 0L) return c;
        }
        return null;
    }

    public synchronized Contact findBySystemId(long systemId) {
        if (systemId <= 0) return null;
        for (Contact c : contacts) {
            if (c.systemContactId == systemId) return c;
        }
        return null;
    }

    public synchronized void upsertContact(Contact c) {
        upsertSingleInMemory(c);
        if (c.isPrivate) {
            disablePinnedShortcut(c.id);
        }
        saveContacts();
    }

    public synchronized void upsertContactsBatch(List<Contact> batch) {
        if (batch == null || batch.isEmpty()) return;
        for (Contact c : batch) {
            upsertSingleInMemory(c);
            if (c.isPrivate) {
                disablePinnedShortcut(c.id);
            }
        }
        saveContacts();
    }

    private void upsertSingleInMemory(Contact c) {
        if (c.id == null || c.id.isEmpty()) {
            c.id = System.currentTimeMillis() + "_" + (int) (Math.random() * 10000);
        }
        for (int i = 0; i < contacts.size(); i++) {
            if (contacts.get(i).id.equals(c.id)) {
                contacts.set(i, c);
                return;
            }
        }
        contacts.add(c);
    }

    public synchronized void moveToTrash(String id) {
        Contact c = findById(id);
        if (c != null) {
            disablePinnedShortcut(c.id);
            VcfShareProvider.clearSharedCache(appCtx);
            if (c.isMeCard) {
                contacts.remove(c);
            } else {
                c.deletedAt = System.currentTimeMillis();
            }
            saveContacts();
        }
    }

    public synchronized void restoreFromTrash(String id) {
        Contact c = findById(id);
        if (c != null) {
            c.deletedAt = 0L;
            saveContacts();
        }
    }

    public synchronized void deleteContact(String id) {
        moveToTrash(id);
    }

    public synchronized void deleteForever(String id) {
        disablePinnedShortcut(id);
        VcfShareProvider.clearSharedCache(appCtx);
        for (int i = 0; i < contacts.size(); i++) {
            if (contacts.get(i).id.equals(id)) {
                contacts.remove(i);
                break;
            }
        }
        saveContacts();
    }

    public synchronized void emptyTrash() {
        boolean allowPrivate = isPrivateVaultAccessible();
        VcfShareProvider.clearSharedCache(appCtx);
        Iterator<Contact> it = contacts.iterator();
        while (it.hasNext()) {
            Contact c = it.next();
            if (c.deletedAt > 0 && !c.isMeCard) {
                if (c.isPrivate && !allowPrivate) continue;
                disablePinnedShortcut(c.id);
                it.remove();
            }
        }
        saveContacts();
    }

    public synchronized void clearAllContacts() {
        for (Contact c : contacts) {
            disablePinnedShortcut(c.id);
        }
        VcfShareProvider.clearSharedCache(appCtx);
        contacts.clear();
        saveContacts();
    }

    public synchronized void clearAllFavorites() {
        final boolean syncSys = isAutoSyncSystem();
        final List<Long> sysIds = new ArrayList<>();
        for (Contact c : contacts) {
            if (c.deletedAt == 0 && c.favorite) {
                c.favorite = false;
                if (syncSys && c.systemContactId > 0 && !c.isPrivate) {
                    sysIds.add(c.systemContactId);
                }
            }
        }
        saveContacts();
        if (!sysIds.isEmpty()) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    for (Long id : sysIds) {
                        SystemContactsManager.updateStarred(appCtx, id, false);
                    }
                }
            }).start();
        }
    }

    // ==================== PRIVATE VAULT, DECOY PIN, AUTO-LOCK & FLAG_SECURE ====================

    public boolean hasPin() {
        return !prefs.getString("vault_pin_hash", "").isEmpty();
    }

    public void setPin(String plainPin) {
        String h = CryptoBackup.sha256(plainPin.trim());
        prefs.edit().putString("vault_pin_hash", h).apply();
        // If decoy PIN happened to match the new real PIN, clear decoy PIN so real PIN always wins
        if (h.equals(prefs.getString("vault_decoy_pin_hash", ""))) {
            prefs.edit().remove("vault_decoy_pin_hash").apply();
        }
    }

    public boolean verifyPin(String plainPin) {
        if (plainPin == null) return false;
        String saved = prefs.getString("vault_pin_hash", "");
        return !saved.isEmpty() && saved.equals(CryptoBackup.sha256(plainPin.trim()));
    }

    public boolean hasDecoyPin() {
        return !prefs.getString("vault_decoy_pin_hash", "").isEmpty();
    }

    public boolean setDecoyPin(String plainDecoyPin) {
        if (plainDecoyPin == null || plainDecoyPin.trim().isEmpty()) return false;
        String h = CryptoBackup.sha256(plainDecoyPin.trim());
        String real = prefs.getString("vault_pin_hash", "");
        if (!real.isEmpty() && real.equals(h)) {
            return false; // Decoy PIN must differ from real PIN
        }
        prefs.edit().putString("vault_decoy_pin_hash", h).apply();
        return true;
    }

    public void clearDecoyPin() {
        prefs.edit().remove("vault_decoy_pin_hash").apply();
        decoyVaultActive = false;
    }

    public boolean verifyDecoyPin(String plainPin) {
        if (plainPin == null) return false;
        String decoy = prefs.getString("vault_decoy_pin_hash", "");
        return !decoy.isEmpty() && decoy.equals(CryptoBackup.sha256(plainPin.trim()));
    }

    /**
     * Checks entered PIN against Real PIN and Decoy PIN:
     * returns 1 if Real PIN matched (unlocks real vault),
     * returns 2 if Decoy PIN matched (unlocks decoy empty vault),
     * returns 0 if neither matched.
     */
    public int unlockWithPinOrDecoy(String plainPin) {
        if (verifyPin(plainPin)) {
            this.privateVaultUnlocked = true;
            this.decoyVaultActive = false;
            return 1;
        }
        if (verifyDecoyPin(plainPin)) {
            this.privateVaultUnlocked = true;
            this.decoyVaultActive = true;
            VcfShareProvider.clearSharedCache(appCtx);
            return 2;
        }
        return 0;
    }

    public void clearPin() {
        prefs.edit().remove("vault_pin_hash").remove("vault_decoy_pin_hash").apply();
        decoyVaultActive = false;
        if (!isUseSystemLock()) {
            privateVaultUnlocked = true;
        }
    }

    public boolean isUseSystemLock() {
        return prefs.getBoolean("vault_use_sys_lock", false);
    }

    public void setUseSystemLock(boolean v) {
        prefs.edit().putBoolean("vault_use_sys_lock", v).apply();
    }

    public boolean isVaultProtected() {
        return hasPin() || isUseSystemLock();
    }

    /**
     * True ONLY when real private contacts may be accessed (never true in Decoy PIN mode!).
     */
    public boolean isPrivateVaultAccessible() {
        return !isVaultProtected() || (privateVaultUnlocked && !decoyVaultActive);
    }

    public boolean isPrivateVaultRealUnlocked() {
        return isPrivateVaultAccessible();
    }

    /**
     * True when vault appears unlocked in UI chrome (both Real PIN and Decoy PIN).
     */
    public boolean isPrivateVaultUiUnlocked() {
        return !isVaultProtected() || privateVaultUnlocked;
    }

    public boolean isDecoyVaultActive() {
        return decoyVaultActive;
    }

    public void setPrivateVaultUnlocked(boolean unlocked) {
        this.privateVaultUnlocked = unlocked;
        if (unlocked) {
            this.decoyVaultActive = false;
        } else {
            this.decoyVaultActive = false;
            VcfShareProvider.clearSharedCache(appCtx);
        }
    }

    public boolean isFlagSecureEnabled() {
        return prefs.getBoolean("privacy_flag_secure", false);
    }

    public void setFlagSecureEnabled(boolean v) {
        prefs.edit().putBoolean("privacy_flag_secure", v).apply();
    }

    public boolean isAutoLockVaultOnBackground() {
        return prefs.getBoolean("vault_auto_lock_bg", true);
    }

    public void setAutoLockVaultOnBackground(boolean v) {
        prefs.edit().putBoolean("vault_auto_lock_bg", v).apply();
    }

    // ==================== SPEED DIAL, DIRECT CALL, CALLER ID & SYNC ACCOUNT ====================

    public String getSpeedDialContactId(int digit) {
        if (digit < 2 || digit > 9) return "";
        return prefs.getString("speed_dial_" + digit, "");
    }

    public void setSpeedDialContactId(int digit, String contactId) {
        if (digit < 2 || digit > 9) return;
        if (contactId == null || contactId.isEmpty()) {
            prefs.edit().remove("speed_dial_" + digit).apply();
        } else {
            prefs.edit().putString("speed_dial_" + digit, contactId).apply();
        }
    }

    public boolean isDirectCallEnabled() {
        return prefs.getBoolean("direct_call_enabled", false);
    }

    public void setDirectCallEnabled(boolean v) {
        prefs.edit().putBoolean("direct_call_enabled", v).apply();
    }

    public boolean isOfflineCallerIdEnabled() {
        return prefs.getBoolean("offline_caller_id", false);
    }

    public void setOfflineCallerIdEnabled(boolean v) {
        prefs.edit().putBoolean("offline_caller_id", v).apply();
    }

    public boolean isCallerIdIncludePrivate() {
        return prefs.getBoolean("caller_id_include_private", false);
    }

    public void setCallerIdIncludePrivate(boolean v) {
        prefs.edit().putBoolean("caller_id_include_private", v).apply();
    }

    public String getSyncAccountName() {
        return prefs.getString("sync_account_name", "");
    }

    public String getSyncAccountType() {
        return prefs.getString("sync_account_type", "");
    }

    public void setSyncTargetAccount(String name, String type) {
        prefs.edit()
                .putString("sync_account_name", name != null ? name : "")
                .putString("sync_account_type", type != null ? type : "")
                .apply();
    }

    public int getEventReminderAdvanceDays() {
        return prefs.getInt("event_reminder_advance_days", 0);
    }

    public void setEventReminderAdvanceDays(int days) {
        prefs.edit().putInt("event_reminder_advance_days", Math.max(0, days)).apply();
    }

    // ==================== SCHEDULED AUTOMATIC LOCAL BACKUP ====================

    public String getAutoBackupSchedule() {
        return prefs.getString("auto_backup_schedule", "off"); // "off" | "daily" | "weekly"
    }

    public void setAutoBackupSchedule(String mode) {
        prefs.edit().putString("auto_backup_schedule", mode != null ? mode : "off").apply();
    }

    public synchronized File runAutoBackupIfDue(boolean forceNow) {
        String mode = getAutoBackupSchedule();
        if (!forceNow && "off".equals(mode)) return null;

        long now = System.currentTimeMillis();
        long last = prefs.getLong("last_auto_backup_ms", 0L);
        long intervalMs = "weekly".equals(mode) ? (7L * 24L * 3600L * 1000L) : (24L * 3600L * 1000L);
        if (!forceNow && (now - last) < intervalMs) {
            return null;
        }
        if (contacts.isEmpty()) return null;

        try {
            File dir = new File(appCtx.getFilesDir(), AUTO_BACKUP_DIR);
            if (!dir.exists()) dir.mkdirs();

            JSONArray arr = new JSONArray();
            for (Contact c : contacts) {
                if (c.deletedAt == 0L) {
                    arr.put(c.toJson());
                }
            }
            if (arr.length() == 0) return null;

            String stamp = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).format(new Date(now));
            File out = new File(dir, "BusyaAutoBackup_" + stamp + ".json");
            writeTextFile(out, arr.toString(2));
            prefs.edit().putLong("last_auto_backup_ms", now).apply();

            // Rotate old snapshots beyond MAX_AUTO_BACKUPS
            List<File> all = listAutoBackupFiles();
            for (int i = MAX_AUTO_BACKUPS; i < all.size(); i++) {
                try {
                    all.get(i).delete();
                } catch (Exception ignored) {}
            }
            return out;
        } catch (Exception e) {
            e.printStackTrace();
            return null;
        }
    }

    public List<File> listAutoBackupFiles() {
        List<File> out = new ArrayList<>();
        File dir = new File(appCtx.getFilesDir(), AUTO_BACKUP_DIR);
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isFile() && f.getName().endsWith(".json") && !f.getName().endsWith(".bak")) {
                    out.add(f);
                }
            }
        }
        Collections.sort(out, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return Long.compare(b.lastModified(), a.lastModified());
            }
        });
        return out;
    }

    public synchronized int restoreFromAutoBackupFile(File file) throws Exception {
        if (file == null || !file.exists()) return 0;
        String raw = readTextFile(file);
        return importFromJsonString(raw);
    }

    // ==================== RECENT SEARCHES & T9 ====================

    public List<String> getRecentSearches() {
        List<String> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs.getString("recent_searches", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                String s = arr.optString(i, "").trim();
                if (!s.isEmpty()) out.add(s);
            }
        } catch (Exception ignored) {}
        return out;
    }

    public void addRecentSearch(String query) {
        String q = query != null ? query.trim() : "";
        if (q.length() < 2) return;
        List<String> cur = getRecentSearches();
        cur.remove(q);
        cur.add(0, q);
        while (cur.size() > 8) cur.remove(cur.size() - 1);
        JSONArray arr = new JSONArray();
        for (String s : cur) arr.put(s);
        prefs.edit().putString("recent_searches", arr.toString()).apply();
    }

    public void clearRecentSearches() {
        prefs.edit().remove("recent_searches").apply();
    }

    public static boolean matchesT9(String name, String digitQuery) {
        if (name == null || digitQuery == null || digitQuery.isEmpty()) return false;
        for (int i = 0; i < digitQuery.length(); i++) {
            char ch = digitQuery.charAt(i);
            if (ch < '2' || ch > '9') return false;
        }
        StringBuilder t9 = new StringBuilder();
        String up = name.toUpperCase();
        for (int i = 0; i < up.length(); i++) {
            char c = up.charAt(i);
            char d = charToT9(c);
            if (d != 0) t9.append(d);
        }
        return t9.toString().contains(digitQuery);
    }

    private static char charToT9(char c) {
        if ("ABCАБВГ".indexOf(c) >= 0) return '2';
        if ("DEFДЕЁЖЗ".indexOf(c) >= 0) return '3';
        if ("GHIИЙКЛ".indexOf(c) >= 0) return '4';
        if ("JKLМНОП".indexOf(c) >= 0) return '5';
        if ("MNOРСТУ".indexOf(c) >= 0) return '6';
        if ("PQRSФХЦЧ".indexOf(c) >= 0) return '7';
        if ("TUVШЩЪЫ".indexOf(c) >= 0) return '8';
        if ("WXYZЬЭЮЯ".indexOf(c) >= 0) return '9';
        return 0;
    }

    // ==================== GROUPS ====================

    private static boolean containsGroupIgnoreCase(List<String> list, String target) {
        for (String g : list) {
            if (g.equalsIgnoreCase(target)) return true;
        }
        return false;
    }

    private static String findExistingGroupIgnoreCase(List<String> list, String target) {
        for (String g : list) {
            if (g.equalsIgnoreCase(target)) return g;
        }
        return null;
    }

    public synchronized List<String> getGroups() {
        return new ArrayList<>(groups);
    }

    public synchronized void addGroup(String name) {
        String trimmed = name != null ? name.trim() : "";
        if (!trimmed.isEmpty() && !containsGroupIgnoreCase(groups, trimmed)) {
            groups.add(trimmed);
            saveGroups();
        }
    }

    public synchronized String renameGroup(String oldName, String newName) {
        String trimmed = newName != null ? newName.trim() : "";
        if (oldName == null || trimmed.isEmpty() || oldName.equals(trimmed)) {
            return oldName;
        }
        String canonicalNew = trimmed;
        int oldIdx = groups.indexOf(oldName);
        String existingTarget = findExistingGroupIgnoreCase(groups, trimmed);
        if (existingTarget != null && !existingTarget.equalsIgnoreCase(oldName)) {
            canonicalNew = existingTarget;
            if (oldIdx >= 0) groups.remove(oldIdx);
        } else {
            if (oldIdx >= 0) groups.set(oldIdx, canonicalNew);
            else groups.add(canonicalNew);
        }

        for (Contact c : contacts) {
            boolean hadOld = false;
            Iterator<String> it = c.groups.iterator();
            while (it.hasNext()) {
                if (it.next().equals(oldName)) {
                    it.remove();
                    hadOld = true;
                }
            }
            if (hadOld && !c.groups.contains(canonicalNew)) {
                c.groups.add(canonicalNew);
            }
        }
        saveGroups();
        saveContacts();
        return canonicalNew;
    }

    public synchronized void setGroupMembersBatch(String groupName, Set<String> memberIds) {
        if (groupName == null || groupName.isEmpty()) return;
        for (Contact c : contacts) {
            if (c.deletedAt > 0 || c.isMeCard) continue;
            if (c.isPrivate && !isPrivateVaultAccessible()) continue;
            boolean shouldHave = memberIds != null && memberIds.contains(c.id);
            if (shouldHave) {
                if (!c.groups.contains(groupName)) c.groups.add(groupName);
            } else {
                c.groups.remove(groupName);
            }
        }
        saveContacts();
    }

    public synchronized void deleteGroup(String name) {
        groups.remove(name);
        for (Contact c : contacts) c.groups.remove(name);
        saveGroups();
        saveContacts();
    }

    public synchronized void deleteAllGroups() {
        groups.clear();
        for (Contact c : contacts) c.groups.clear();
        saveGroups();
        saveContacts();
    }

    public synchronized void clearGroupMembers(String name) {
        for (Contact c : contacts) c.groups.remove(name);
        saveContacts();
    }

    // ==================== PREFERENCES ====================

    public boolean isFieldVisible(String fieldKey) {
        return prefs.getBoolean("field_" + fieldKey, true);
    }

    public void setFieldVisible(String fieldKey, boolean visible) {
        prefs.edit().putBoolean("field_" + fieldKey, visible).apply();
        FavoritesWidgetProvider.refreshAllWidgets(appCtx);
    }

    public boolean isTabVisible(String tabKey) {
        return prefs.getBoolean("tab_" + tabKey, true);
    }

    public void setTabVisible(String tabKey, boolean visible) {
        prefs.edit().putBoolean("tab_" + tabKey, visible).apply();
        if (!isTabVisible("contacts") && !isTabVisible("favorites") && !isTabVisible("groups")) {
            prefs.edit().putBoolean("tab_contacts", true).apply();
        }
    }

    public String getSortOrder() {
        return prefs.getString("sort_order", "ru_other_num");
    }

    public void setSortOrder(String order) {
        prefs.edit().putString("sort_order", order).apply();
        FavoritesWidgetProvider.refreshAllWidgets(appCtx);
    }

    public boolean isOnlyWithPhones() {
        return prefs.getBoolean("only_with_phones", false);
    }

    public void setOnlyWithPhones(boolean v) {
        prefs.edit().putBoolean("only_with_phones", v).apply();
    }

    public boolean isLastNameFirst() {
        return prefs.getBoolean("last_name_first", false);
    }

    public void setLastNameFirst(boolean v) {
        prefs.edit().putBoolean("last_name_first", v).apply();
        FavoritesWidgetProvider.refreshAllWidgets(appCtx);
    }

    public boolean isMiddleNameFirst() {
        return prefs.getBoolean("middle_name_first", false);
    }

    public void setMiddleNameFirst(boolean v) {
        prefs.edit().putBoolean("middle_name_first", v).apply();
        FavoritesWidgetProvider.refreshAllWidgets(appCtx);
    }

    public boolean isSuggestMergeDuplicates() {
        return prefs.getBoolean("suggest_merge_dups", true);
    }

    public void setSuggestMergeDuplicates(boolean v) {
        prefs.edit().putBoolean("suggest_merge_dups", v).apply();
    }

    public boolean isAutoSyncSystem() {
        return prefs.getBoolean("auto_sync_system", true);
    }

    public void setAutoSyncSystem(boolean v) {
        prefs.edit().putBoolean("auto_sync_system", v).apply();
    }

    public boolean isBirthdayRemindersEnabled() {
        return prefs.getBoolean("birthday_reminders", true);
    }

    public void setBirthdayRemindersEnabled(boolean v) {
        prefs.edit().putBoolean("birthday_reminders", v).apply();
    }

    // ==================== FORMATTING & SORTING (UNICODE CODE-POINT SAFE) ====================

    public String getFullName(Contact c, boolean ignoreVisibility) {
        if (c == null) return I18n.t("unnamed");
        String fn = (ignoreVisibility || isFieldVisible("firstName")) ? safe(c.firstName) : "";
        String ln = (ignoreVisibility || isFieldVisible("lastName")) ? safe(c.lastName) : "";
        String mn = (ignoreVisibility || isFieldVisible("middleName")) ? safe(c.middleName) : "";

        boolean lf = isLastNameFirst();
        boolean mf = isMiddleNameFirst();
        String[] parts;
        if (lf && mf) parts = new String[]{ln, mn, fn};
        else if (lf) parts = new String[]{ln, fn, mn};
        else if (mf) parts = new String[]{mn, fn, ln};
        else parts = new String[]{fn, mn, ln};

        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (!p.isEmpty()) {
                if (sb.length() > 0) sb.append(" ");
                sb.append(p);
            }
        }
        if (sb.length() > 0) return sb.toString();
        if (!safe(c.nickname).isEmpty()) return c.nickname.trim();
        if ((ignoreVisibility || isFieldVisible("organization")) && !c.organizations.isEmpty()) {
            return c.organizations.get(0);
        }
        if (!c.phones.isEmpty()) return c.phones.get(0).val;
        if (!c.emails.isEmpty()) return c.emails.get(0).val;
        return c.isMeCard ? I18n.t("my_profile") : I18n.t("unnamed");
    }

    public boolean hasRealName(Contact c) {
        return c != null && (!safe(c.firstName).isEmpty() || !safe(c.lastName).isEmpty()
                || !safe(c.middleName).isEmpty() || !safe(c.nickname).isEmpty() || !c.organizations.isEmpty());
    }

    public String getSectionLetter(Contact c) {
        String name = getFullName(c, false).trim();
        if (name.isEmpty()) return "#";
        int cp = name.codePointAt(0);
        int up = Character.toUpperCase(cp);
        return Character.isLetter(up) ? new String(Character.toChars(up)) : "#";
    }

    public String getInitials(Contact c) {
        String name = getFullName(c, false).trim();
        if (name.isEmpty()) return "#";
        String[] parts = name.split("\\s+");
        if (parts.length == 1) {
            return firstCodePoints(parts[0], 2).toUpperCase(Locale.getDefault());
        }
        String a = firstCodePoints(parts[0], 1);
        String b = firstCodePoints(parts[1], 1);
        String res = (a + b).toUpperCase(Locale.getDefault());
        return res.isEmpty() ? "#" : res;
    }

    public static String firstCodePoints(String s, int maxCodePoints) {
        if (s == null || s.isEmpty() || maxCodePoints <= 0) return "";
        int totalCp = s.codePointCount(0, s.length());
        int endIdx = s.offsetByCodePoints(0, Math.min(maxCodePoints, totalCp));
        return s.substring(0, endIdx);
    }

    public void sortContacts(List<Contact> list) {
        final String mode = getSortOrder();
        if ("importance".equals(mode)) {
            Collections.sort(list, new Comparator<Contact>() {
                @Override
                public int compare(Contact a, Contact b) {
                    int diff = Integer.compare(b.importance, a.importance);
                    if (diff != 0) return diff;
                    return getFullName(a, false).compareToIgnoreCase(getFullName(b, false));
                }
            });
            return;
        }

        Collections.sort(list, new Comparator<Contact>() {
            @Override
            public int compare(Contact a, Contact b) {
                String na = getFullName(a, false);
                String nb = getFullName(b, false);
                int ba = bucketOrder(na, mode);
                int bb = bucketOrder(nb, mode);
                if (ba != bb) return Integer.compare(ba, bb);
                return na.compareToIgnoreCase(nb);
            }
        });
    }

    private int bucketOrder(String name, String mode) {
        String trimmed = name != null ? name.trim() : "";
        if (trimmed.isEmpty()) return 3;
        int cp = trimmed.codePointAt(0);
        boolean isCyr = (cp >= 'А' && cp <= 'я') || cp == 'Ё' || cp == 'ё' || cp == 'І' || cp == 'і' || cp == 'Ў' || cp == 'ў';
        boolean isLat = (cp >= 'A' && cp <= 'Z') || (cp >= 'a' && cp <= 'z');
        boolean isLetter = Character.isLetter(cp);

        String bucket;
        if ("en_other_num".equals(mode)) {
            bucket = isLat ? "primary" : (isLetter ? "other" : "num");
        } else {
            bucket = isCyr ? "primary" : (isLetter ? "other" : "num");
        }

        if ("num_ru_other".equals(mode)) {
            return "num".equals(bucket) ? 1 : ("primary".equals(bucket) ? 2 : 3);
        } else if ("other_ru_num".equals(mode)) {
            return "other".equals(bucket) ? 1 : ("primary".equals(bucket) ? 2 : 3);
        } else {
            return "primary".equals(bucket) ? 1 : ("other".equals(bucket) ? 2 : 3);
        }
    }

    // ==================== DUPLICATE DETECTION, FUZZY HYGIENE & MERGE ====================

    public static String normalizePhoneDigits(String phone) {
        if (phone == null) return "";
        String d = phone.replaceAll("\\D", "");
        if (d.length() == 11 && (d.startsWith("7") || d.startsWith("8"))) {
            return "7" + d.substring(1);
        }
        return d;
    }

    public static boolean phoneMatchesDigitQuery(String storedPhone, String rawQueryDigits) {
        if (storedPhone == null || rawQueryDigits == null || rawQueryDigits.isEmpty()) return false;
        String storedNorm = normalizePhoneDigits(storedPhone);
        String storedRaw = storedPhone.replaceAll("\\D", "");
        String qNorm = normalizePhoneDigits(rawQueryDigits);
        if (storedRaw.contains(rawQueryDigits) || storedNorm.contains(qNorm)) {
            return true;
        }
        if (rawQueryDigits.length() >= 2 && rawQueryDigits.length() <= 11 && rawQueryDigits.startsWith("8")) {
            String alt = "7" + rawQueryDigits.substring(1);
            if (storedNorm.startsWith(alt) || storedNorm.contains(alt)) {
                return true;
            }
        }
        return false;
    }

    public synchronized Contact[] findFirstDuplicatePair() {
        List<Contact> active = getActiveContacts(isPrivateVaultAccessible());
        for (int i = 0; i < active.size(); i++) {
            for (int j = i + 1; j < active.size(); j++) {
                Contact c1 = active.get(i);
                Contact c2 = active.get(j);
                String n1 = getFullName(c1, true).trim().toLowerCase();
                String n2 = getFullName(c2, true).trim().toLowerCase();
                if (n1.isEmpty() || !n1.equals(n2)) continue;

                Set<String> p1 = new HashSet<>();
                for (Contact.CatValue cv : c1.phones) {
                    String norm = normalizePhoneDigits(cv.val);
                    if (!norm.isEmpty()) p1.add(norm);
                }
                if (p1.isEmpty()) continue;
                for (Contact.CatValue cv : c2.phones) {
                    if (p1.contains(normalizePhoneDigits(cv.val))) {
                        return new Contact[]{c1, c2};
                    }
                }
            }
        }
        return null;
    }

    /**
     * Fuzzy duplicate scan for Contact Hygiene Hub:
     * detects contacts sharing the same phone number (even with different names),
     * same email address, or identical full name.
     */
    public synchronized List<DuplicatePair> findAllFuzzyDuplicatePairs() {
        List<Contact> active = getActiveContacts(isPrivateVaultAccessible());
        List<DuplicatePair> pairs = new ArrayList<>();
        Set<String> usedSecondaryIds = new HashSet<>();

        for (int i = 0; i < active.size(); i++) {
            Contact c1 = active.get(i);
            if (usedSecondaryIds.contains(c1.id)) continue;

            Set<String> phones1 = new HashSet<>();
            for (Contact.CatValue cv : c1.phones) {
                String n = normalizePhoneDigits(cv.val);
                if (n.length() >= 6) phones1.add(n);
            }
            Set<String> emails1 = new HashSet<>();
            for (Contact.EmailItem em : c1.emails) {
                String ev = em.val.trim().toLowerCase(Locale.ROOT);
                if (!ev.isEmpty()) emails1.add(ev);
            }
            String name1 = hasRealName(c1) ? getFullName(c1, true).trim().toLowerCase(Locale.ROOT) : "";

            for (int j = i + 1; j < active.size(); j++) {
                Contact c2 = active.get(j);
                if (usedSecondaryIds.contains(c2.id)) continue;

                String matchReason = null;
                if (!phones1.isEmpty()) {
                    for (Contact.CatValue cv : c2.phones) {
                        String n2 = normalizePhoneDigits(cv.val);
                        if (n2.length() >= 6 && phones1.contains(n2)) {
                            matchReason = "reason_same_phone";
                            break;
                        }
                    }
                }
                if (matchReason == null && !emails1.isEmpty()) {
                    for (Contact.EmailItem em : c2.emails) {
                        if (emails1.contains(em.val.trim().toLowerCase(Locale.ROOT))) {
                            matchReason = "reason_same_email";
                            break;
                        }
                    }
                }
                if (matchReason == null && !name1.isEmpty() && hasRealName(c2)) {
                    String name2 = getFullName(c2, true).trim().toLowerCase(Locale.ROOT);
                    if (name1.equals(name2)) {
                        matchReason = "reason_same_name";
                    }
                }

                if (matchReason != null) {
                    pairs.add(new DuplicatePair(c1, c2, matchReason));
                    usedSecondaryIds.add(c2.id);
                }
            }
        }
        return pairs;
    }

    public synchronized int mergeAllFuzzyDuplicates() {
        int merged = 0;
        while (true) {
            List<DuplicatePair> pairs = findAllFuzzyDuplicatePairs();
            if (pairs.isEmpty()) break;
            for (DuplicatePair dp : pairs) {
                if (findActiveById(dp.primary.id) != null && findActiveById(dp.secondary.id) != null) {
                    mergeContacts(dp.primary, dp.secondary);
                    merged++;
                }
            }
        }
        return merged;
    }

    public synchronized int formatAllPhoneNumbers() {
        boolean allowPrivate = isPrivateVaultAccessible();
        int formattedCount = 0;
        boolean changed = false;
        for (Contact c : contacts) {
            if (c.deletedAt > 0) continue;
            if (c.isPrivate && !allowPrivate) continue;
            boolean contactTouched = false;
            for (Contact.CatValue p : c.phones) {
                String fmt = CallHelper.formatReadablePhone(p.val);
                if (!fmt.isEmpty() && !fmt.equals(p.val)) {
                    p.val = fmt;
                    formattedCount++;
                    contactTouched = true;
                }
            }
            for (Contact.SbpItem sbp : c.sbpNumbers) {
                String fmt = CallHelper.formatReadablePhone(sbp.val);
                if (!fmt.isEmpty() && !fmt.equals(sbp.val)) {
                    sbp.val = fmt;
                    formattedCount++;
                    contactTouched = true;
                }
            }
            if (contactTouched) {
                if (!c.isPrivate && !c.isMeCard) c.systemDirty = true;
                changed = true;
            }
        }
        if (changed) saveContacts();
        return formattedCount;
    }

    public synchronized void mergeContacts(Contact target, Contact source) {
        if (target == null || source == null || target == source) return;

        if (target.prefix.isEmpty()) target.prefix = source.prefix;
        if (target.firstName.isEmpty()) target.firstName = source.firstName;
        if (target.lastName.isEmpty()) target.lastName = source.lastName;
        if (target.middleName.isEmpty()) target.middleName = source.middleName;
        if (target.nickname.isEmpty()) target.nickname = source.nickname;
        if (target.phoneticName.isEmpty()) target.phoneticName = source.phoneticName;
        if (target.department.isEmpty()) target.department = source.department;
        if (target.preferredSimSlot < 0 && source.preferredSimSlot >= 0) target.preferredSimSlot = source.preferredSimSlot;
        if (target.dob.isEmpty()) target.dob = source.dob;
        if (target.customRingtoneUri.isEmpty() && !source.customRingtoneUri.isEmpty()) {
            target.customRingtoneUri = source.customRingtoneUri;
            target.customRingtoneTitle = source.customRingtoneTitle;
        }
        if (target.inn.isEmpty()) target.inn = source.inn;
        if (target.ogrn.isEmpty()) target.ogrn = source.ogrn;
        if (target.bik.isEmpty()) target.bik = source.bik;
        if (target.checkingAccount.isEmpty()) target.checkingAccount = source.checkingAccount;

        if (target.keepInTouchDays == 0 && source.keepInTouchDays > 0) {
            target.keepInTouchDays = source.keepInTouchDays;
        }
        target.lastContactedAt = Math.max(target.lastContactedAt, source.lastContactedAt);
        for (Contact.TimelineNote stn : source.timeline) {
            boolean exists = false;
            for (Contact.TimelineNote ttn : target.timeline) {
                if (ttn.timestamp == stn.timestamp && ttn.text.equals(stn.text)) {
                    exists = true;
                    break;
                }
            }
            if (!exists) target.timeline.add(stn);
        }
        Collections.sort(target.timeline, new Comparator<Contact.TimelineNote>() {
            @Override
            public int compare(Contact.TimelineNote a, Contact.TimelineNote b) {
                return Long.compare(b.timestamp, a.timestamp);
            }
        });

        target.isIceEmergency = target.isIceEmergency || source.isIceEmergency;
        if (target.bloodType.isEmpty()) target.bloodType = source.bloodType;
        if (target.allergies.isEmpty()) target.allergies = source.allergies;
        if (target.medications.isEmpty()) target.medications = source.medications;
        if (target.medicalConditions.isEmpty()) target.medicalConditions = source.medicalConditions;
        if (target.omsPolicy.isEmpty()) target.omsPolicy = source.omsPolicy;

        final long extraSysIdToDelete;
        if (target.systemContactId <= 0 && source.systemContactId > 0) {
            target.systemContactId = source.systemContactId;
            extraSysIdToDelete = -1;
        } else if (target.systemContactId > 0 && source.systemContactId > 0
                && target.systemContactId != source.systemContactId) {
            extraSysIdToDelete = source.systemContactId;
        } else {
            extraSysIdToDelete = -1;
        }

        if (target.avatar.isEmpty() && !source.avatar.isEmpty()) {
            target.avatar = source.avatar;
            target.avatarType = source.avatarType;
        }
        target.favorite = target.favorite || source.favorite;
        target.isPrivate = target.isPrivate || source.isPrivate;
        target.systemDirty = true;
        target.importance = Math.max(target.importance, source.importance);

        mergeStringList(target.organizations, source.organizations);
        mergeStringList(target.groups, source.groups);
        mergeCatListPhones(target.phones, source.phones);
        mergeCatList(target.messengers, source.messengers);
        mergeCatList(target.socials, source.socials);
        mergeTypedList(target.jobs, source.jobs);
        mergeTypedList(target.websites, source.websites);
        mergeTypedList(target.banks, source.banks);
        mergeTypedList(target.paymentSystems, source.paymentSystems);
        mergeTypedList(target.bankCards, source.bankCards);
        mergeTypedList(target.events, source.events);

        for (Contact.EmailItem em : source.emails) {
            boolean exists = false;
            for (Contact.EmailItem t : target.emails) {
                if (t.val.equalsIgnoreCase(em.val)) { exists = true; break; }
            }
            if (!exists) target.emails.add(em);
        }
        for (Contact.SbpItem sbp : source.sbpNumbers) {
            boolean exists = false;
            for (Contact.SbpItem t : target.sbpNumbers) {
                if (t.val.equalsIgnoreCase(sbp.val) && t.bank.equalsIgnoreCase(sbp.bank)) { exists = true; break; }
            }
            if (!exists) target.sbpNumbers.add(sbp);
        }
        for (Contact.RelatedPerson rel : source.relations) {
            if (target.id.equals(rel.targetId)) continue;
            boolean exists = false;
            for (Contact.RelatedPerson tr : target.relations) {
                if ((!rel.targetId.isEmpty() && rel.targetId.equals(tr.targetId))
                        || (rel.targetId.isEmpty() && rel.targetName.equalsIgnoreCase(tr.targetName)
                        && rel.type.equalsIgnoreCase(tr.type))) {
                    exists = true;
                    break;
                }
            }
            if (!exists) target.relations.add(rel);
        }
        for (Contact.AddressItem ao : source.addresses) {
            boolean exists = false;
            String mq = ao.toMapQuery().toLowerCase();
            for (Contact.AddressItem ta : target.addresses) {
                if (ta.toMapQuery().toLowerCase().equals(mq)
                        && ta.apt.equalsIgnoreCase(ao.apt)
                        && ta.zip.equalsIgnoreCase(ao.zip)
                        && ta.pobox.equalsIgnoreCase(ao.pobox)) {
                    exists = true;
                    break;
                }
            }
            if (!exists) target.addresses.add(ao);
        }
        if (!source.notes.isEmpty() && !target.notes.contains(source.notes)) {
            target.notes = target.notes.isEmpty() ? source.notes : (target.notes + "\n" + source.notes);
        }

        // Re-point Speed Dial assignments if source was bound to keys 2..9
        for (int d = 2; d <= 9; d++) {
            if (source.id.equals(getSpeedDialContactId(d))) {
                setSpeedDialContactId(d, target.id);
            }
        }

        for (Contact other : contacts) {
            if (other == source) continue;
            Iterator<Contact.RelatedPerson> rit = other.relations.iterator();
            while (rit.hasNext()) {
                Contact.RelatedPerson rp = rit.next();
                if (source.id.equals(rp.targetId)) {
                    if (other == target) {
                        rit.remove();
                    } else {
                        rp.targetId = target.id;
                    }
                }
            }
        }

        disablePinnedShortcut(source.id);
        if (target.isPrivate) disablePinnedShortcut(target.id);
        contacts.remove(source);

        final long targetOldSysId = target.systemContactId;
        if (target.isPrivate) {
            target.systemContactId = -1;
            target.systemDirty = false;
        }
        saveContacts();

        final Contact targetSnapshot;
        try {
            targetSnapshot = Contact.fromJson(target.toJson());
        } catch (Exception e) {
            return;
        }
        final boolean shouldSyncSys = isAutoSyncSystem();
        new Thread(new Runnable() {
            @Override
            public void run() {
                if (targetSnapshot.isPrivate) {
                    if (targetOldSysId > 0) SystemContactsManager.deleteFromSystem(appCtx, targetOldSysId);
                    if (extraSysIdToDelete > 0) SystemContactsManager.deleteFromSystem(appCtx, extraSysIdToDelete);
                } else if (shouldSyncSys && SystemContactsManager.hasWritePermission(appCtx)) {
                    if (extraSysIdToDelete > 0) {
                        SystemContactsManager.deleteFromSystem(appCtx, extraSysIdToDelete);
                    }
                    if (targetSnapshot.systemContactId > 0) {
                        long newSysId = SystemContactsManager.updateContactInSystem(appCtx, targetSnapshot);
                        if (newSysId > 0) {
                            synchronized (ContactRepository.this) {
                                Contact live = findById(targetSnapshot.id);
                                if (live != null) {
                                    live.systemContactId = newSysId;
                                    live.systemDirty = false;
                                    saveContacts();
                                }
                            }
                        }
                    }
                }
            }
        }).start();
    }

    private void mergeStringList(List<String> target, List<String> source) {
        Set<String> set = new LinkedHashSet<>(target);
        set.addAll(source);
        target.clear();
        target.addAll(set);
    }

    private void mergeCatListPhones(List<Contact.CatValue> target, List<Contact.CatValue> source) {
        for (Contact.CatValue item : source) {
            String norm = normalizePhoneDigits(item.val);
            boolean exists = false;
            for (Contact.CatValue t : target) {
                String tNorm = normalizePhoneDigits(t.val);
                if ((!norm.isEmpty() && norm.equals(tNorm)) || t.val.equalsIgnoreCase(item.val)) {
                    exists = true;
                    break;
                }
            }
            if (!exists) target.add(item);
        }
    }

    private void mergeCatList(List<Contact.CatValue> target, List<Contact.CatValue> source) {
        for (Contact.CatValue item : source) {
            boolean exists = false;
            for (Contact.CatValue t : target) {
                if (t.val.equalsIgnoreCase(item.val)) { exists = true; break; }
            }
            if (!exists) target.add(item);
        }
    }

    private void mergeTypedList(List<Contact.TypedValue> target, List<Contact.TypedValue> source) {
        for (Contact.TypedValue item : source) {
            boolean exists = false;
            for (Contact.TypedValue t : target) {
                if (t.val.equalsIgnoreCase(item.val)) { exists = true; break; }
            }
            if (!exists) target.add(item);
        }
    }

    // ==================== SELECTIVE SHARING, VCF, CSV & JSON IMPORT / EXPORT ====================

    public Contact buildSelectiveContactCopy(Contact src, ShareFieldSelection sel) {
        Contact copy;
        try {
            copy = Contact.fromJson(src.toJson());
        } catch (Exception e) {
            copy = new Contact();
            copy.firstName = src.firstName;
            copy.lastName = src.lastName;
            copy.middleName = src.middleName;
        }
        // Always strip private CRM timeline & personal medical vault notes unless notesDates is selected
        copy.timeline.clear();
        copy.keepInTouchDays = 0;
        copy.lastContactedAt = 0L;
        if (!sel.phones) copy.phones.clear();
        if (!sel.emails) copy.emails.clear();
        if (!sel.messengersSocials) {
            copy.messengers.clear();
            copy.socials.clear();
        }
        if (!sel.orgWorkRequisites) {
            copy.organizations.clear();
            copy.department = "";
            copy.jobs.clear();
            copy.websites.clear();
            copy.inn = "";
            copy.ogrn = "";
            copy.bik = "";
            copy.checkingAccount = "";
        }
        if (!sel.financeSbp) {
            copy.banks.clear();
            copy.paymentSystems.clear();
            copy.bankCards.clear();
            copy.sbpNumbers.clear();
        }
        if (!sel.addresses) {
            copy.addresses.clear();
        }
        if (!sel.notesDates) {
            copy.dob = "";
            copy.events.clear();
            copy.notes = "";
            copy.relations.clear();
            copy.groups.clear();
        }
        return copy;
    }

    public String formatContactAsShareText(Contact c) {
        StringBuilder sb = new StringBuilder();
        if (!c.prefix.isEmpty()) sb.append(c.prefix).append(" ");
        sb.append(getFullName(c, true));
        if (!c.organizations.isEmpty()) sb.append(" (").append(c.organizations.get(0)).append(")");
        sb.append("\n");
        if (!c.jobs.isEmpty()) {
            sb.append(I18n.t("jobs")).append(": ").append(c.jobs.get(0).val);
            if (!c.department.isEmpty()) sb.append(" — ").append(c.department);
            sb.append("\n");
        }
        for (Contact.CatValue p : c.phones) {
            sb.append(ReferenceData.localizeLabel(p.cat)).append(": ").append(p.val).append("\n");
        }
        for (Contact.EmailItem e : c.emails) {
            sb.append("Email (").append(ReferenceData.localizeLabel(e.emailType)).append("): ").append(e.val).append("\n");
        }
        for (Contact.CatValue m : c.messengers) {
            sb.append(m.cat).append(": ").append(m.val).append("\n");
        }
        for (Contact.SbpItem sbp : c.sbpNumbers) {
            sb.append(I18n.t("sbp_short")).append(" (").append(sbp.bank).append("): ").append(sbp.val).append("\n");
        }
        for (Contact.TypedValue cd : c.bankCards) {
            String shown = c.isBankCardsPinProtected() ? Contact.maskCardNumber(cd.val) : cd.val;
            sb.append(I18n.t("bank_cards")).append(": ").append(shown).append("\n");
        }
        for (Contact.TypedValue w : c.websites) {
            sb.append("Web: ").append(w.val).append("\n");
        }
        if (c.hasBusinessRequisites()) {
            sb.append(formatBusinessRequisitesBlock(c)).append("\n");
        }
        for (Contact.AddressItem ao : c.addresses) {
            String mq = ao.toMapQuery();
            if (!mq.isEmpty()) sb.append(I18n.t("addresses")).append(": ").append(mq).append("\n");
        }
        if (!c.notes.isEmpty()) {
            sb.append(I18n.t("notes")).append(": ").append(c.notes).append("\n");
        }
        return sb.toString().trim();
    }

    public String formatBusinessRequisitesBlock(Contact c) {
        StringBuilder sb = new StringBuilder();
        if (!c.organizations.isEmpty()) sb.append(c.organizations.get(0)).append("\n");
        if (!c.inn.isEmpty()) sb.append(I18n.t("inn")).append(": ").append(c.inn).append("\n");
        if (!c.ogrn.isEmpty()) sb.append(I18n.t("ogrn")).append(": ").append(c.ogrn).append("\n");
        if (!c.bik.isEmpty()) sb.append(I18n.t("bik")).append(": ").append(c.bik).append("\n");
        if (!c.checkingAccount.isEmpty()) sb.append(I18n.t("checking_account")).append(": ").append(c.checkingAccount).append("\n");
        if (!c.banks.isEmpty()) sb.append(I18n.t("banks")).append(": ").append(c.banks.get(0).val).append("\n");
        return sb.toString().trim();
    }

    public synchronized String exportToCsvString() {
        boolean allowPrivate = isPrivateVaultAccessible();
        StringBuilder csv = new StringBuilder();
        // UTF-8 BOM for Microsoft Excel & LibreOffice Calc seamless UTF-8 recognition
        csv.append('\uFEFF');
        String[] headers = {
                "FirstName", "LastName", "MiddleName", "Prefix", "Nickname", "PhoneticName",
                "Phones", "Emails", "Organizations", "Department", "JobTitle",
                "INN", "OGRN", "BIK", "CheckingAccount", "Banks", "SBP", "BankCards",
                "Websites", "DOB", "Groups", "Address", "Importance", "Favorite", "Notes"
        };
        for (int i = 0; i < headers.length; i++) {
            if (i > 0) csv.append(',');
            csv.append(escapeCsv(headers[i]));
        }
        csv.append("\r\n");

        for (Contact c : contacts) {
            if (c.deletedAt > 0 || c.isMeCard) continue;
            if (c.isPrivate && !allowPrivate) continue;

            StringBuilder phs = new StringBuilder();
            for (Contact.CatValue p : c.phones) {
                if (phs.length() > 0) phs.append(" | ");
                phs.append(p.val);
            }
            StringBuilder ems = new StringBuilder();
            for (Contact.EmailItem e : c.emails) {
                if (ems.length() > 0) ems.append(" | ");
                ems.append(e.val);
            }
            String org = c.organizations.isEmpty() ? "" : c.organizations.get(0);
            String job = c.jobs.isEmpty() ? "" : c.jobs.get(0).val;
            StringBuilder bks = new StringBuilder();
            for (Contact.TypedValue b : c.banks) {
                if (bks.length() > 0) bks.append(" | ");
                bks.append(b.val);
            }
            StringBuilder sbps = new StringBuilder();
            for (Contact.SbpItem s : c.sbpNumbers) {
                if (sbps.length() > 0) sbps.append(" | ");
                sbps.append(s.bank).append(": ").append(s.val);
            }
            StringBuilder cds = new StringBuilder();
            for (Contact.TypedValue cd : c.bankCards) {
                if (cds.length() > 0) cds.append(" | ");
                cds.append(cd.val);
            }
            String web = c.websites.isEmpty() ? "" : c.websites.get(0).val;
            StringBuilder grps = new StringBuilder();
            for (String g : c.groups) {
                if (grps.length() > 0) grps.append(" | ");
                grps.append(g);
            }
            String addr = c.addresses.isEmpty() ? "" : c.addresses.get(0).toMapQuery();

            String[] row = {
                    c.firstName, c.lastName, c.middleName, c.prefix, c.nickname, c.phoneticName,
                    phs.toString(), ems.toString(), org, c.department, job,
                    c.inn, c.ogrn, c.bik, c.checkingAccount, bks.toString(), sbps.toString(), cds.toString(),
                    web, c.dob, grps.toString(), addr, String.valueOf(c.importance),
                    c.favorite ? "1" : "0", c.notes
            };
            for (int i = 0; i < row.length; i++) {
                if (i > 0) csv.append(',');
                csv.append(escapeCsv(row[i]));
            }
            csv.append("\r\n");
        }
        return csv.toString();
    }

    public synchronized int importFromCsvString(String raw) {
        if (raw == null || raw.isEmpty()) return 0;
        String clean = raw.charAt(0) == '\uFEFF' ? raw.substring(1) : raw;
        int nl = clean.indexOf('\n');
        String firstLine = nl >= 0 ? clean.substring(0, nl) : clean;
        char delim = countCharOutsideQuotes(firstLine, ';') > countCharOutsideQuotes(firstLine, ',') ? ';' : ',';

        List<List<String>> rows = parseCsvRows(clean, delim);
        if (rows.size() < 2) return 0;

        List<String> header = rows.get(0);
        Map<String, Integer> colIdx = new HashMap<>();
        for (int i = 0; i < header.size(); i++) {
            String h = header.get(i).trim().toLowerCase(Locale.ROOT).replace(" ", "").replace("_", "");
            colIdx.put(h, i);
        }

        long baseTs = System.currentTimeMillis();
        int imported = 0;
        for (int r = 1; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            Contact c = new Contact();
            c.id = baseTs + "_csv_" + r + "_" + (int) (Math.random() * 10000);
            c.firstName = getCsvCol(row, colIdx, "firstname", "givenname", "имя", "name");
            c.lastName = getCsvCol(row, colIdx, "lastname", "familyname", "фамилия", "surname");
            c.middleName = getCsvCol(row, colIdx, "middlename", "additionalname", "отчество");
            c.prefix = getCsvCol(row, colIdx, "prefix", "titleprefix", "обращение");
            c.nickname = getCsvCol(row, colIdx, "nickname", "никнейм");
            c.phoneticName = getCsvCol(row, colIdx, "phoneticname", "произношение");
            c.department = getCsvCol(row, colIdx, "department", "отдел");
            c.inn = getCsvCol(row, colIdx, "inn", "инн");
            c.ogrn = getCsvCol(row, colIdx, "ogrn", "огрн");
            c.bik = getCsvCol(row, colIdx, "bik", "бик");
            c.checkingAccount = getCsvCol(row, colIdx, "checkingaccount", "расчетныйсчет", "расчётныйсчёт");
            c.dob = getCsvCol(row, colIdx, "dob", "birthday", "деньрождения");
            c.notes = getCsvCol(row, colIdx, "notes", "note", "заметки");

            String phonesStr = getCsvCol(row, colIdx, "phones", "phone", "phone1value", "телефон", "телефоны");
            for (String p : phonesStr.split("\\|")) {
                String pv = p.trim();
                if (!pv.isEmpty()) c.phones.add(new Contact.CatValue("Мобильный", pv));
            }
            String emailsStr = getCsvCol(row, colIdx, "emails", "email", "email1value", "почта");
            for (String e : emailsStr.split("\\|")) {
                String ev = e.trim();
                if (!ev.isEmpty()) c.emails.add(new Contact.EmailItem(SystemContactsManager.detectEmailProvider(ev), "Домашняя", ev));
            }
            String org = getCsvCol(row, colIdx, "organizations", "organization", "company", "организация");
            if (!org.isEmpty()) c.organizations.add(org);
            String job = getCsvCol(row, colIdx, "jobtitle", "title", "должность");
            if (!job.isEmpty()) c.jobs.add(new Contact.TypedValue("Основная", job));
            String banksStr = getCsvCol(row, colIdx, "banks", "bank", "банк", "банки");
            for (String b : banksStr.split("\\|")) {
                String bv = b.trim();
                if (!bv.isEmpty()) c.banks.add(new Contact.TypedValue("Основной", bv));
            }
            String sbpStr = getCsvCol(row, colIdx, "sbp", "сбп");
            for (String s : sbpStr.split("\\|")) {
                String sv = s.trim();
                if (!sv.isEmpty()) {
                    int colon = sv.indexOf(':');
                    if (colon > 0) {
                        c.sbpNumbers.add(new Contact.SbpItem("Основной", sv.substring(0, colon).trim(), sv.substring(colon + 1).trim()));
                    } else {
                        c.sbpNumbers.add(new Contact.SbpItem("Основной", "Сбербанк", sv));
                    }
                }
            }
            String cardsStr = getCsvCol(row, colIdx, "bankcards", "cards", "карты");
            for (String cd : cardsStr.split("\\|")) {
                String cv = cd.trim();
                if (!cv.isEmpty()) c.bankCards.add(new Contact.TypedValue("Основной", cv));
            }
            String web = getCsvCol(row, colIdx, "websites", "website", "url", "сайт");
            if (!web.isEmpty()) c.websites.add(new Contact.TypedValue("Личный", web));

            String grpsStr = getCsvCol(row, colIdx, "groups", "categories", "группы");
            for (String g : grpsStr.split("\\|")) {
                String gv = g.trim();
                if (!gv.isEmpty()) {
                    c.groups.add(gv);
                    if (!containsGroupIgnoreCase(groups, gv)) groups.add(gv);
                }
            }
            String addr = getCsvCol(row, colIdx, "address", "addresses", "адрес");
            if (!addr.isEmpty()) {
                Contact.AddressItem ao = new Contact.AddressItem();
                ao.street = addr;
                c.addresses.add(ao);
            }
            String imp = getCsvCol(row, colIdx, "importance", "важность");
            if (!imp.isEmpty()) {
                try { c.importance = Math.max(1, Math.min(10, Integer.parseInt(imp))); } catch (Exception ignored) {}
            }
            String fav = getCsvCol(row, colIdx, "favorite", "starred", "избранное");
            c.favorite = "1".equals(fav) || "true".equalsIgnoreCase(fav) || "yes".equalsIgnoreCase(fav) || "да".equalsIgnoreCase(fav);

            if (!c.firstName.isEmpty() || !c.lastName.isEmpty() || !c.organizations.isEmpty()
                    || !c.phones.isEmpty() || !c.emails.isEmpty()) {
                c.systemDirty = true;
                contacts.add(c);
                imported++;
            }
        }
        if (imported > 0) {
            saveGroups();
            saveContacts();
        }
        return imported;
    }

    private static String escapeCsv(String val) {
        if (val == null || val.isEmpty()) return "";
        if (val.contains(",") || val.contains(";") || val.contains("\"") || val.contains("\n") || val.contains("\r")) {
            return "\"" + val.replace("\"", "\"\"") + "\"";
        }
        return val;
    }

    private static int countCharOutsideQuotes(String line, char target) {
        int count = 0;
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') inQuotes = !inQuotes;
            else if (!inQuotes && ch == target) count++;
        }
        return count;
    }

    private static List<List<String>> parseCsvRows(String text, char delim) {
        List<List<String>> rows = new ArrayList<>();
        List<String> curRow = new ArrayList<>();
        StringBuilder curField = new StringBuilder();
        boolean inQuotes = false;
        int len = text.length();

        for (int i = 0; i < len; i++) {
            char ch = text.charAt(i);
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < len && text.charAt(i + 1) == '"') {
                        curField.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    curField.append(ch);
                }
            } else {
                if (ch == '"') {
                    inQuotes = true;
                } else if (ch == delim) {
                    curRow.add(curField.toString());
                    curField.setLength(0);
                } else if (ch == '\r') {
                    if (i + 1 < len && text.charAt(i + 1) == '\n') i++;
                    curRow.add(curField.toString());
                    curField.setLength(0);
                    if (!isBlankRow(curRow)) rows.add(curRow);
                    curRow = new ArrayList<>();
                } else if (ch == '\n') {
                    curRow.add(curField.toString());
                    curField.setLength(0);
                    if (!isBlankRow(curRow)) rows.add(curRow);
                    curRow = new ArrayList<>();
                } else {
                    curField.append(ch);
                }
            }
        }
        if (curField.length() > 0 || !curRow.isEmpty()) {
            curRow.add(curField.toString());
            if (!isBlankRow(curRow)) rows.add(curRow);
        }
        return rows;
    }

    private static boolean isBlankRow(List<String> row) {
        for (String s : row) {
            if (s != null && !s.trim().isEmpty()) return false;
        }
        return true;
    }

    private static String getCsvCol(List<String> row, Map<String, Integer> colIdx, String... names) {
        for (String n : names) {
            Integer idx = colIdx.get(n);
            if (idx != null && idx >= 0 && idx < row.size()) {
                String v = row.get(idx).trim();
                if (!v.isEmpty()) return v;
            }
        }
        return "";
    }

    public synchronized String exportToJsonString() {
        boolean allowPrivate = isPrivateVaultAccessible();
        try {
            JSONArray arr = new JSONArray();
            for (Contact c : contacts) {
                if (c.deletedAt > 0) continue;
                if (c.isPrivate && !allowPrivate) continue;
                arr.put(c.toJson());
            }
            return arr.toString(2);
        } catch (Exception e) {
            return "[]";
        }
    }

    public synchronized int importFromJsonString(String raw) {
        int count = 0;
        try {
            JSONArray arr = new JSONArray(raw);
            List<Contact> parsed = new ArrayList<>();
            Map<String, String> idMap = new HashMap<>();
            long baseTs = System.currentTimeMillis();

            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Contact c = Contact.fromJson(o);
                String oldId = c.id;
                c.deletedAt = 0L;
                c.systemContactId = -1;
                c.systemDirty = !c.isPrivate && !c.isMeCard;
                if (c.isMeCard) {
                    Contact existingMe = getMeContact();
                    c.id = existingMe != null ? existingMe.id : "me_profile";
                } else {
                    c.id = baseTs + "_" + i + "_" + (int) (Math.random() * 10000);
                }
                if (oldId != null && !oldId.isEmpty()) {
                    idMap.put(oldId, c.id);
                }
                parsed.add(c);
            }

            for (Contact c : parsed) {
                for (Contact.RelatedPerson rel : c.relations) {
                    if (!rel.targetId.isEmpty() && idMap.containsKey(rel.targetId)) {
                        rel.targetId = idMap.get(rel.targetId);
                    }
                }
                for (String g : c.groups) {
                    if (!g.isEmpty() && !containsGroupIgnoreCase(groups, g)) {
                        groups.add(g);
                    }
                }
                if (c.isMeCard) {
                    Contact existingMe = getMeContact();
                    if (existingMe != null) {
                        int idx = contacts.indexOf(existingMe);
                        if (idx >= 0) contacts.set(idx, c);
                    } else {
                        contacts.add(c);
                    }
                } else {
                    contacts.add(c);
                    count++;
                }
            }
            saveGroups();
            saveContacts();
        } catch (Exception e) {
            e.printStackTrace();
        }
        return count;
    }

    public synchronized String exportToVcfString() {
        return exportContactsToVcf(getActiveContacts(isPrivateVaultAccessible()), false);
    }

    public synchronized String exportContactsToVcf(List<Contact> list, boolean compactForQr) {
        StringBuilder vcf = new StringBuilder();
        for (Contact c : list) {
            vcf.append("BEGIN:VCARD\r\nVERSION:3.0\r\n");
            String fullFn = (!safe(c.prefix).isEmpty() ? safe(c.prefix) + " " : "") + getFullName(c, true);
            vcf.append("FN:").append(escapeVcfText(fullFn)).append("\r\n");
            vcf.append("N:")
                    .append(escapeVcfComponent(safe(c.lastName))).append(";")
                    .append(escapeVcfComponent(safe(c.firstName))).append(";")
                    .append(escapeVcfComponent(safe(c.middleName))).append(";")
                    .append(escapeVcfComponent(safe(c.prefix))).append(";\r\n");

            int maxPhones = compactForQr ? Math.min(c.phones.size(), 4) : c.phones.size();
            for (int i = 0; i < maxPhones; i++) {
                Contact.CatValue p = c.phones.get(i);
                vcf.append("TEL;TYPE=").append(sanitizeVcfParam(p.cat)).append(":").append(p.val).append("\r\n");
            }
            int maxEmails = compactForQr ? Math.min(c.emails.size(), 3) : c.emails.size();
            for (int i = 0; i < maxEmails; i++) {
                Contact.EmailItem e = c.emails.get(i);
                if (compactForQr) {
                    vcf.append("EMAIL;TYPE=").append(sanitizeVcfParam(e.emailType)).append(":").append(e.val).append("\r\n");
                } else {
                    vcf.append("EMAIL;TYPE=").append(sanitizeVcfParam(e.emailType))
                            .append(";X-PROVIDER=").append(sanitizeVcfParam(e.cat))
                            .append(":").append(e.val).append("\r\n");
                }
            }

            if (!c.nickname.isEmpty()) vcf.append("NICKNAME:").append(escapeVcfText(c.nickname)).append("\r\n");
            if (!compactForQr && !c.phoneticName.isEmpty()) {
                vcf.append("X-PHONETIC-FIRST-NAME:").append(escapeVcfText(c.phoneticName)).append("\r\n");
            }
            int maxOrgs = compactForQr ? Math.min(c.organizations.size(), 1) : c.organizations.size();
            for (int i = 0; i < maxOrgs; i++) {
                if (!c.department.isEmpty() && i == 0) {
                    vcf.append("ORG:").append(escapeVcfComponent(c.organizations.get(i)))
                            .append(";").append(escapeVcfComponent(c.department)).append("\r\n");
                } else {
                    vcf.append("ORG:").append(escapeVcfComponent(c.organizations.get(i))).append("\r\n");
                }
            }
            int maxJobs = compactForQr ? Math.min(c.jobs.size(), 1) : c.jobs.size();
            for (int i = 0; i < maxJobs; i++) {
                vcf.append("TITLE:").append(escapeVcfText(c.jobs.get(i).val)).append("\r\n");
            }
            if (!c.dob.isEmpty()) vcf.append("BDAY:").append(escapeVcfText(c.dob)).append("\r\n");
            int maxUrls = compactForQr ? Math.min(c.websites.size(), 1) : c.websites.size();
            for (int i = 0; i < maxUrls; i++) {
                vcf.append("URL:").append(c.websites.get(i).val.replace("\r", "").replace("\n", "")).append("\r\n");
            }

            if (!compactForQr) {
                if (c.favorite) vcf.append("X-BUSYA-FAV:1\r\n");
                if (!c.groups.isEmpty()) {
                    StringBuilder gs = new StringBuilder();
                    for (int i = 0; i < c.groups.size(); i++) {
                        if (i > 0) gs.append(",");
                        gs.append(escapeVcfComponent(c.groups.get(i)));
                    }
                    vcf.append("CATEGORIES:").append(gs).append("\r\n");
                }
                for (Contact.CatValue m : c.messengers) {
                    vcf.append("X-MESSENGER;TYPE=").append(sanitizeVcfParam(m.cat)).append(":").append(escapeVcfText(m.val)).append("\r\n");
                }
                for (Contact.CatValue s : c.socials) {
                    vcf.append("X-SOCIAL;TYPE=").append(sanitizeVcfParam(s.cat)).append(":").append(escapeVcfText(s.val)).append("\r\n");
                }
                for (Contact.AddressItem ao : c.addresses) {
                    vcf.append("ADR;TYPE=").append(sanitizeVcfParam(ao.type)).append(":")
                            .append(escapeVcfComponent(ao.pobox)).append(";")
                            .append(escapeVcfComponent(ao.apt)).append(";")
                            .append(escapeVcfComponent((ao.street + " " + ao.house).trim())).append(";")
                            .append(escapeVcfComponent(!ao.city.isEmpty() ? ao.city : ao.village)).append(";")
                            .append(escapeVcfComponent(ao.region)).append(";")
                            .append(escapeVcfComponent(ao.zip)).append(";")
                            .append(escapeVcfComponent(ao.country)).append("\r\n");
                }
                try {
                    String extJson = c.toJson().toString();
                    vcf.append("X-BUSYA-EXT:").append(URLEncoder.encode(extJson, "UTF-8")).append("\r\n");
                } catch (Exception ignored) {}
                if (!c.notes.isEmpty()) {
                    vcf.append("NOTE:").append(escapeVcfText(c.notes)).append("\r\n");
                }
                if ("emoji".equals(c.avatarType) && !c.avatar.isEmpty()) {
                    vcf.append("X-BUSYA-EMOJI:").append(c.avatar).append("\r\n");
                } else if ("image".equals(c.avatarType) && !c.avatar.isEmpty()) {
                    String b64 = c.avatar.contains(",") ? c.avatar.substring(c.avatar.indexOf(",") + 1) : c.avatar;
                    vcf.append("PHOTO;ENCODING=b;TYPE=JPEG:").append(b64.replaceAll("\\s+", "")).append("\r\n");
                }
            } else if (!c.sbpNumbers.isEmpty()) {
                Contact.SbpItem sbp = c.sbpNumbers.get(0);
                vcf.append("NOTE:").append(escapeVcfText("SBP " + sbp.bank + " " + sbp.val)).append("\r\n");
            }
            vcf.append("END:VCARD\r\n");
        }
        return vcf.toString();
    }

    public synchronized int importFromVcfString(String raw) {
        if (raw == null || raw.isEmpty()) return 0;
        String[] blocks = raw.split("(?i)BEGIN:VCARD");
        List<Contact> parsedBatch = new ArrayList<>();
        Map<String, String> idMap = new HashMap<>();
        long baseTs = System.currentTimeMillis();
        int idxCounter = 0;

        for (String block : blocks) {
            if (block.trim().isEmpty()) continue;
            Contact c = new Contact();
            String newId = baseTs + "_" + (idxCounter++) + "_" + (int) (Math.random() * 10000);
            c.id = newId;
            Contact extContact = null;
            String oldExtId = null;

            List<String> unfoldedLines = unfoldVcfLines(block);
            for (String rawLine : unfoldedLines) {
                String line = rawLine.trim();
                if (line.isEmpty() || line.equalsIgnoreCase("END:VCARD") || line.toUpperCase(Locale.ROOT).startsWith("VERSION:")) {
                    continue;
                }
                int colonIdx = line.indexOf(':');
                if (colonIdx <= 0) continue;

                String header = line.substring(0, colonIdx).trim();
                String rawVal = line.substring(colonIdx + 1);

                int semiFirst = header.indexOf(';');
                int dotFirst = header.indexOf('.');
                if (dotFirst > 0 && (semiFirst < 0 || dotFirst < semiFirst)) {
                    header = header.substring(dotFirst + 1);
                }

                String propUpper;
                int semiIdx = header.indexOf(';');
                if (semiIdx >= 0) {
                    propUpper = header.substring(0, semiIdx).trim().toUpperCase(Locale.ROOT);
                } else {
                    propUpper = header.toUpperCase(Locale.ROOT);
                }

                String headerUpper = header.toUpperCase(Locale.ROOT);
                boolean isQp = headerUpper.contains("QUOTED-PRINTABLE");
                Charset charset = extractVcfCharset(header);

                if ("X-BUSYA-EXT".equals(propUpper)) {
                    try {
                        String decoded = URLDecoder.decode(rawVal.trim(), "UTF-8");
                        extContact = Contact.fromJson(new JSONObject(decoded));
                        oldExtId = extContact.id;
                    } catch (Exception ignored) {}
                } else if ("N".equals(propUpper)) {
                    String[] p = splitUnescapedDelimiter(rawVal, ';');
                    if (p.length > 0) c.lastName = decodeVcfComponent(p[0], isQp, charset);
                    if (p.length > 1) c.firstName = decodeVcfComponent(p[1], isQp, charset);
                    if (p.length > 2) c.middleName = decodeVcfComponent(p[2], isQp, charset);
                    if (p.length > 3 && c.prefix.isEmpty()) c.prefix = decodeVcfComponent(p[3], isQp, charset);
                } else if ("FN".equals(propUpper)) {
                    String fnVal = decodeVcfComponent(rawVal, isQp, charset);
                    if (c.firstName.isEmpty() && c.lastName.isEmpty() && !fnVal.isEmpty()) {
                        c.firstName = fnVal;
                    }
                } else if ("NICKNAME".equals(propUpper)) {
                    c.nickname = decodeVcfComponent(rawVal, isQp, charset);
                } else if ("X-PHONETIC-FIRST-NAME".equals(propUpper) || "SORT-STRING".equals(propUpper)) {
                    String ph = decodeVcfComponent(rawVal, isQp, charset);
                    if (!ph.isEmpty()) c.phoneticName = ph;
                } else if ("ORG".equals(propUpper)) {
                    String[] parts = splitUnescapedDelimiter(rawVal, ';');
                    String v = parts.length > 0 ? decodeVcfComponent(parts[0], isQp, charset) : "";
                    if (!v.isEmpty() && !c.organizations.contains(v)) c.organizations.add(v);
                    if (parts.length > 1 && c.department.isEmpty()) {
                        c.department = decodeVcfComponent(parts[1], isQp, charset);
                    }
                } else if ("TITLE".equals(propUpper)) {
                    String v = decodeVcfComponent(rawVal, isQp, charset);
                    if (!v.isEmpty() && !containsTypedVal(c.jobs, v)) {
                        c.jobs.add(new Contact.TypedValue("Основная", v));
                    }
                } else if ("BDAY".equals(propUpper)) {
                    c.dob = decodeVcfComponent(rawVal, isQp, charset);
                } else if ("URL".equals(propUpper)) {
                    String v = decodeVcfComponent(rawVal, isQp, charset);
                    if (!v.isEmpty() && !containsTypedVal(c.websites, v)) {
                        c.websites.add(new Contact.TypedValue("Личный", v));
                    }
                } else if ("X-BUSYA-FAV".equals(propUpper)) {
                    if ("1".equals(rawVal.trim())) c.favorite = true;
                } else if ("CATEGORIES".equals(propUpper)) {
                    String rawCats = isQp ? decodeQuotedPrintable(rawVal, charset) : rawVal;
                    for (String part : splitUnescapedDelimiter(rawCats, ',')) {
                        String gt = unescapeVcfText(part).trim();
                        if (!gt.isEmpty() && !c.groups.contains(gt)) {
                            c.groups.add(gt);
                        }
                    }
                } else if ("TEL".equals(propUpper)) {
                    String val = decodeVcfComponent(rawVal, isQp, charset);
                    if (!val.isEmpty()) c.phones.add(new Contact.CatValue(extractType(header, "Мобильный"), val));
                } else if ("X-MESSENGER".equals(propUpper)) {
                    String val = decodeVcfComponent(rawVal, isQp, charset);
                    if (!val.isEmpty()) c.messengers.add(new Contact.CatValue(extractType(header, "WhatsApp*"), val));
                } else if ("EMAIL".equals(propUpper)) {
                    String val = decodeVcfComponent(rawVal, isQp, charset);
                    if (!val.isEmpty()) {
                        String explicitProv = extractNamedParam(header, "X-PROVIDER");
                        String rawType = extractRawTypeParam(header);
                        String emailType = mapVcfEmailType(rawType);
                        String provider;
                        if (!explicitProv.isEmpty()) {
                            provider = explicitProv;
                        } else if (isKnownEmailProviderName(rawType)) {
                            provider = rawType;
                        } else {
                            provider = SystemContactsManager.detectEmailProvider(val);
                        }
                        c.emails.add(new Contact.EmailItem(provider, emailType, val));
                    }
                } else if ("X-SOCIAL".equals(propUpper)) {
                    String val = decodeVcfComponent(rawVal, isQp, charset);
                    if (!val.isEmpty()) c.socials.add(new Contact.CatValue(extractType(header, "VK"), val));
                } else if ("ADR".equals(propUpper)) {
                    String[] p = splitUnescapedDelimiter(rawVal, ';');
                    Contact.AddressItem ao = new Contact.AddressItem();
                    ao.type = mapVcfAddressType(extractType(header, "Домашний"));
                    if (p.length > 0) ao.pobox = decodeVcfComponent(p[0], isQp, charset);
                    if (p.length > 1) ao.apt = decodeVcfComponent(p[1], isQp, charset);
                    if (p.length > 2) ao.street = decodeVcfComponent(p[2], isQp, charset);
                    if (p.length > 3) ao.city = decodeVcfComponent(p[3], isQp, charset);
                    if (p.length > 4) ao.region = decodeVcfComponent(p[4], isQp, charset);
                    if (p.length > 5) ao.zip = decodeVcfComponent(p[5], isQp, charset);
                    if (p.length > 6) ao.country = decodeVcfComponent(p[6], isQp, charset);
                    if (ao.hasAnyValue()) c.addresses.add(ao);
                } else if ("NOTE".equals(propUpper)) {
                    String notePart = decodeVcfComponent(rawVal, isQp, charset);
                    if (!notePart.isEmpty()) {
                        c.notes = c.notes.isEmpty() ? notePart : (c.notes + "\n" + notePart);
                    }
                } else if ("X-BUSYA-EMOJI".equals(propUpper)) {
                    c.avatarType = "emoji";
                    c.avatar = decodeVcfComponent(rawVal, isQp, charset);
                } else if ("PHOTO".equals(propUpper)) {
                    String b64 = rawVal.replaceAll("\\s+", "");
                    if (b64.contains(",")) {
                        b64 = b64.substring(b64.indexOf(",") + 1);
                    }
                    if (!b64.isEmpty() && !b64.toLowerCase(Locale.ROOT).startsWith("http")) {
                        c.avatarType = "image";
                        c.avatar = b64;
                    }
                }
            }

            Contact finalC = extContact != null ? extContact : c;
            finalC.id = newId;
            finalC.systemContactId = -1;
            finalC.deletedAt = 0L;
            finalC.isMeCard = false;
            finalC.systemDirty = !finalC.isPrivate;
            if (!finalC.firstName.isEmpty() || !finalC.lastName.isEmpty()
                    || !finalC.organizations.isEmpty() || !finalC.phones.isEmpty()
                    || !finalC.emails.isEmpty()) {
                if (oldExtId != null && !oldExtId.isEmpty()) {
                    idMap.put(oldExtId, newId);
                }
                parsedBatch.add(finalC);
            }
        }

        for (Contact finalC : parsedBatch) {
            for (Contact.RelatedPerson rel : finalC.relations) {
                if (!rel.targetId.isEmpty() && idMap.containsKey(rel.targetId)) {
                    rel.targetId = idMap.get(rel.targetId);
                }
            }
            for (String gt : finalC.groups) {
                if (!gt.isEmpty() && !containsGroupIgnoreCase(groups, gt)) {
                    groups.add(gt);
                }
            }
            contacts.add(finalC);
        }

        if (!parsedBatch.isEmpty()) {
            saveGroups();
            saveContacts();
        }
        return parsedBatch.size();
    }

    private static boolean containsTypedVal(List<Contact.TypedValue> list, String val) {
        for (Contact.TypedValue tv : list) {
            if (tv.val.equalsIgnoreCase(val)) return true;
        }
        return false;
    }

    private static boolean isKnownEmailProviderName(String s) {
        if (s == null || s.isEmpty()) return false;
        for (String p : ReferenceData.getCategories("emails")) {
            if (p.equalsIgnoreCase(s) && !ReferenceData.isCustomOptionLabel(p)) {
                return true;
            }
        }
        return false;
    }

    private static String mapVcfEmailType(String rawType) {
        if (rawType == null || rawType.isEmpty()) return "Домашняя";
        String up = rawType.toUpperCase(Locale.ROOT);
        if (up.contains("WORK") || rawType.equalsIgnoreCase("Рабочая") || rawType.equalsIgnoreCase("Рабочий")) {
            return "Рабочая";
        }
        if (up.contains("CELL") || up.contains("MOBILE") || rawType.equalsIgnoreCase("Мобильная") || rawType.equalsIgnoreCase("Мобильный")) {
            return "Мобильная";
        }
        if (up.contains("HOME") || up.contains("INTERNET") || up.contains("PREF") || rawType.equalsIgnoreCase("Домашняя") || rawType.equalsIgnoreCase("Домашний")) {
            return "Домашняя";
        }
        if (isKnownEmailProviderName(rawType)) {
            return "Домашняя";
        }
        return rawType;
    }

    private static List<String> unfoldVcfLines(String block) {
        String[] rawLines = block.split("\\r?\\n");
        List<String> out = new ArrayList<>();
        boolean currentIsQp = false;

        for (String line : rawLines) {
            if (line.isEmpty()) continue;
            if (!out.isEmpty() && (line.charAt(0) == ' ' || line.charAt(0) == '\t')) {
                int lastIdx = out.size() - 1;
                String prev = out.get(lastIdx);
                if (currentIsQp && prev.endsWith("=")) {
                    prev = prev.substring(0, prev.length() - 1);
                }
                out.set(lastIdx, prev + line.substring(1));
            } else if (!out.isEmpty() && currentIsQp && out.get(out.size() - 1).endsWith("=")) {
                int lastIdx = out.size() - 1;
                String prev = out.get(lastIdx);
                out.set(lastIdx, prev.substring(0, prev.length() - 1) + line);
            } else {
                int colon = line.indexOf(':');
                currentIsQp = colon > 0 && line.substring(0, colon).toUpperCase(Locale.ROOT).contains("QUOTED-PRINTABLE");
                out.add(line);
            }
        }
        return out;
    }

    private static Charset extractVcfCharset(String header) {
        String cs = extractNamedParam(header, "CHARSET");
        if (!cs.isEmpty()) {
            try {
                return Charset.forName(cs);
            } catch (Exception ignored) {}
        }
        return StandardCharsets.UTF_8;
    }

    private static String extractNamedParam(String header, String paramNameUpper) {
        String up = header.toUpperCase(Locale.ROOT);
        String needle = paramNameUpper + "=";
        int idx = up.indexOf(needle);
        if (idx >= 0) {
            int start = idx + needle.length();
            int end = header.length();
            int semi = header.indexOf(';', start);
            int colon = header.indexOf(':', start);
            if (semi >= 0 && semi < end) end = semi;
            if (colon >= 0 && colon < end) end = colon;
            return header.substring(start, end).replace("\"", "").trim();
        }
        return "";
    }

    private static String decodeVcfComponent(String raw, boolean isQuotedPrintable, Charset charset) {
        if (raw == null) return "";
        String s = isQuotedPrintable ? decodeQuotedPrintable(raw, charset) : raw;
        return unescapeVcfText(s).trim();
    }

    private static String decodeQuotedPrintable(String input, Charset charset) {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        int len = input.length();
        for (int i = 0; i < len; i++) {
            char ch = input.charAt(i);
            if (ch == '=' && i + 2 < len) {
                int hi = Character.digit(input.charAt(i + 1), 16);
                int lo = Character.digit(input.charAt(i + 2), 16);
                if (hi >= 0 && lo >= 0) {
                    baos.write((hi << 4) | lo);
                    i += 2;
                    continue;
                }
            }
            byte[] charBytes = String.valueOf(ch).getBytes(charset);
            baos.write(charBytes, 0, charBytes.length);
        }
        return new String(baos.toByteArray(), charset);
    }

    private static String[] splitUnescapedDelimiter(String s, char delim) {
        List<String> parts = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean escaped = false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (escaped) {
                cur.append('\\').append(ch);
                escaped = false;
            } else if (ch == '\\') {
                escaped = true;
            } else if (ch == delim) {
                parts.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(ch);
            }
        }
        if (escaped) cur.append('\\');
        parts.add(cur.toString());
        return parts.toArray(new String[0]);
    }

    private static String escapeVcfText(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("\r\n", "\n")
                .replace("\r", "\n")
                .replace("\n", "\\n")
                .replace(";", "\\;")
                .replace(",", "\\,");
    }

    private static String escapeVcfComponent(String s) {
        return escapeVcfText(s);
    }

    private static String unescapeVcfText(String s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '\\' && i + 1 < s.length()) {
                char next = s.charAt(++i);
                if (next == 'n' || next == 'N') sb.append('\n');
                else if (next == ';' || next == ',' || next == '\\') sb.append(next);
                else sb.append(next);
            } else {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    private static String sanitizeVcfParam(String p) {
        if (p == null) return "OTHER";
        String clean = p.replace(";", " ").replace(":", " ").replace("\r", "").replace("\n", "").trim();
        return clean.isEmpty() ? "OTHER" : clean;
    }

    private static String mapVcfAddressType(String t) {
        if (t == null) return "Домашний";
        String up = t.toUpperCase(Locale.ROOT);
        if (up.contains("WORK")) return "Рабочий";
        if (up.contains("HOME")) return "Домашний";
        return t;
    }

    private static String extractRawTypeParam(String header) {
        String t = extractNamedParam(header, "TYPE");
        if (!t.isEmpty()) return t;
        String[] params = header.split(";");
        for (int i = 1; i < params.length; i++) {
            String p = params[i].trim();
            if (!p.contains("=") && !p.isEmpty()) {
                return p;
            }
        }
        return "";
    }

    private String extractType(String header, String fallback) {
        String raw = extractRawTypeParam(header);
        if (!raw.isEmpty()) {
            return mapCommonVcfPhoneOrEmailType(raw, fallback);
        }
        return fallback;
    }

    private static String mapCommonVcfPhoneOrEmailType(String rawType, String fallback) {
        String up = rawType.toUpperCase(Locale.ROOT);
        if (up.contains("CELL") || up.contains("MOBILE")) return "Мобильный";
        if (up.contains("FAX") && up.contains("WORK")) return "Рабочий факс";
        if (up.contains("FAX") && up.contains("HOME")) return "Домашний факс";
        if (up.contains("FAX")) return "Факс";
        if (up.contains("PAGER")) return "Пейджер";
        if (up.contains("HOME")) return "Домашний";
        if (up.contains("WORK")) return "Рабочий";
        if (up.equals("MAIN") || up.equals("PREF") || up.equals("VOICE")) return fallback;
        return rawType;
    }

    private static String safe(String s) {
        return s != null ? s.trim() : "";
    }

    private static String readTextFile(File f) throws Exception {
        AtomicFile af = new AtomicFile(f);
        try (FileInputStream fis = af.openRead()) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = fis.read(buf)) != -1) {
                baos.write(buf, 0, n);
            }
            return new String(baos.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static void writeTextFile(File f, String content) throws Exception {
        AtomicFile af = new AtomicFile(f);
        FileOutputStream fos = null;
        try {
            fos = af.startWrite();
            fos.write(content.getBytes(StandardCharsets.UTF_8));
            fos.flush();
            af.finishWrite(fos);
        } catch (Exception e) {
            if (fos != null) {
                af.failWrite(fos);
            }
            throw e;
        }
    }
}
