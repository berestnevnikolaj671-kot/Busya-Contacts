package org.busya.contacts.data;

import android.Manifest;
import android.app.Activity;
import android.content.ContentProviderOperation;
import android.content.ContentProviderResult;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.CallLog;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.telephony.PhoneNumberUtils;
import android.util.Base64;

import org.busya.contacts.model.Contact;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class SystemContactsManager {
    public static final int REQ_CONTACTS_PERMISSIONS = 1001;
    public static final int REQ_CALL_LOG_PERMISSION = 1002;
    public static final String[] CONTACTS_PERMISSIONS = {
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.WRITE_CONTACTS
    };

    private static final Object SYNC_LOCK = new Object();

    private static final String[] MANAGED_MIMETYPES = {
            ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.Website.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.Nickname.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE
    };

    public static class CallRecord {
        public final String number;
        public final int type; // CallLog.Calls.INCOMING_TYPE, OUTGOING_TYPE, MISSED_TYPE
        public final long dateMs;
        public final long durationSec;

        public CallRecord(String number, int type, long dateMs, long durationSec) {
            this.number = number;
            this.type = type;
            this.dateMs = dateMs;
            this.durationSec = durationSec;
        }
    }

    public static boolean hasReadPermission(Context ctx) {
        return ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean hasWritePermission(Context ctx) {
        return ctx.checkSelfPermission(Manifest.permission.WRITE_CONTACTS) == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean hasAllContactsPermissions(Context ctx) {
        return hasReadPermission(ctx) && hasWritePermission(ctx);
    }

    public static boolean hasCallLogPermission(Context ctx) {
        return ctx.checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED;
    }

    public static void requestContactsPermissions(Activity activity) {
        activity.requestPermissions(CONTACTS_PERMISSIONS, REQ_CONTACTS_PERMISSIONS);
    }

    public static void requestCallLogPermission(Activity activity) {
        activity.requestPermissions(new String[]{Manifest.permission.READ_CALL_LOG}, REQ_CALL_LOG_PERMISSION);
    }

    public static void openAppSettings(Context ctx) {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            i.setData(Uri.fromParts("package", ctx.getPackageName(), null));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Exception ignored) {}
    }

    public static boolean isSamePhoneNumber(String numA, String numB) {
        if (numA == null || numB == null) return false;
        String dA = ContactRepository.normalizePhoneDigits(numA);
        String dB = ContactRepository.normalizePhoneDigits(numB);
        if (dA.isEmpty() || dB.isEmpty()) return false;
        if (dA.equals(dB)) return true;
        // National 10-digit subscriber + area/carrier match (e.g. +7 916 123-45-67 vs 916 123-45-67),
        // without ever falsely matching 7-digit tails across different carrier prefixes (916 vs 926)!
        if (dA.length() >= 10 && dB.length() >= 10) {
            String t10A = dA.substring(dA.length() - 10);
            String t10B = dB.substring(dB.length() - 10);
            return t10A.equals(t10B);
        }
        try {
            return PhoneNumberUtils.compare(numA, numB);
        } catch (Exception e) {
            return false;
        }
    }

    public static List<CallRecord> queryCallHistory(Context ctx, List<Contact.CatValue> phones) {
        List<CallRecord> out = new ArrayList<>();
        if (!hasCallLogPermission(ctx) || phones == null || phones.isEmpty()) return out;

        List<String> validPhones = new ArrayList<>();
        for (Contact.CatValue p : phones) {
            if (!ContactRepository.normalizePhoneDigits(p.val).isEmpty()) {
                validPhones.add(p.val);
            }
        }
        if (validPhones.isEmpty()) return out;

        String[] proj = {CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION};
        Cursor c = null;
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                Bundle qArgs = new Bundle();
                qArgs.putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, new String[]{CallLog.Calls.DATE});
                qArgs.putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING);
                qArgs.putInt(ContentResolver.QUERY_ARG_SQL_LIMIT, 600);
                c = ctx.getContentResolver().query(CallLog.Calls.CONTENT_URI, proj, qArgs, null);
            } else {
                c = ctx.getContentResolver().query(
                        CallLog.Calls.CONTENT_URI,
                        proj,
                        null, null,
                        CallLog.Calls.DATE + " DESC"
                );
            }
            if (c != null) {
                int scanned = 0;
                while (c.moveToNext() && out.size() < 15 && scanned < 600) {
                    scanned++;
                    String num = safe(c.getString(0));
                    if (num.isEmpty()) continue;
                    for (String target : validPhones) {
                        if (isSamePhoneNumber(num, target)) {
                            out.add(new CallRecord(num, c.getInt(1), c.getLong(2), c.getLong(3)));
                            break;
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return out;
    }

    public static String resolveRingtoneTitle(Context ctx, String ringtoneUriStr) {
        if (ringtoneUriStr == null || ringtoneUriStr.trim().isEmpty()) return "";
        try {
            Uri uri = Uri.parse(ringtoneUriStr);
            Ringtone r = RingtoneManager.getRingtone(ctx, uri);
            if (r != null) {
                String title = safe(r.getTitle(ctx));
                if (!title.isEmpty()) return title;
            }
            String seg = uri.getLastPathSegment();
            return seg != null ? seg : ringtoneUriStr;
        } catch (Exception e) {
            return ringtoneUriStr;
        }
    }

    public static int syncFromSystem(Context ctx, ContactRepository repo) {
        synchronized (SYNC_LOCK) {
            if (!hasReadPermission(ctx)) return 0;

            ContentResolver cr = ctx.getContentResolver();
            Map<Long, Contact> sysMap = new HashMap<>();

            Cursor c = cr.query(
                    ContactsContract.Contacts.CONTENT_URI,
                    new String[]{
                            ContactsContract.Contacts._ID,
                            ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
                            ContactsContract.Contacts.STARRED,
                            ContactsContract.Contacts.CUSTOM_RINGTONE
                    },
                    null, null, null
            );
            if (c != null) {
                try {
                    while (c.moveToNext()) {
                        long id = c.getLong(0);
                        Contact item = new Contact();
                        item.systemContactId = id;
                        String dn = safe(c.getString(1));
                        if (!dn.isEmpty()) item.firstName = dn;
                        item.favorite = c.getInt(2) == 1;
                        item.customRingtoneUri = safe(c.getString(3));
                        sysMap.put(id, item);
                    }
                } finally {
                    c.close();
                }
            }

            if (!sysMap.isEmpty()) {
                Cursor nc = cr.query(
                        ContactsContract.Data.CONTENT_URI,
                        new String[]{
                                ContactsContract.Data.CONTACT_ID,
                                ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME,
                                ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME,
                                ContactsContract.CommonDataKinds.StructuredName.MIDDLE_NAME
                        },
                        ContactsContract.Data.MIMETYPE + "=?",
                        new String[]{ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE},
                        null
                );
                if (nc != null) {
                    try {
                        while (nc.moveToNext()) {
                            Contact item = sysMap.get(nc.getLong(0));
                            if (item == null) continue;
                            String gn = safe(nc.getString(1));
                            String fn = safe(nc.getString(2));
                            String mn = safe(nc.getString(3));
                            if (!gn.isEmpty() || !fn.isEmpty() || !mn.isEmpty()) {
                                item.firstName = gn;
                                item.lastName = fn;
                                item.middleName = mn;
                            }
                        }
                    } finally {
                        nc.close();
                    }
                }

                Cursor pc = cr.query(
                        ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                        new String[]{
                                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                                ContactsContract.CommonDataKinds.Phone.NUMBER,
                                ContactsContract.CommonDataKinds.Phone.TYPE,
                                ContactsContract.CommonDataKinds.Phone.LABEL
                        },
                        null, null, null
                );
                if (pc != null) {
                    try {
                        while (pc.moveToNext()) {
                            Contact item = sysMap.get(pc.getLong(0));
                            if (item == null) continue;
                            String num = safe(pc.getString(1));
                            if (num.isEmpty()) continue;
                            String label = phoneTypeLabel(pc.getInt(2), pc.getString(3));
                            boolean dup = false;
                            for (Contact.CatValue existing : item.phones) {
                                if (ContactRepository.normalizePhoneDigits(existing.val)
                                        .equals(ContactRepository.normalizePhoneDigits(num))) {
                                    dup = true;
                                    break;
                                }
                            }
                            if (!dup) item.phones.add(new Contact.CatValue(label, num));
                        }
                    } finally {
                        pc.close();
                    }
                }

                Cursor ec = cr.query(
                        ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                        new String[]{
                                ContactsContract.CommonDataKinds.Email.CONTACT_ID,
                                ContactsContract.CommonDataKinds.Email.ADDRESS,
                                ContactsContract.CommonDataKinds.Email.TYPE,
                                ContactsContract.CommonDataKinds.Email.LABEL
                        },
                        null, null, null
                );
                if (ec != null) {
                    try {
                        while (ec.moveToNext()) {
                            Contact item = sysMap.get(ec.getLong(0));
                            if (item == null) continue;
                            String addr = safe(ec.getString(1));
                            if (addr.isEmpty()) continue;
                            boolean dup = false;
                            for (Contact.EmailItem e : item.emails) {
                                if (e.val.equalsIgnoreCase(addr)) {
                                    dup = true;
                                    break;
                                }
                            }
                            if (!dup) {
                                String cat = detectEmailProvider(addr);
                                String et = emailTypeLabel(ec.getInt(2), ec.getString(3));
                                item.emails.add(new Contact.EmailItem(cat, et, addr));
                            }
                        }
                    } finally {
                        ec.close();
                    }
                }

                Cursor dc = cr.query(
                        ContactsContract.Data.CONTENT_URI,
                        new String[]{
                                ContactsContract.Data.CONTACT_ID,
                                ContactsContract.Data.MIMETYPE,
                                ContactsContract.Data.DATA1,
                                ContactsContract.Data.DATA2,
                                ContactsContract.Data.DATA3,
                                ContactsContract.Data.DATA4,
                                ContactsContract.Data.DATA5,
                                ContactsContract.Data.DATA6,
                                ContactsContract.Data.DATA7,
                                ContactsContract.Data.DATA8,
                                ContactsContract.Data.DATA9,
                                ContactsContract.Data.DATA10
                        },
                        ContactsContract.Data.MIMETYPE + " IN (?,?,?,?,?,?)",
                        new String[]{
                                ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE,
                                ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE,
                                ContactsContract.CommonDataKinds.Website.CONTENT_ITEM_TYPE,
                                ContactsContract.CommonDataKinds.Nickname.CONTENT_ITEM_TYPE,
                                ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE,
                                ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE
                        },
                        null
                );
                if (dc != null) {
                    try {
                        while (dc.moveToNext()) {
                            Contact item = sysMap.get(dc.getLong(0));
                            if (item == null) continue;
                            String mime = safe(dc.getString(1));
                            String d1 = safe(dc.getString(2));
                            int d2Type = dc.getInt(3);
                            String d3Label = safe(dc.getString(4));
                            String d4 = safe(dc.getString(5));
                            String d5 = safe(dc.getString(6));
                            String d6 = safe(dc.getString(7));

                            if (ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE.equals(mime)) {
                                if (!d1.isEmpty() && !item.organizations.contains(d1)) item.organizations.add(d1);
                                if (!d4.isEmpty() && !containsTypedVal(item.jobs, d4)) {
                                    item.jobs.add(new Contact.TypedValue("Основная", d4));
                                }
                            } else if (ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE.equals(mime)) {
                                if (!d1.isEmpty()) item.notes = d1;
                            } else if (ContactsContract.CommonDataKinds.Website.CONTENT_ITEM_TYPE.equals(mime)) {
                                if (!d1.isEmpty() && !containsTypedVal(item.websites, d1)) {
                                    item.websites.add(new Contact.TypedValue("Личный", d1));
                                }
                            } else if (ContactsContract.CommonDataKinds.Nickname.CONTENT_ITEM_TYPE.equals(mime)) {
                                if (!d1.isEmpty()) item.nickname = d1;
                            } else if (ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE.equals(mime)) {
                                if (!d1.isEmpty()) {
                                    if (d2Type == ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY
                                            || (d2Type == 0 && item.dob.isEmpty())) {
                                        item.dob = d1;
                                    } else {
                                        String evLabel;
                                        if (d2Type == ContactsContract.CommonDataKinds.Event.TYPE_ANNIVERSARY) {
                                            evLabel = "Годовщина";
                                        } else if (d2Type == ContactsContract.CommonDataKinds.Event.TYPE_CUSTOM && !d3Label.isEmpty()) {
                                            evLabel = d3Label;
                                        } else {
                                            evLabel = "Важная дата";
                                        }
                                        if (!containsTypedVal(item.events, d1)) {
                                            item.events.add(new Contact.TypedValue(evLabel, d1));
                                        }
                                    }
                                }
                            } else if (ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE.equals(mime)) {
                                Contact.AddressItem ao = new Contact.AddressItem();
                                if (d2Type == ContactsContract.CommonDataKinds.StructuredPostal.TYPE_WORK) {
                                    ao.type = "Рабочий";
                                } else if (d2Type == ContactsContract.CommonDataKinds.StructuredPostal.TYPE_CUSTOM && !d3Label.isEmpty()) {
                                    ao.type = d3Label;
                                } else {
                                    ao.type = "Домашний";
                                }
                                ao.street = d4;
                                ao.pobox = d5;
                                ao.district = d6;
                                ao.city = safe(dc.getString(8));
                                ao.region = safe(dc.getString(9));
                                ao.zip = safe(dc.getString(10));
                                ao.country = safe(dc.getString(11));
                                if (ao.hasAnyValue() && !containsSameAddress(item.addresses, ao)) {
                                    item.addresses.add(ao);
                                }
                            }
                        }
                    } finally {
                        dc.close();
                    }
                }
            }

            boolean canWrite = hasWritePermission(ctx) && repo.isAutoSyncSystem();
            List<Contact> batchToSave = new ArrayList<>();
            int synced = 0;

            for (Contact sysContact : sysMap.values()) {
                if (sysContact.firstName.isEmpty() && sysContact.lastName.isEmpty()
                        && sysContact.phones.isEmpty() && sysContact.emails.isEmpty()
                        && sysContact.organizations.isEmpty()) {
                    continue;
                }

                Contact existing = repo.findBySystemId(sysContact.systemContactId);
                if (existing != null && existing.deletedAt > 0) {
                    continue;
                }

                try {
                    Uri contactUri = ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, sysContact.systemContactId);
                    InputStream is = ContactsContract.Contacts.openContactPhotoInputStream(cr, contactUri, false);
                    if (is != null) {
                        Bitmap bmp = BitmapFactory.decodeStream(is);
                        is.close();
                        if (bmp != null) {
                            ByteArrayOutputStream baos = new ByteArrayOutputStream();
                            bmp.compress(Bitmap.CompressFormat.JPEG, 78, baos);
                            sysContact.avatarType = "image";
                            sysContact.avatar = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);
                        }
                    }
                } catch (Exception ignored) {}

                if (existing != null) {
                    Contact updated;
                    try {
                        updated = Contact.fromJson(existing.toJson());
                    } catch (Exception e) {
                        continue;
                    }

                    boolean wasLocallyDirty = updated.systemDirty;

                    if (!wasLocallyDirty) {
                        if (!sysContact.firstName.isEmpty() || !sysContact.lastName.isEmpty() || !sysContact.middleName.isEmpty()) {
                            updated.firstName = sysContact.firstName;
                            updated.lastName = sysContact.lastName;
                            updated.middleName = sysContact.middleName;
                        }
                        updated.favorite = sysContact.favorite;
                        if (sysContact.customRingtoneUri.isEmpty()) {
                            updated.customRingtoneUri = "";
                            updated.customRingtoneTitle = "";
                        } else if (!sysContact.customRingtoneUri.equals(updated.customRingtoneUri)
                                || updated.customRingtoneTitle.isEmpty()) {
                            updated.customRingtoneUri = sysContact.customRingtoneUri;
                            updated.customRingtoneTitle = resolveRingtoneTitle(ctx, sysContact.customRingtoneUri);
                        }
                    } else if (updated.customRingtoneUri.isEmpty() && !sysContact.customRingtoneUri.isEmpty()) {
                        updated.customRingtoneUri = sysContact.customRingtoneUri;
                        updated.customRingtoneTitle = resolveRingtoneTitle(ctx, sysContact.customRingtoneUri);
                    }

                    if (!"emoji".equals(updated.avatarType) && !sysContact.avatar.isEmpty()
                            && (!wasLocallyDirty || updated.avatar.isEmpty())) {
                        updated.avatar = sysContact.avatar;
                        updated.avatarType = sysContact.avatarType;
                    }
                    if (updated.nickname.isEmpty() && !sysContact.nickname.isEmpty()) {
                        updated.nickname = sysContact.nickname;
                    }
                    if (updated.dob.isEmpty() && !sysContact.dob.isEmpty()) {
                        updated.dob = sysContact.dob;
                    }
                    if (updated.notes.isEmpty() && !sysContact.notes.isEmpty()) {
                        updated.notes = sysContact.notes;
                    }

                    if (canWrite && !wasLocallyDirty) {
                        // Clean two-way sync: local state was already pushed, so reflect external Android Contacts edits
                        List<Contact.CatValue> syncedPhones = new ArrayList<>();
                        for (Contact.CatValue sp : sysContact.phones) {
                            String sNorm = ContactRepository.normalizePhoneDigits(sp.val);
                            Contact.CatValue match = null;
                            for (Contact.CatValue ep : updated.phones) {
                                if (ContactRepository.normalizePhoneDigits(ep.val).equals(sNorm)) {
                                    match = ep;
                                    break;
                                }
                            }
                            syncedPhones.add(match != null ? match : sp);
                        }
                        updated.phones = syncedPhones;

                        List<Contact.EmailItem> syncedEmails = new ArrayList<>();
                        for (Contact.EmailItem sem : sysContact.emails) {
                            Contact.EmailItem match = null;
                            for (Contact.EmailItem eem : updated.emails) {
                                if (eem.val.equalsIgnoreCase(sem.val)) {
                                    match = eem;
                                    break;
                                }
                            }
                            syncedEmails.add(match != null ? match : sem);
                        }
                        updated.emails = syncedEmails;
                    } else {
                        // Either read-only mode OR contact had unsynced local edits: union merge without losing local phones/emails!
                        for (Contact.CatValue p : sysContact.phones) {
                            boolean found = false;
                            for (Contact.CatValue ep : updated.phones) {
                                if (ContactRepository.normalizePhoneDigits(ep.val)
                                        .equals(ContactRepository.normalizePhoneDigits(p.val))) {
                                    found = true;
                                    break;
                                }
                            }
                            if (!found) updated.phones.add(p);
                        }
                        for (Contact.EmailItem em : sysContact.emails) {
                            boolean found = false;
                            for (Contact.EmailItem ee : updated.emails) {
                                if (ee.val.equalsIgnoreCase(em.val)) {
                                    found = true;
                                    break;
                                }
                            }
                            if (!found) updated.emails.add(em);
                        }
                        if (canWrite && wasLocallyDirty) {
                            long newSysId = updateContactInSystem(ctx, updated);
                            if (newSysId > 0) {
                                updated.systemContactId = newSysId;
                                updated.systemDirty = false;
                            }
                        }
                    }

                    for (String org : sysContact.organizations) {
                        if (!updated.organizations.contains(org)) updated.organizations.add(org);
                    }
                    for (Contact.TypedValue w : sysContact.websites) {
                        if (!containsTypedVal(updated.websites, w.val)) updated.websites.add(w);
                    }
                    for (Contact.TypedValue ev : sysContact.events) {
                        if (!containsTypedVal(updated.events, ev.val)) updated.events.add(ev);
                    }
                    for (Contact.AddressItem ao : sysContact.addresses) {
                        if (!containsSameAddress(updated.addresses, ao)) updated.addresses.add(ao);
                    }

                    batchToSave.add(updated);
                } else {
                    if (!sysContact.customRingtoneUri.isEmpty()) {
                        sysContact.customRingtoneTitle = resolveRingtoneTitle(ctx, sysContact.customRingtoneUri);
                    }
                    sysContact.id = "sys_" + sysContact.systemContactId;
                    sysContact.systemDirty = false;
                    batchToSave.add(sysContact);
                }
                synced++;
            }

            // Reconcile local contacts whose systemContactId was deleted externally OR local contacts never yet pushed
            List<Contact> currentLocal = repo.getAllRawActiveNonMeContacts();
            for (Contact local : currentLocal) {
                if (local.isPrivate) continue;
                if (local.systemContactId > 0 && !sysMap.containsKey(local.systemContactId)) {
                    try {
                        Contact copy = Contact.fromJson(local.toJson());
                        copy.systemContactId = -1;
                        copy.systemDirty = false;
                        batchToSave.add(copy);
                    } catch (Exception ignored) {}
                } else if (canWrite && local.systemContactId <= 0) {
                    try {
                        Contact copy = Contact.fromJson(local.toJson());
                        long createdSysId = writeContactToSystem(ctx, copy);
                        if (createdSysId > 0) {
                            copy.systemContactId = createdSysId;
                            copy.systemDirty = false;
                            batchToSave.add(copy);
                            synced++;
                        }
                    } catch (Exception ignored) {}
                }
            }

            if (!batchToSave.isEmpty()) {
                repo.upsertContactsBatch(batchToSave);
            }
            return synced;
        }
    }

    public static class SyncAccount {
        public final String name;
        public final String type;

        public SyncAccount(String name, String type) {
            this.name = name != null ? name : "";
            this.type = type != null ? type : "";
        }

        public String displayLabel(String deviceLocalLabel) {
            if (name.isEmpty() && type.isEmpty()) return deviceLocalLabel;
            String low = type.toLowerCase();
            String shortType = type;
            if ("com.google".equalsIgnoreCase(type)) shortType = "Google";
            else if (low.contains("davdroid") || low.contains("davx5") || low.contains("carddav")) shortType = "DAVx⁵ / CardDAV";
            else if (low.contains("nextcloud")) shortType = "Nextcloud";
            else if (low.contains("osp.app.signin") || low.contains("samsung") || low.contains("vnd.sec.contact")) shortType = "Samsung Cloud";
            else if (low.contains("xiaomi") || low.contains("miui")) shortType = "Xiaomi Cloud";
            else if (low.contains("huawei") || low.contains("hwid")) shortType = "Huawei Cloud";
            else if (low.contains("microsoft") || low.contains("outlook") || low.contains("exchange") || low.contains("activesync") || low.contains(".eas")) shortType = "Microsoft / Outlook / Exchange";
            else if (low.contains("yandex")) shortType = "Yandex";
            return name + " (" + shortType + ")";
        }
    }

    public static List<SyncAccount> listAvailableSyncAccounts(Context ctx) {
        List<SyncAccount> out = new ArrayList<>();
        out.add(new SyncAccount("", "")); // Local on device
        Map<String, Boolean> seen = new HashMap<>();

        // 1. Discover accounts already present in RawContacts (works whenever READ_CONTACTS is granted)
        if (hasReadPermission(ctx)) {
            Cursor rc = null;
            try {
                rc = ctx.getContentResolver().query(
                        ContactsContract.RawContacts.CONTENT_URI,
                        new String[]{
                                ContactsContract.RawContacts.ACCOUNT_NAME,
                                ContactsContract.RawContacts.ACCOUNT_TYPE,
                                ContactsContract.RawContacts.RAW_CONTACT_IS_READ_ONLY
                        },
                        ContactsContract.RawContacts.DELETED + "=0",
                        null, null
                );
                if (rc != null) {
                    while (rc.moveToNext()) {
                        String an = safe(rc.getString(0));
                        String at = safe(rc.getString(1));
                        int ro = rc.getInt(2);
                        if (ro == 0 && !an.isEmpty() && !at.isEmpty()) {
                            String key = an + "|" + at;
                            if (!seen.containsKey(key)) {
                                seen.put(key, Boolean.TRUE);
                                out.add(new SyncAccount(an, at));
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
            } finally {
                if (rc != null) rc.close();
            }
        }

        // 2. Also query AccountManager (Google, DAVx5 / CardDAV, Nextcloud, Exchange, etc.)
        try {
            android.accounts.AccountManager am = android.accounts.AccountManager.get(ctx);
            if (am != null) {
                android.accounts.Account[] accs = am.getAccounts();
                if (accs != null) {
                    for (android.accounts.Account a : accs) {
                        if (a == null) continue;
                        String an = safe(a.name);
                        String at = safe(a.type);
                        if (an.isEmpty() || at.isEmpty()) continue;
                        String lowT = at.toLowerCase();
                        // Filter out messenger read-only stubs (whatsapp/telegram/viber) unless they aren't known read-only
                        if (lowT.contains("whatsapp") || lowT.contains("telegram") || lowT.contains("viber") || lowT.contains("signal")) {
                            continue;
                        }
                        String key = an + "|" + at;
                        if (!seen.containsKey(key)) {
                            seen.put(key, Boolean.TRUE);
                            out.add(new SyncAccount(an, at));
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    public static long writeContactToSystem(Context ctx, Contact c) {
        if (!hasWritePermission(ctx) || c.isPrivate || c.isMeCard) return -1;
        try {
            ContactRepository repo = ContactRepository.get(ctx);
            String accName = repo.getSyncAccountName();
            String accType = repo.getSyncAccountType();
            String targetType = (accName.isEmpty() || accType.isEmpty()) ? null : accType;
            String targetName = (accName.isEmpty() || accType.isEmpty()) ? null : accName;

            ArrayList<ContentProviderOperation> ops = new ArrayList<>();
            ops.add(ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, targetType)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, targetName)
                    .build());

            appendContactDataInserts(ops, 0, true, c);

            ContentProviderResult[] res = ctx.getContentResolver().applyBatch(ContactsContract.AUTHORITY, ops);
            if (res.length > 0 && res[0].uri != null) {
                long rawId = ContentUris.parseId(res[0].uri);
                long contactId = lookupContactIdFromRawId(ctx, rawId);
                if (contactId > 0) {
                    updateStarred(ctx, contactId, c.favorite);
                    updateCustomRingtone(ctx, contactId, c.customRingtoneUri);
                }
                return contactId;
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return -1;
    }

    public static long updateContactInSystem(Context ctx, Contact c) {
        if (!hasWritePermission(ctx) || c.isPrivate || c.isMeCard) return -1;
        if (c.systemContactId <= 0) {
            return writeContactToSystem(ctx, c);
        }
        try {
            List<Long> writableRawIds = lookupWritableRawContactIds(ctx, c.systemContactId);
            if (writableRawIds.isEmpty()) {
                if (!contactExistsInSystem(ctx, c.systemContactId)) {
                    return writeContactToSystem(ctx, c);
                }
                updateStarred(ctx, c.systemContactId, c.favorite);
                updateCustomRingtone(ctx, c.systemContactId, c.customRingtoneUri);
                return c.systemContactId;
            }

            long primaryRawId = writableRawIds.get(0);
            ArrayList<ContentProviderOperation> ops = new ArrayList<>();

            StringBuilder mimePlaceholders = new StringBuilder();
            for (int i = 0; i < MANAGED_MIMETYPES.length; i++) {
                if (i > 0) mimePlaceholders.append(",");
                mimePlaceholders.append("?");
            }

            for (Long rawId : writableRawIds) {
                String[] args = new String[1 + MANAGED_MIMETYPES.length];
                args[0] = String.valueOf(rawId);
                System.arraycopy(MANAGED_MIMETYPES, 0, args, 1, MANAGED_MIMETYPES.length);
                ops.add(ContentProviderOperation.newDelete(ContactsContract.Data.CONTENT_URI)
                        .withSelection(ContactsContract.Data.RAW_CONTACT_ID + "=? AND "
                                + ContactsContract.Data.MIMETYPE + " IN (" + mimePlaceholders + ")", args)
                        .build());
            }

            appendContactDataInserts(ops, primaryRawId, false, c);

            ctx.getContentResolver().applyBatch(ContactsContract.AUTHORITY, ops);
            long resolvedContactId = lookupContactIdFromRawId(ctx, primaryRawId);
            long finalId = resolvedContactId > 0 ? resolvedContactId : c.systemContactId;
            updateStarred(ctx, finalId, c.favorite);
            updateCustomRingtone(ctx, finalId, c.customRingtoneUri);
            return finalId;
        } catch (Exception e) {
            e.printStackTrace();
            return c.systemContactId;
        }
    }

    private static void appendContactDataInserts(ArrayList<ContentProviderOperation> ops,
                                                 long rawIdOrBackRef,
                                                 boolean useBackRef,
                                                 Contact c) {
        ops.add(withRawContact(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI), rawIdOrBackRef, useBackRef)
                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME, c.firstName)
                .withValue(ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME, c.lastName)
                .withValue(ContactsContract.CommonDataKinds.StructuredName.MIDDLE_NAME, c.middleName)
                .build());

        if (!c.nickname.isEmpty()) {
            ops.add(withRawContact(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI), rawIdOrBackRef, useBackRef)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Nickname.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Nickname.NAME, c.nickname)
                    .build());
        }

        for (Contact.CatValue p : c.phones) {
            ops.add(withRawContact(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI), rawIdOrBackRef, useBackRef)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, p.val)
                    .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_CUSTOM)
                    .withValue(ContactsContract.CommonDataKinds.Phone.LABEL, p.cat)
                    .build());
        }

        for (Contact.EmailItem em : c.emails) {
            ops.add(withRawContact(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI), rawIdOrBackRef, useBackRef)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Email.ADDRESS, em.val)
                    .withValue(ContactsContract.CommonDataKinds.Email.TYPE, ContactsContract.CommonDataKinds.Email.TYPE_CUSTOM)
                    .withValue(ContactsContract.CommonDataKinds.Email.LABEL, em.emailType)
                    .build());
        }

        int orgCount = Math.max(c.organizations.size(), c.jobs.size());
        for (int i = 0; i < orgCount; i++) {
            String comp = i < c.organizations.size() ? c.organizations.get(i) : "";
            String title = i < c.jobs.size() ? c.jobs.get(i).val : "";
            if (!comp.isEmpty() || !title.isEmpty()) {
                ops.add(withRawContact(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI), rawIdOrBackRef, useBackRef)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.Organization.COMPANY, comp)
                        .withValue(ContactsContract.CommonDataKinds.Organization.TITLE, title)
                        .build());
            }
        }

        for (Contact.TypedValue w : c.websites) {
            if (!w.val.isEmpty()) {
                ops.add(withRawContact(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI), rawIdOrBackRef, useBackRef)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Website.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.Website.URL, w.val)
                        .build());
            }
        }

        if (!c.dob.isEmpty()) {
            ops.add(withRawContact(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI), rawIdOrBackRef, useBackRef)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Event.START_DATE, c.dob)
                    .withValue(ContactsContract.CommonDataKinds.Event.TYPE, ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY)
                    .build());
        }

        for (Contact.TypedValue ev : c.events) {
            if (!ev.val.isEmpty()) {
                ops.add(withRawContact(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI), rawIdOrBackRef, useBackRef)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.Event.START_DATE, ev.val)
                        .withValue(ContactsContract.CommonDataKinds.Event.TYPE, ContactsContract.CommonDataKinds.Event.TYPE_CUSTOM)
                        .withValue(ContactsContract.CommonDataKinds.Event.LABEL, ev.type)
                        .build());
            }
        }

        for (Contact.AddressItem ao : c.addresses) {
            if (ao.hasAnyValue()) {
                String streetFull = (ao.street + (ao.house.isEmpty() ? "" : " " + ao.house)).trim();
                String locality = !ao.city.isEmpty() ? ao.city : ao.village;
                ops.add(withRawContact(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI), rawIdOrBackRef, useBackRef)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.StructuredPostal.TYPE, ContactsContract.CommonDataKinds.StructuredPostal.TYPE_CUSTOM)
                        .withValue(ContactsContract.CommonDataKinds.StructuredPostal.LABEL, ao.type)
                        .withValue(ContactsContract.CommonDataKinds.StructuredPostal.STREET, streetFull)
                        .withValue(ContactsContract.CommonDataKinds.StructuredPostal.POBOX, ao.pobox)
                        .withValue(ContactsContract.CommonDataKinds.StructuredPostal.NEIGHBORHOOD, ao.district)
                        .withValue(ContactsContract.CommonDataKinds.StructuredPostal.CITY, locality)
                        .withValue(ContactsContract.CommonDataKinds.StructuredPostal.REGION, ao.region)
                        .withValue(ContactsContract.CommonDataKinds.StructuredPostal.POSTCODE, ao.zip)
                        .withValue(ContactsContract.CommonDataKinds.StructuredPostal.COUNTRY, ao.country)
                        .build());
            }
        }

        if (!c.notes.isEmpty()) {
            ops.add(withRawContact(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI), rawIdOrBackRef, useBackRef)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Note.NOTE, c.notes)
                    .build());
        }

        if ("image".equals(c.avatarType) && !c.avatar.isEmpty()) {
            try {
                String b64 = c.avatar.contains(",") ? c.avatar.substring(c.avatar.indexOf(",") + 1) : c.avatar;
                byte[] bytes = Base64.decode(b64, Base64.DEFAULT);
                ops.add(withRawContact(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI), rawIdOrBackRef, useBackRef)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.Photo.PHOTO, bytes)
                        .build());
            } catch (Exception ignored) {}
        }
    }

    private static ContentProviderOperation.Builder withRawContact(ContentProviderOperation.Builder b,
                                                                   long rawIdOrBackRef,
                                                                   boolean useBackRef) {
        if (useBackRef) {
            return b.withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, (int) rawIdOrBackRef);
        }
        return b.withValue(ContactsContract.Data.RAW_CONTACT_ID, rawIdOrBackRef);
    }

    private static List<Long> lookupWritableRawContactIds(Context ctx, long systemContactId) {
        List<Long> ids = new ArrayList<>();
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(
                    ContactsContract.RawContacts.CONTENT_URI,
                    new String[]{
                            ContactsContract.RawContacts._ID,
                            ContactsContract.RawContacts.RAW_CONTACT_IS_READ_ONLY
                    },
                    ContactsContract.RawContacts.CONTACT_ID + "=? AND " + ContactsContract.RawContacts.DELETED + "=0",
                    new String[]{String.valueOf(systemContactId)},
                    null
            );
            if (c != null) {
                while (c.moveToNext()) {
                    long rawId = c.getLong(0);
                    int readOnly = c.getInt(1);
                    if (readOnly == 0) ids.add(rawId);
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return ids;
    }

    private static boolean contactExistsInSystem(Context ctx, long systemContactId) {
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(
                    ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, systemContactId),
                    new String[]{ContactsContract.Contacts._ID},
                    null, null, null
            );
            return c != null && c.moveToFirst();
        } catch (Exception e) {
            return false;
        } finally {
            if (c != null) c.close();
        }
    }

    public static void updateStarred(Context ctx, long systemContactId, boolean starred) {
        if (!hasWritePermission(ctx) || systemContactId <= 0) return;
        try {
            ContentValues cv = new ContentValues();
            cv.put(ContactsContract.Contacts.STARRED, starred ? 1 : 0);
            ctx.getContentResolver().update(
                    ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, systemContactId),
                    cv, null, null
            );
        } catch (Exception ignored) {}
    }

    public static void updateCustomRingtone(Context ctx, long systemContactId, String ringtoneUri) {
        if (!hasWritePermission(ctx) || systemContactId <= 0) return;
        try {
            ContentValues cv = new ContentValues();
            if (ringtoneUri == null || ringtoneUri.isEmpty()) {
                cv.putNull(ContactsContract.Contacts.CUSTOM_RINGTONE);
            } else {
                cv.put(ContactsContract.Contacts.CUSTOM_RINGTONE, ringtoneUri);
            }
            ctx.getContentResolver().update(
                    ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, systemContactId),
                    cv, null, null
            );
        } catch (Exception ignored) {}
    }

    public static void deleteFromSystem(Context ctx, long systemContactId) {
        if (!hasWritePermission(ctx) || systemContactId <= 0) return;
        try {
            ctx.getContentResolver().delete(
                    ContactsContract.RawContacts.CONTENT_URI,
                    ContactsContract.RawContacts.CONTACT_ID + "=?",
                    new String[]{String.valueOf(systemContactId)}
            );
        } catch (Exception ignored) {}
    }

    private static long lookupContactIdFromRawId(Context ctx, long rawId) {
        Cursor c = ctx.getContentResolver().query(
                ContactsContract.RawContacts.CONTENT_URI,
                new String[]{ContactsContract.RawContacts.CONTACT_ID},
                ContactsContract.RawContacts._ID + "=?",
                new String[]{String.valueOf(rawId)},
                null
        );
        if (c != null) {
            try {
                if (c.moveToFirst()) return c.getLong(0);
            } finally {
                c.close();
            }
        }
        return -1;
    }

    private static boolean containsTypedVal(List<Contact.TypedValue> list, String val) {
        for (Contact.TypedValue tv : list) {
            if (tv.val.equalsIgnoreCase(val)) return true;
        }
        return false;
    }

    private static boolean containsSameAddress(List<Contact.AddressItem> list, Contact.AddressItem candidate) {
        String q = candidate.toMapQuery().toLowerCase();
        for (Contact.AddressItem a : list) {
            if (!q.isEmpty() && a.toMapQuery().toLowerCase().equals(q)
                    && a.zip.equalsIgnoreCase(candidate.zip)
                    && a.pobox.equalsIgnoreCase(candidate.pobox)) {
                return true;
            }
        }
        return false;
    }

    private static String phoneTypeLabel(int type, String customLabel) {
        if (type == ContactsContract.CommonDataKinds.Phone.TYPE_CUSTOM && customLabel != null && !customLabel.isEmpty()) {
            return customLabel;
        }
        switch (type) {
            case ContactsContract.CommonDataKinds.Phone.TYPE_HOME: return "Домашний";
            case ContactsContract.CommonDataKinds.Phone.TYPE_WORK: return "Рабочий";
            case ContactsContract.CommonDataKinds.Phone.TYPE_MAIN: return "Основной";
            case ContactsContract.CommonDataKinds.Phone.TYPE_FAX_HOME: return "Домашний факс";
            case ContactsContract.CommonDataKinds.Phone.TYPE_FAX_WORK: return "Рабочий факс";
            case ContactsContract.CommonDataKinds.Phone.TYPE_PAGER: return "Пейджер";
            default: return "Мобильный";
        }
    }

    private static String emailTypeLabel(int type, String customLabel) {
        if (type == ContactsContract.CommonDataKinds.Email.TYPE_CUSTOM && customLabel != null && !customLabel.isEmpty()) {
            return customLabel;
        }
        switch (type) {
            case ContactsContract.CommonDataKinds.Email.TYPE_WORK: return "Рабочая";
            case ContactsContract.CommonDataKinds.Email.TYPE_MOBILE: return "Мобильная";
            default: return "Домашняя";
        }
    }

    public static String detectEmailProvider(String email) {
        String low = email != null ? email.toLowerCase() : "";
        if (low.endsWith("@gmail.com")) return "Gmail";
        if (low.endsWith("@yandex.ru") || low.endsWith("@ya.ru")) return "Yandex mail";
        if (low.endsWith("@mail.ru") || low.endsWith("@bk.ru") || low.endsWith("@inbox.ru")) return "Mail.ru";
        if (low.endsWith("@outlook.com") || low.endsWith("@hotmail.com")) return "Outlook";
        if (low.endsWith("@icloud.com")) return "iCloud mail";
        if (low.endsWith("@proton.me") || low.endsWith("@protonmail.com")) return "Proton mail";
        if (low.endsWith("@tutamail.com") || low.endsWith("@tuta.io") || low.endsWith("@tuta.com")) return "Tuta mail";
        if (low.endsWith("@yahoo.com")) return "Yahoo mail";
        if (low.endsWith("@rambler.ru")) return "Rambler";
        return "Другой";
    }

    private static String safe(String s) {
        return s != null ? s.trim() : "";
    }
}
