package org.busya.contacts;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.media.ExifInterface;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Base64;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.busya.contacts.data.ContactRepository;
import org.busya.contacts.data.CryptoBackup;
import org.busya.contacts.data.ReferenceData;
import org.busya.contacts.data.SystemContactsManager;
import org.busya.contacts.i18n.I18n;
import org.busya.contacts.model.Contact;
import org.busya.contacts.ui.M3Theme;
import org.busya.contacts.ui.M3Views;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public class ContactEditorActivity extends Activity {
    private static final int REQ_GALLERY = 3001;
    private static final int REQ_CAMERA = 3002;
    private static final int REQ_RINGTONE = 3003;
    private static final int REQ_SYSTEM_LOCK_EDITOR = 3004;

    private ContactRepository repo;
    private M3Theme theme;

    private String editingId;
    private Contact editingContact;
    private Contact restoredDraft;
    private String draftFileName;
    private boolean authorizedInternal = false;
    private boolean isMeCard = false;
    private boolean editorUiBuilt = false;
    private boolean unlockPromptShowing = false;

    private boolean isFavorite = false;
    private boolean isPrivate = false;
    private boolean bankCardsProtected = false;
    private String bankCardsPinHash = "";
    private boolean bankCardsUnlockedInSession = true;
    private final List<Contact.TypedValue> lockedBankCardsBackup = new ArrayList<>();
    private String customRingtoneUri = "";
    private String customRingtoneTitle = "";
    private int importance = 5;
    private String avatarType = "";
    private String avatarData = "";
    private final Set<String> selectedGroups = new HashSet<>();

    private FrameLayout avatarPreviewHost;
    private TextView removeAvatarBtn;
    private EditText firstNameEt, lastNameEt, middleNameEt, nicknameEt, dobEt, notesEt;
    private TextView importanceBtn, ringtoneValueTv;
    private LinearLayout orgsContainer, jobsContainer, websitesContainer, banksContainer,
            psContainer, cardsContainer, cardsPinBarHost, addCardBtn, sbpContainer, phonesContainer,
            messengersContainer, emailsContainer, socialsContainer,
            eventsContainer, relationsContainer, addressesContainer, groupsWrap;

    private interface OnPickerChanged {
        void onPicked(String item);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        I18n.init(this);
        ReferenceData.init(this);
        repo = ContactRepository.get(this);

        Intent intent = getIntent();
        String action = intent != null ? intent.getAction() : null;
        boolean isExternalInsert = Intent.ACTION_INSERT.equals(action);

        if (savedInstanceState != null) {
            authorizedInternal = savedInstanceState.getBoolean("authorized_internal", false);
            draftFileName = savedInstanceState.getString("draft_file_name", null);
            if (authorizedInternal && !isExternalInsert) {
                isMeCard = savedInstanceState.getBoolean("is_me_card", false);
                editingId = savedInstanceState.getString("editing_id", null);
            }
            restoredDraft = loadDraftFromCache(draftFileName);
        } else {
            String token = intent != null ? intent.getStringExtra("internal_token") : null;
            authorizedInternal = !isExternalInsert && repo.getInternalNavToken().equals(token);
            if (authorizedInternal) {
                isMeCard = intent.getBooleanExtra("is_me_card", false);
                editingId = intent.getStringExtra("contact_id");
            } else {
                // External caller (e.g. ACTION_INSERT): strictly isolate as new contact, never allow Private Vault access!
                isMeCard = false;
                editingId = null;
            }
        }

        if (draftFileName == null || draftFileName.isEmpty()) {
            draftFileName = "editor_draft_" + UUID.randomUUID().toString() + ".json";
        }

        if (authorizedInternal) {
            if (isMeCard && editingId == null) {
                editingContact = repo.getMeContact();
            } else if (editingId != null) {
                editingContact = repo.findActiveById(editingId);
                if (editingContact == null) {
                    deleteDraftCache();
                    finish();
                    return;
                }
            }
        }

        if (editingContact == null && !isMeCard
                && org.busya.contacts.data.ParentalControlManager.isEnabled(this)
                && org.busya.contacts.data.ParentalControlManager.isRestrictAddContacts(this)) {
            Toast.makeText(this, I18n.t("pc_add_blocked_msg"), Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        Contact seed = restoredDraft != null ? restoredDraft : editingContact;
        boolean restoredUnlockFlag = savedInstanceState != null
                && savedInstanceState.getBoolean("bank_cards_unlocked", false);
        if (seed != null) {
            if (editingContact != null) {
                isMeCard = editingContact.isMeCard;
            }
            isFavorite = seed.favorite;
            isPrivate = seed.isPrivate;
            bankCardsProtected = seed.bankCardsProtected;
            bankCardsPinHash = seed.bankCardsPinHash != null ? seed.bankCardsPinHash : "";
            if (seed.isBankCardsPinProtected()) {
                bankCardsUnlockedInSession = restoredUnlockFlag;
                if (!bankCardsUnlockedInSession) {
                    lockedBankCardsBackup.clear();
                    for (Contact.TypedValue tv : seed.bankCards) {
                        lockedBankCardsBackup.add(new Contact.TypedValue(tv.type, tv.val));
                    }
                }
            } else {
                bankCardsUnlockedInSession = true;
            }
            customRingtoneUri = seed.customRingtoneUri;
            customRingtoneTitle = seed.customRingtoneTitle;
            importance = seed.importance;
            avatarType = seed.avatarType;
            avatarData = seed.avatar;
            selectedGroups.addAll(seed.groups);
        }

        if (editingContact != null && editingContact.isPrivate && !repo.isPrivateVaultAccessible()) {
            // Defer building UI until Private Vault is unlocked in onResume()
            theme = M3Theme.of(this);
            LinearLayout blank = new LinearLayout(this);
            M3Theme.applyWindowChrome(this, theme, blank);
            setContentView(blank);
            return;
        }

        ensureEditorUiBuilt();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (editingContact != null && editingContact.isPrivate && !repo.isPrivateVaultAccessible()) {
            if (!unlockPromptShowing) {
                promptUnlockForPrivateContact();
            }
            return;
        }
        ensureEditorUiBuilt();
    }

    private void ensureEditorUiBuilt() {
        if (editorUiBuilt) return;
        editorUiBuilt = true;
        buildUi();
        populateInitialFields();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean("authorized_internal", authorizedInternal);
        outState.putBoolean("is_me_card", isMeCard);
        outState.putBoolean("bank_cards_unlocked", bankCardsUnlockedInSession);
        if (editingId != null) outState.putString("editing_id", editingId);
        if (draftFileName != null) outState.putString("draft_file_name", draftFileName);
        if (editorUiBuilt) {
            saveDraftToCache(collectDraftContactFromUi());
        }
    }

    private void saveDraftToCache(Contact draft) {
        if (draftFileName == null || draft == null) return;
        try {
            File f = new File(getCacheDir(), draftFileName);
            try (FileOutputStream fos = new FileOutputStream(f)) {
                fos.write(draft.toJson().toString().getBytes(StandardCharsets.UTF_8));
                fos.flush();
            }
        } catch (Exception ignored) {}
    }

    private Contact loadDraftFromCache(String fname) {
        if (fname == null || fname.isEmpty()) return null;
        File f = new File(getCacheDir(), fname);
        if (!f.exists()) return null;
        try (FileInputStream fis = new FileInputStream(f)) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = fis.read(buf)) != -1) baos.write(buf, 0, n);
            String json = new String(baos.toByteArray(), StandardCharsets.UTF_8);
            return Contact.fromJson(new JSONObject(json));
        } catch (Exception e) {
            return null;
        }
    }

    private void deleteDraftCache() {
        if (draftFileName == null || draftFileName.isEmpty()) return;
        try {
            File f = new File(getCacheDir(), draftFileName);
            if (f.exists()) f.delete();
        } catch (Exception ignored) {}
    }

    private void promptUnlockForPrivateContact() {
        unlockPromptShowing = true;
        if (repo.isUseSystemLock()) {
            KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
            if (km != null && km.isKeyguardSecure()) {
                Intent i = km.createConfirmDeviceCredentialIntent(I18n.t("private_vault"), I18n.t("enter_pin"));
                if (i != null) {
                    startActivityForResult(i, REQ_SYSTEM_LOCK_EDITOR);
                    return;
                }
            }
        }
        if (repo.hasPin()) {
            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setBackground(M3Views.roundedBg(this, theme.surfaceContainerHigh, 28));
            root.setPadding(M3Views.dp(this, 24), M3Views.dp(this, 22), M3Views.dp(this, 24), M3Views.dp(this, 18));

            TextView title = new TextView(this);
            title.setText(I18n.t("private_vault"));
            title.setTextColor(theme.onSurface);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 19));
            title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            title.setPadding(0, 0, 0, M3Views.dp(this, 12));
            root.addView(title);

            final EditText pinEt = M3Views.outlinedInput(this, theme, I18n.t("enter_pin"));
            pinEt.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
            root.addView(pinEt);

            final AlertDialog dlg = M3Views.createM3Dialog(this, root, true);
            dlg.setOnCancelListener(new DialogInterface.OnCancelListener() {
                @Override public void onCancel(DialogInterface dialog) {
                    unlockPromptShowing = false;
                    deleteDraftCache();
                    finish();
                }
            });

            LinearLayout actions = new LinearLayout(this);
            actions.setGravity(Gravity.END);

            TextView cancelBtn = M3Views.tonalButton(this, theme, I18n.t("cancel"));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.setMarginEnd(M3Views.dp(this, 10));
            cancelBtn.setLayoutParams(clp);
            cancelBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    unlockPromptShowing = false;
                    dlg.dismiss();
                    deleteDraftCache();
                    finish();
                }
            });
            actions.addView(cancelBtn);

            TextView ok = M3Views.filledButton(this, theme, I18n.t("ok"));
            ok.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (repo.verifyPin(pinEt.getText().toString())) {
                        unlockPromptShowing = false;
                        repo.setPrivateVaultUnlocked(true);
                        dlg.dismiss();
                        ensureEditorUiBuilt();
                    } else {
                        Toast.makeText(ContactEditorActivity.this, I18n.t("wrong_pin"), Toast.LENGTH_SHORT).show();
                    }
                }
            });
            actions.addView(ok);
            root.addView(actions);
            dlg.show();
            return;
        }
        unlockPromptShowing = false;
        deleteDraftCache();
        finish();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SYSTEM_LOCK_EDITOR) {
            unlockPromptShowing = false;
            if (resultCode == RESULT_OK) {
                repo.setPrivateVaultUnlocked(true);
                ensureEditorUiBuilt();
            } else {
                deleteDraftCache();
                finish();
            }
            return;
        }
        if (requestCode == REQ_RINGTONE && resultCode == RESULT_OK && data != null) {
            Uri uri = data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI);
            if (uri != null) {
                customRingtoneUri = uri.toString();
                Ringtone r = RingtoneManager.getRingtone(this, uri);
                customRingtoneTitle = r != null ? r.getTitle(this) : uri.getLastPathSegment();
            } else {
                customRingtoneUri = "";
                customRingtoneTitle = "";
            }
            if (ringtoneValueTv != null) {
                ringtoneValueTv.setText(customRingtoneTitle.isEmpty() ? I18n.t("default_ringtone") : customRingtoneTitle);
            }
            return;
        }
        if (resultCode != RESULT_OK || data == null) return;
        try {
            Bitmap bmp = null;
            if (requestCode == REQ_GALLERY && data.getData() != null) {
                bmp = decodeDownsampledWithExif(data.getData(), 800);
            } else if (requestCode == REQ_CAMERA && data.getExtras() != null) {
                Object obj = data.getExtras().get("data");
                if (obj instanceof Bitmap) bmp = (Bitmap) obj;
            }
            if (bmp != null) {
                Bitmap scaled = centerCropScale(bmp, 260);
                if (scaled != bmp) bmp.recycle();
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                scaled.compress(Bitmap.CompressFormat.JPEG, 82, baos);
                scaled.recycle();
                avatarType = "image";
                avatarData = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);
                if (editorUiBuilt) refreshAvatarPreview();
            }
        } catch (OutOfMemoryError | Exception e) {
            e.printStackTrace();
        }
    }

    /**
     * OOM-safe downsampled decode (inJustDecodeBounds + inSampleSize) + EXIF orientation correction.
     */
    private Bitmap decodeDownsampledWithExif(Uri uri, int reqMaxDim) throws Exception {
        int exifOrientation = ExifInterface.ORIENTATION_NORMAL;
        try (InputStream exifIs = getContentResolver().openInputStream(uri)) {
            if (exifIs != null) {
                ExifInterface exif = new ExifInterface(exifIs);
                exifOrientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            }
        } catch (Exception ignored) {}

        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream boundsIs = getContentResolver().openInputStream(uri)) {
            if (boundsIs == null) return null;
            BitmapFactory.decodeStream(boundsIs, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

        int sampleSize = 1;
        int maxSide = Math.max(bounds.outWidth, bounds.outHeight);
        while (maxSide / (sampleSize * 2) >= reqMaxDim) {
            sampleSize *= 2;
        }

        BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
        decodeOpts.inSampleSize = sampleSize;
        Bitmap decoded;
        try (InputStream decodeIs = getContentResolver().openInputStream(uri)) {
            if (decodeIs == null) return null;
            decoded = BitmapFactory.decodeStream(decodeIs, null, decodeOpts);
        }
        if (decoded == null) return null;

        Matrix m = new Matrix();
        boolean needsTransform = false;
        switch (exifOrientation) {
            case ExifInterface.ORIENTATION_ROTATE_90:
                m.postRotate(90);
                needsTransform = true;
                break;
            case ExifInterface.ORIENTATION_ROTATE_180:
                m.postRotate(180);
                needsTransform = true;
                break;
            case ExifInterface.ORIENTATION_ROTATE_270:
                m.postRotate(270);
                needsTransform = true;
                break;
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                m.preScale(-1f, 1f);
                needsTransform = true;
                break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                m.preScale(1f, -1f);
                needsTransform = true;
                break;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                m.postRotate(90);
                m.preScale(-1f, 1f);
                needsTransform = true;
                break;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                m.postRotate(270);
                m.preScale(-1f, 1f);
                needsTransform = true;
                break;
            default:
                break;
        }
        if (!needsTransform) return decoded;
        Bitmap rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.getWidth(), decoded.getHeight(), m, true);
        if (rotated != decoded) decoded.recycle();
        return rotated;
    }

    private void buildUi() {
        theme = M3Theme.of(this);
        I18n.applyLayoutDirection(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        M3Theme.applyWindowChrome(this, theme, root);

        // Top App Bar
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPaddingRelative(M3Views.dp(this, 8), M3Views.dp(this, 8), M3Views.dp(this, 14), M3Views.dp(this, 8));

        ImageView closeBtn = M3Views.iconButton(this, R.drawable.ic_close, theme.onSurface,
                M3Theme.withAlpha(theme.primary, 40), 24, 44);
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                deleteDraftCache();
                finish();
            }
        });
        topBar.addView(closeBtn);

        TextView titleTv = new TextView(this);
        titleTv.setText(isMeCard ? I18n.t("my_profile")
                : (editingContact != null ? I18n.t("edit_contact") : I18n.t("new_contact")));
        titleTv.setTextColor(theme.onSurface);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 19));
        titleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        titleTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        titleTv.setPadding(M3Views.dp(this, 6), 0, M3Views.dp(this, 6), 0);
        topBar.addView(titleTv);

        if (!isMeCard) {
            final ImageView favBtn = M3Views.iconButton(this,
                    isFavorite ? R.drawable.ic_star : R.drawable.ic_star_outline,
                    isFavorite ? theme.starColor : theme.onSurfaceVariant,
                    M3Theme.withAlpha(theme.starColor, 40), 24, 44);
            ((LinearLayout.LayoutParams) favBtn.getLayoutParams()).setMarginEnd(M3Views.dp(this, 6));
            favBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    isFavorite = !isFavorite;
                    favBtn.setImageResource(isFavorite ? R.drawable.ic_star : R.drawable.ic_star_outline);
                    favBtn.setColorFilter(isFavorite ? theme.starColor : theme.onSurfaceVariant, PorterDuff.Mode.SRC_IN);
                }
            });
            topBar.addView(favBtn);
        }

        TextView saveBtn = M3Views.filledButton(this, theme, I18n.t("save"));
        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { saveContact(); }
        });
        topBar.addView(saveBtn);
        root.addView(topBar);

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(M3Views.dp(this, 16), M3Views.dp(this, 8), M3Views.dp(this, 16), M3Views.dp(this, 36));

        // Avatar Picker
        LinearLayout avSection = new LinearLayout(this);
        avSection.setOrientation(LinearLayout.VERTICAL);
        avSection.setGravity(Gravity.CENTER_HORIZONTAL);
        avSection.setPadding(0, M3Views.dp(this, 6), 0, M3Views.dp(this, 12));

        avatarPreviewHost = new FrameLayout(this);
        avatarPreviewHost.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openAvatarPickerDialog(); }
        });
        avSection.addView(avatarPreviewHost);

        LinearLayout addPhotoBtn = M3Views.tonalIconButton(this, theme, R.drawable.ic_camera, I18n.t("add_photo"));
        LinearLayout.LayoutParams aplp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        aplp.topMargin = M3Views.dp(this, 10);
        addPhotoBtn.setLayoutParams(aplp);
        addPhotoBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openAvatarPickerDialog(); }
        });
        avSection.addView(addPhotoBtn);

        removeAvatarBtn = new TextView(this);
        removeAvatarBtn.setText(I18n.t("remove_photo"));
        removeAvatarBtn.setTextColor(theme.error);
        removeAvatarBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 13));
        removeAvatarBtn.setPadding(M3Views.dp(this, 12), M3Views.dp(this, 6), M3Views.dp(this, 12), M3Views.dp(this, 4));
        removeAvatarBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                avatarType = "";
                avatarData = "";
                refreshAvatarPreview();
            }
        });
        avSection.addView(removeAvatarBtn);
        body.addView(avSection);

        // Private Contact & Custom Ringtone Card
        if (!isMeCard) {
            LinearLayout privCard = M3Views.card(this, theme);
            LinearLayout privRow = new LinearLayout(this);
            privRow.setOrientation(LinearLayout.HORIZONTAL);
            privRow.setGravity(Gravity.CENTER_VERTICAL);
            privRow.setPadding(M3Views.dp(this, 16), M3Views.dp(this, 10), M3Views.dp(this, 16), M3Views.dp(this, 10));

            ImageView shIv = M3Views.icon(this, R.drawable.ic_shield, theme.primary, 20);
            ((LinearLayout.LayoutParams) shIv.getLayoutParams()).setMarginEnd(M3Views.dp(this, 12));
            privRow.addView(shIv);

            TextView privTv = new TextView(this);
            privTv.setText(I18n.t("private_contact"));
            privTv.setTextColor(theme.onSurface);
            privTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 15));
            privTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            privRow.addView(privTv);

            Switch privSw = new Switch(this);
            privSw.setChecked(isPrivate);
            privSw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(CompoundButton b, boolean c) { isPrivate = c; }
            });
            privRow.addView(privSw);
            privCard.addView(privRow);

            privCard.addView(M3Views.divider(this, theme));

            LinearLayout rtRow = new LinearLayout(this);
            rtRow.setOrientation(LinearLayout.HORIZONTAL);
            rtRow.setGravity(Gravity.CENTER_VERTICAL);
            rtRow.setPadding(M3Views.dp(this, 16), M3Views.dp(this, 14), M3Views.dp(this, 16), M3Views.dp(this, 14));
            rtRow.setBackground(M3Views.rippleBg(this, 0x00000000, M3Theme.withAlpha(theme.primary, 30), 0));

            ImageView rtIv = M3Views.icon(this, R.drawable.ic_music_note, theme.primary, 20);
            ((LinearLayout.LayoutParams) rtIv.getLayoutParams()).setMarginEnd(M3Views.dp(this, 12));
            rtRow.addView(rtIv);

            TextView rtLbl = new TextView(this);
            rtLbl.setText(I18n.t("custom_ringtone"));
            rtLbl.setTextColor(theme.onSurface);
            rtLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 15));
            rtLbl.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            rtRow.addView(rtLbl);

            ringtoneValueTv = new TextView(this);
            String rtInit = !customRingtoneTitle.isEmpty()
                    ? customRingtoneTitle
                    : (!customRingtoneUri.isEmpty() ? SystemContactsManager.resolveRingtoneTitle(this, customRingtoneUri) : I18n.t("default_ringtone"));
            ringtoneValueTv.setText(rtInit);
            ringtoneValueTv.setTextColor(theme.primary);
            ringtoneValueTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 13));
            rtRow.addView(ringtoneValueTv);

            rtRow.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        Intent i = new Intent(RingtoneManager.ACTION_RINGTONE_PICKER);
                        i.putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_RINGTONE);
                        i.putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true);
                        i.putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true);
                        if (!customRingtoneUri.isEmpty()) {
                            i.putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(customRingtoneUri));
                        }
                        startActivityForResult(i, REQ_RINGTONE);
                    } catch (Exception ignored) {}
                }
            });
            privCard.addView(rtRow);
            body.addView(privCard);
        }

        // 1. NAME, IMPORTANCE & NICKNAME
        body.addView(M3Views.sectionTitle(this, theme, I18n.t("sec_name")));
        LinearLayout nameCard = M3Views.card(this, theme);
        nameCard.setPadding(M3Views.dp(this, 14), M3Views.dp(this, 14), M3Views.dp(this, 14), M3Views.dp(this, 8));

        TextWatcher liveAvatarWatcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { refreshAvatarPreview(); }
            @Override public void afterTextChanged(Editable s) {}
        };

        firstNameEt = M3Views.outlinedInput(this, theme, I18n.t("first_name"));
        firstNameEt.addTextChangedListener(liveAvatarWatcher);
        if (repo.isFieldVisible("firstName")) nameCard.addView(firstNameEt);

        lastNameEt = M3Views.outlinedInput(this, theme, I18n.t("last_name"));
        lastNameEt.addTextChangedListener(liveAvatarWatcher);
        if (repo.isFieldVisible("lastName")) nameCard.addView(lastNameEt);

        middleNameEt = M3Views.outlinedInput(this, theme, I18n.t("middle_name"));
        middleNameEt.addTextChangedListener(liveAvatarWatcher);
        if (repo.isFieldVisible("middleName")) nameCard.addView(middleNameEt);

        nicknameEt = M3Views.outlinedInput(this, theme, I18n.t("nickname"));
        nicknameEt.addTextChangedListener(liveAvatarWatcher);
        nameCard.addView(nicknameEt);

        importanceBtn = buildPickerPill(I18n.t("importance") + ": " + importance + "/10");
        if (!isMeCard) {
            importanceBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    final List<String> levels = Arrays.asList("1", "2", "3", "4", "5", "6", "7", "8", "9", "10");
                    M3Views.showSearchPickerDialog(ContactEditorActivity.this, theme, I18n.t("importance"), levels, new M3Views.OnItemSelected() {
                        @Override
                        public void onSelected(String item) {
                            try {
                                importance = Integer.parseInt(item);
                                importanceBtn.setText(I18n.t("importance") + ": " + importance + "/10 ▾");
                            } catch (Exception ignored) {}
                        }
                    });
                }
            });
            nameCard.addView(importanceBtn);
        }

        dobEt = M3Views.outlinedInput(this, theme, I18n.t("dob") + " (" + I18n.t("date_format_hint") + ")");
        if (repo.isFieldVisible("dob")) nameCard.addView(dobEt);
        body.addView(nameCard);

        refreshAvatarPreview();

        // 2. PHONES
        phonesContainer = new LinearLayout(this);
        phonesContainer.setOrientation(LinearLayout.VERTICAL);
        if (repo.isFieldVisible("phones")) {
            body.addView(M3Views.sectionTitle(this, theme, I18n.t("phones")));
            body.addView(phonesContainer);
            body.addView(buildAddBtn(I18n.t("add_phone"), new View.OnClickListener() {
                @Override public void onClick(View v) { addCatRow(phonesContainer, "phones", "Мобильный", "", InputType.TYPE_CLASS_PHONE); }
            }));
        }

        // 3. MESSENGERS
        messengersContainer = new LinearLayout(this);
        messengersContainer.setOrientation(LinearLayout.VERTICAL);
        if (repo.isFieldVisible("messengers")) {
            body.addView(M3Views.sectionTitle(this, theme, I18n.t("messengers")));
            body.addView(messengersContainer);
            body.addView(buildAddBtn(I18n.t("add_messenger"), new View.OnClickListener() {
                @Override public void onClick(View v) { addCatRow(messengersContainer, "messengers", "WhatsApp*", "", InputType.TYPE_CLASS_TEXT); }
            }));
        }

        // 4. EMAILS
        emailsContainer = new LinearLayout(this);
        emailsContainer.setOrientation(LinearLayout.VERTICAL);
        if (repo.isFieldVisible("emails")) {
            body.addView(M3Views.sectionTitle(this, theme, I18n.t("emails")));
            body.addView(emailsContainer);
            body.addView(buildAddBtn(I18n.t("add_email"), new View.OnClickListener() {
                @Override public void onClick(View v) { addEmailRow("Gmail", "Домашняя", ""); }
            }));
        }

        // 5. SOCIALS
        socialsContainer = new LinearLayout(this);
        socialsContainer.setOrientation(LinearLayout.VERTICAL);
        if (repo.isFieldVisible("socials")) {
            body.addView(M3Views.sectionTitle(this, theme, I18n.t("socials")));
            body.addView(socialsContainer);
            body.addView(buildAddBtn(I18n.t("add_social"), new View.OnClickListener() {
                @Override public void onClick(View v) { addCatRow(socialsContainer, "socials", "VK", "", InputType.TYPE_CLASS_TEXT); }
            }));
        }

        // 6. WORK, WEBSITES & FINANCE
        orgsContainer = new LinearLayout(this);
        orgsContainer.setOrientation(LinearLayout.VERTICAL);
        jobsContainer = new LinearLayout(this);
        jobsContainer.setOrientation(LinearLayout.VERTICAL);
        if (repo.isFieldVisible("organization")) {
            body.addView(M3Views.sectionTitle(this, theme, I18n.t("organizations")));
            body.addView(orgsContainer);
            body.addView(buildAddBtn(I18n.t("add_org"), new View.OnClickListener() {
                @Override public void onClick(View v) { addSimpleTextRow(orgsContainer, I18n.t("organizations"), ""); }
            }));

            body.addView(M3Views.sectionTitle(this, theme, I18n.t("jobs")));
            body.addView(jobsContainer);
            body.addView(buildAddBtn(I18n.t("add_job"), new View.OnClickListener() {
                @Override public void onClick(View v) { addTypedTextRow(jobsContainer, "jobs", "Основная", "", I18n.t("jobs")); }
            }));
        }

        websitesContainer = new LinearLayout(this);
        websitesContainer.setOrientation(LinearLayout.VERTICAL);
        if (repo.isFieldVisible("website")) {
            body.addView(M3Views.sectionTitle(this, theme, I18n.t("websites")));
            body.addView(websitesContainer);
            body.addView(buildAddBtn(I18n.t("add_website"), new View.OnClickListener() {
                @Override public void onClick(View v) { addTypedTextRow(websitesContainer, "websites", "Личный", "", "https://..."); }
            }));
        }

        banksContainer = new LinearLayout(this);
        banksContainer.setOrientation(LinearLayout.VERTICAL);
        body.addView(M3Views.sectionTitle(this, theme, I18n.t("banks")));
        body.addView(banksContainer);
        body.addView(buildAddBtn(I18n.t("add_bank"), new View.OnClickListener() {
            @Override public void onClick(View v) { addDualPickerRow(banksContainer, "banks", "Основной", ReferenceData.banks, ""); }
        }));

        psContainer = new LinearLayout(this);
        psContainer.setOrientation(LinearLayout.VERTICAL);
        body.addView(M3Views.sectionTitle(this, theme, I18n.t("payment_systems")));
        body.addView(psContainer);
        body.addView(buildAddBtn(I18n.t("add_payment_system"), new View.OnClickListener() {
            @Override public void onClick(View v) { addDualPickerRow(psContainer, "paymentSystems", "Российская", ReferenceData.paymentSystems, "Мир"); }
        }));

        cardsContainer = new LinearLayout(this);
        cardsContainer.setOrientation(LinearLayout.VERTICAL);
        cardsPinBarHost = new LinearLayout(this);
        cardsPinBarHost.setOrientation(LinearLayout.VERTICAL);
        body.addView(M3Views.sectionTitle(this, theme, I18n.t("bank_cards")));
        body.addView(cardsPinBarHost);
        body.addView(cardsContainer);
        addCardBtn = buildAddBtn(I18n.t("add_bank_card"), new View.OnClickListener() {
            @Override public void onClick(View v) { addTypedTextRow(cardsContainer, "bankCards", "Основной", "", "0000 0000 0000 0000"); }
        });
        body.addView(addCardBtn);

        sbpContainer = new LinearLayout(this);
        sbpContainer.setOrientation(LinearLayout.VERTICAL);
        body.addView(M3Views.sectionTitle(this, theme, I18n.t("sbp_numbers")));
        body.addView(sbpContainer);
        body.addView(buildAddBtn(I18n.t("add_sbp"), new View.OnClickListener() {
            @Override public void onClick(View v) { addSbpRow("Основной", "Сбербанк", ""); }
        }));

        // 7. IMPORTANT DATES & RELATED PEOPLE
        eventsContainer = new LinearLayout(this);
        eventsContainer.setOrientation(LinearLayout.VERTICAL);
        body.addView(M3Views.sectionTitle(this, theme, I18n.t("events_dates")));
        body.addView(eventsContainer);
        body.addView(buildAddBtn(I18n.t("add_event"), new View.OnClickListener() {
            @Override public void onClick(View v) { addTypedTextRow(eventsContainer, "events", "Годовщина", "", I18n.t("date_format_hint")); }
        }));

        relationsContainer = new LinearLayout(this);
        relationsContainer.setOrientation(LinearLayout.VERTICAL);
        if (!isMeCard) {
            body.addView(M3Views.sectionTitle(this, theme, I18n.t("related_people")));
            body.addView(relationsContainer);
            body.addView(buildAddBtn(I18n.t("add_relation"), new View.OnClickListener() {
                @Override public void onClick(View v) { addRelationRow("Друг", "", ""); }
            }));
        }

        // 8. GROUPS
        groupsWrap = new LinearLayout(this);
        groupsWrap.setOrientation(LinearLayout.VERTICAL);
        if (!isMeCard && repo.isFieldVisible("groups")) {
            body.addView(M3Views.sectionTitle(this, theme, I18n.t("groups")));
            LinearLayout gCard = M3Views.card(this, theme);
            gCard.setPadding(M3Views.dp(this, 12), M3Views.dp(this, 12), M3Views.dp(this, 12), M3Views.dp(this, 12));
            gCard.addView(groupsWrap);
            body.addView(gCard);
            renderGroupChips();
        }

        // 9. ADDRESSES
        addressesContainer = new LinearLayout(this);
        addressesContainer.setOrientation(LinearLayout.VERTICAL);
        if (repo.isFieldVisible("address")) {
            body.addView(M3Views.sectionTitle(this, theme, I18n.t("addresses")));
            body.addView(addressesContainer);
            body.addView(buildAddBtn(I18n.t("add_address"), new View.OnClickListener() {
                @Override public void onClick(View v) { addAddressBlock(new Contact.AddressItem()); }
            }));
        }

        // 10. NOTES
        notesEt = M3Views.outlinedInput(this, theme, I18n.t("notes_hint"));
        notesEt.setMinLines(3);
        notesEt.setGravity(Gravity.TOP | Gravity.START);
        if (repo.isFieldVisible("notes")) {
            body.addView(M3Views.sectionTitle(this, theme, I18n.t("notes")));
            LinearLayout nCard = M3Views.card(this, theme);
            nCard.setPadding(M3Views.dp(this, 14), M3Views.dp(this, 14), M3Views.dp(this, 14), M3Views.dp(this, 8));
            nCard.addView(notesEt);
            body.addView(nCard);
        }

        body.addView(M3Views.buildLegalFooter(this, theme));
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    private void populateInitialFields() {
        Contact source = restoredDraft != null ? restoredDraft : editingContact;
        if (source == null) {
            populateFromExternalInsertIntent();
            if (phonesContainer.getChildCount() == 0) {
                addCatRow(phonesContainer, "phones", "Мобильный", "", InputType.TYPE_CLASS_PHONE);
            }
            refreshAvatarPreview();
            renderBankCardsPinBar();
            return;
        }
        firstNameEt.setText(source.firstName);
        lastNameEt.setText(source.lastName);
        middleNameEt.setText(source.middleName);
        nicknameEt.setText(source.nickname);
        dobEt.setText(source.dob);
        notesEt.setText(source.notes);

        for (Contact.CatValue p : source.phones) addCatRow(phonesContainer, "phones", p.cat, p.val, InputType.TYPE_CLASS_PHONE);
        if (source.phones.isEmpty()) addCatRow(phonesContainer, "phones", "Мобильный", "", InputType.TYPE_CLASS_PHONE);

        for (Contact.CatValue m : source.messengers) addCatRow(messengersContainer, "messengers", m.cat, m.val, InputType.TYPE_CLASS_TEXT);
        for (Contact.EmailItem e : source.emails) addEmailRow(e.cat, e.emailType, e.val);
        for (Contact.CatValue s : source.socials) addCatRow(socialsContainer, "socials", s.cat, s.val, InputType.TYPE_CLASS_TEXT);

        for (String o : source.organizations) addSimpleTextRow(orgsContainer, I18n.t("organizations"), o);
        for (Contact.TypedValue j : source.jobs) addTypedTextRow(jobsContainer, "jobs", j.type, j.val, I18n.t("jobs"));
        for (Contact.TypedValue w : source.websites) addTypedTextRow(websitesContainer, "websites", w.type, w.val, "https://...");
        for (Contact.TypedValue b : source.banks) addDualPickerRow(banksContainer, "banks", b.type, ReferenceData.banks, b.val);
        for (Contact.TypedValue ps : source.paymentSystems) addDualPickerRow(psContainer, "paymentSystems", ps.type, ReferenceData.paymentSystems, ps.val);
        if (bankCardsUnlockedInSession || !bankCardsProtected || bankCardsPinHash.isEmpty()) {
            for (Contact.TypedValue cd : source.bankCards) addTypedTextRow(cardsContainer, "bankCards", cd.type, cd.val, "0000 0000 0000 0000");
        }
        for (Contact.SbpItem sbp : source.sbpNumbers) addSbpRow(sbp.type, sbp.bank, sbp.val);
        for (Contact.TypedValue ev : source.events) addTypedTextRow(eventsContainer, "events", ev.type, ev.val, I18n.t("date_format_hint"));
        for (Contact.RelatedPerson rel : source.relations) addRelationRow(rel.type, rel.targetId, rel.targetName);
        for (Contact.AddressItem ao : source.addresses) addAddressBlock(ao);
        refreshAvatarPreview();
        renderBankCardsPinBar();
    }

    private void populateFromExternalInsertIntent() {
        Intent intent = getIntent();
        if (intent == null || intent.getExtras() == null) return;
        Bundle ex = intent.getExtras();

        String name = safeExtra(ex, ContactsContract.Intents.Insert.NAME);
        if (!name.isEmpty()) {
            String[] parts = name.split("\\s+");
            if (repo.isFieldVisible("firstName") && repo.isFieldVisible("lastName") && parts.length >= 2) {
                firstNameEt.setText(parts[0]);
                StringBuilder rest = new StringBuilder();
                for (int i = 1; i < parts.length; i++) {
                    if (i > 1) rest.append(" ");
                    rest.append(parts[i]);
                }
                lastNameEt.setText(rest.toString());
            } else if (repo.isFieldVisible("firstName")) {
                firstNameEt.setText(name);
            } else if (repo.isFieldVisible("lastName")) {
                lastNameEt.setText(name);
            } else {
                nicknameEt.setText(name);
            }
        }

        String[] phoneKeys = {
                ContactsContract.Intents.Insert.PHONE,
                ContactsContract.Intents.Insert.SECONDARY_PHONE,
                ContactsContract.Intents.Insert.TERTIARY_PHONE
        };
        for (String pk : phoneKeys) {
            String ph = safeExtra(ex, pk);
            if (!ph.isEmpty()) {
                addCatRow(phonesContainer, "phones", "Мобильный", ph, InputType.TYPE_CLASS_PHONE);
            }
        }

        String[] emailKeys = {
                ContactsContract.Intents.Insert.EMAIL,
                ContactsContract.Intents.Insert.SECONDARY_EMAIL,
                ContactsContract.Intents.Insert.TERTIARY_EMAIL
        };
        for (String ek : emailKeys) {
            String em = safeExtra(ex, ek);
            if (!em.isEmpty()) {
                addEmailRow(SystemContactsManager.detectEmailProvider(em), "Домашняя", em);
            }
        }

        String company = safeExtra(ex, ContactsContract.Intents.Insert.COMPANY);
        if (!company.isEmpty()) {
            addSimpleTextRow(orgsContainer, I18n.t("organizations"), company);
        }

        String jobTitle = safeExtra(ex, ContactsContract.Intents.Insert.JOB_TITLE);
        if (!jobTitle.isEmpty()) {
            addTypedTextRow(jobsContainer, "jobs", "Основная", jobTitle, I18n.t("jobs"));
        }

        String notes = safeExtra(ex, ContactsContract.Intents.Insert.NOTES);
        if (!notes.isEmpty()) {
            notesEt.setText(notes);
        }

        String postal = safeExtra(ex, ContactsContract.Intents.Insert.POSTAL);
        if (!postal.isEmpty()) {
            Contact.AddressItem ao = new Contact.AddressItem();
            ao.street = postal;
            addAddressBlock(ao);
        }
    }

    private static String safeExtra(Bundle b, String key) {
        if (b == null || key == null) return "";
        CharSequence cs = b.getCharSequence(key);
        return cs != null ? cs.toString().trim() : "";
    }

    private EditText bindPickerWithCustomInput(LinearLayout card,
                                               final TextView btn,
                                               final String dialogTitle,
                                               final String displayPrefix,
                                               final List<String> options,
                                               String initialVal,
                                               String customTag,
                                               final OnPickerChanged listener) {
        final EditText customEt = M3Views.outlinedInput(this, theme,
                displayPrefix.isEmpty() ? dialogTitle : displayPrefix);
        customEt.setTag(customTag);

        String customLabelInList = findCustomOptionInList(options);
        String initTrimmed = initialVal != null ? initialVal.trim() : "";
        boolean isKnownStandard = false;
        for (String opt : options) {
            if (opt.equalsIgnoreCase(initTrimmed) && !ReferenceData.isCustomOptionLabel(opt)) {
                isKnownStandard = true;
                initTrimmed = opt;
                break;
            }
        }

        if (initTrimmed.isEmpty()) {
            btn.setContentDescription("");
            String emptyText = displayPrefix.isEmpty() ? I18n.t("select_item") : displayPrefix;
            btn.setText(emptyText + " ▾");
            customEt.setVisibility(View.GONE);
        } else if (isKnownStandard) {
            btn.setContentDescription(initTrimmed);
            String locDisp = ReferenceData.localizeLabel(initTrimmed);
            String stdText = displayPrefix.isEmpty() ? locDisp : (displayPrefix + ": " + locDisp);
            btn.setText(stdText + " ▾");
            customEt.setVisibility(View.GONE);
        } else if (customLabelInList != null) {
            btn.setContentDescription(customLabelInList);
            String locCustom = ReferenceData.localizeLabel(customLabelInList);
            String custPillText = displayPrefix.isEmpty() ? locCustom : (displayPrefix + ": " + locCustom);
            btn.setText(custPillText + " ▾");
            if (!ReferenceData.isCustomOptionLabel(initTrimmed)) {
                customEt.setText(initTrimmed);
            }
            customEt.setVisibility(View.VISIBLE);
        } else {
            btn.setContentDescription(initTrimmed);
            String locDisp = ReferenceData.localizeLabel(initTrimmed);
            String text = displayPrefix.isEmpty() ? locDisp : (displayPrefix + ": " + locDisp);
            btn.setText(text + " ▾");
            customEt.setVisibility(View.GONE);
        }

        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                M3Views.showSearchPickerDialog(ContactEditorActivity.this, theme, dialogTitle, options, new M3Views.OnItemSelected() {
                    @Override
                    public void onSelected(String item) {
                        btn.setContentDescription(item);
                        String locDisp = ReferenceData.localizeLabel(item);
                        String pillText = displayPrefix.isEmpty() ? locDisp : (displayPrefix + ": " + locDisp);
                        btn.setText(pillText + " ▾");
                        boolean isCustom = ReferenceData.isCustomOptionLabel(item);
                        customEt.setVisibility(isCustom ? View.VISIBLE : View.GONE);
                        if (isCustom) {
                            customEt.requestFocus();
                        }
                        if (listener != null) listener.onPicked(item);
                    }
                });
            }
        });

        card.addView(customEt);
        return customEt;
    }

    private static String findCustomOptionInList(List<String> options) {
        if (options == null) return null;
        for (String opt : options) {
            if (ReferenceData.isCustomOptionLabel(opt)) return opt;
        }
        return null;
    }

    private String readPickedField(View card, String btnTag, String customTag, String fallbackForType, boolean isValueField) {
        String raw = descOf(card.findViewWithTag(btnTag), "");
        if (ReferenceData.isCustomOptionLabel(raw)) {
            String custom = textOf(card.findViewWithTag(customTag));
            if (!custom.isEmpty()) return custom;
            return isValueField ? "" : fallbackForType;
        }
        if (raw.isEmpty()) {
            return isValueField ? "" : fallbackForType;
        }
        return raw;
    }

    private void addRelationRow(String relType, String targetId, String targetName) {
        final LinearLayout card = M3Views.card(this, theme);
        card.setPadding(M3Views.dp(this, 12), M3Views.dp(this, 12), M3Views.dp(this, 12), M3Views.dp(this, 6));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        final TextView typeBtn = buildPickerPill(ReferenceData.localizeLabel(relType));
        typeBtn.setTag("type");
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.bottomMargin = M3Views.dp(this, 8);
        typeBtn.setLayoutParams(tlp);
        top.addView(typeBtn);
        top.addView(buildRemoveBadge(card));
        card.addView(top);

        bindPickerWithCustomInput(card, typeBtn, I18n.t("related_people"), "",
                ReferenceData.getFieldTypes("relations"), relType, "custom_type", null);

        Contact linked = !targetId.isEmpty() ? repo.findActiveById(targetId) : null;
        String effectiveTargetId = linked != null ? linked.id : "";
        String disp = linked != null ? repo.getFullName(linked, false)
                : (targetName.isEmpty() ? I18n.t("select_item") : I18n.t("other_option"));

        final TextView personBtn = buildPickerPill(disp);
        personBtn.setTag("target_btn");
        personBtn.setContentDescription(effectiveTargetId);
        card.addView(personBtn);

        final EditText customNameEt = M3Views.outlinedInput(this, theme, I18n.t("first_name"));
        customNameEt.setTag("target_name");
        customNameEt.setText(targetName);
        customNameEt.setVisibility(effectiveTargetId.isEmpty() && !targetName.isEmpty() ? View.VISIBLE : View.GONE);
        card.addView(customNameEt);

        personBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final List<Contact> candidates = new ArrayList<>();
                final List<String> labels = new ArrayList<>();
                // Pinned custom option at index 0
                labels.add("Другой");
                for (Contact c : repo.getContacts()) {
                    if (editingId != null && editingId.equals(c.id)) continue;
                    candidates.add(c);
                    String fn = repo.getFullName(c, false);
                    if (!c.phones.isEmpty()) {
                        fn += " (" + c.phones.get(0).val + ")";
                    }
                    labels.add(fn);
                }
                M3Views.showSearchIndexPickerDialog(ContactEditorActivity.this, theme, I18n.t("contacts"), labels, new M3Views.OnIndexSelected() {
                    @Override
                    public void onSelected(int idx, String item) {
                        if (idx == 0) {
                            boolean wasLinkedToPerson = !descOf(personBtn, "").isEmpty();
                            personBtn.setContentDescription("");
                            personBtn.setText(I18n.t("other_option") + " ▾");
                            if (wasLinkedToPerson) customNameEt.setText("");
                            customNameEt.setVisibility(View.VISIBLE);
                            customNameEt.requestFocus();
                        } else if (idx > 0 && idx - 1 < candidates.size()) {
                            Contact chosen = candidates.get(idx - 1);
                            String chosenName = repo.getFullName(chosen, false);
                            personBtn.setContentDescription(chosen.id);
                            personBtn.setText(chosenName + " ▾");
                            customNameEt.setText(chosenName);
                            customNameEt.setVisibility(View.GONE);
                        }
                    }
                });
            }
        });

        relationsContainer.addView(card);
    }

    private void refreshAvatarPreview() {
        if (avatarPreviewHost == null) return;
        avatarPreviewHost.removeAllViews();
        Contact tmp = new Contact();
        tmp.avatarType = avatarType;
        tmp.avatar = avatarData;
        String liveFn = firstNameEt != null ? firstNameEt.getText().toString().trim() : "";
        String liveLn = lastNameEt != null ? lastNameEt.getText().toString().trim() : "";
        String liveMn = middleNameEt != null ? middleNameEt.getText().toString().trim() : "";
        String liveNick = nicknameEt != null ? nicknameEt.getText().toString().trim() : "";
        if (!liveFn.isEmpty() || !liveLn.isEmpty() || !liveMn.isEmpty() || !liveNick.isEmpty()) {
            tmp.firstName = liveFn;
            tmp.lastName = liveLn;
            tmp.middleName = liveMn;
            tmp.nickname = liveNick;
        } else if (editingContact != null) {
            tmp.firstName = editingContact.firstName;
            tmp.lastName = editingContact.lastName;
            tmp.middleName = editingContact.middleName;
            tmp.nickname = editingContact.nickname;
        }
        avatarPreviewHost.addView(M3Views.avatarView(this, theme, tmp, repo, 92));
        if (removeAvatarBtn != null) {
            removeAvatarBtn.setVisibility(avatarData.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }

    private void renderGroupChips() {
        groupsWrap.removeAllViews();
        List<String> allGroups = repo.getGroups();
        if (allGroups.isEmpty()) {
            TextView tv = new TextView(this);
            tv.setText(I18n.t("no_groups"));
            tv.setTextColor(theme.onSurfaceVariant);
            groupsWrap.addView(tv);
            return;
        }
        LinearLayout row = null;
        for (int i = 0; i < allGroups.size(); i++) {
            if (i % 2 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.bottomMargin = M3Views.dp(this, 8);
                row.setLayoutParams(rlp);
                groupsWrap.addView(row);
            }
            final String g = allGroups.get(i);
            TextView ch = M3Views.chip(this, theme, ReferenceData.localizeLabel(g), selectedGroups.contains(g));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            clp.setMarginEnd(M3Views.dp(this, 8));
            ch.setLayoutParams(clp);
            ch.setGravity(Gravity.CENTER);
            ch.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (selectedGroups.contains(g)) selectedGroups.remove(g);
                    else selectedGroups.add(g);
                    renderGroupChips();
                }
            });
            row.addView(ch);
        }
    }

    private LinearLayout buildAddBtn(String label, View.OnClickListener click) {
        LinearLayout btn = M3Views.tonalIconButton(this, theme, R.drawable.ic_add, label);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = M3Views.dp(this, 8);
        btn.setLayoutParams(lp);
        btn.setOnClickListener(click);
        return btn;
    }

    private TextView buildPickerPill(String text) {
        TextView tv = new TextView(this);
        tv.setText(text + " ▾");
        tv.setTextColor(theme.primary);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 14));
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setBackground(M3Views.outlinedRippleBg(this, theme.surfaceContainerLowest, theme.outlineVariant,
                M3Theme.withAlpha(theme.primary, 35), 14));
        tv.setPadding(M3Views.dp(this, 14), M3Views.dp(this, 11), M3Views.dp(this, 14), M3Views.dp(this, 11));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = M3Views.dp(this, 8);
        tv.setLayoutParams(lp);
        return tv;
    }

    private View buildRemoveBadge(final View targetToRemove) {
        FrameLayout rmBox = new FrameLayout(this);
        rmBox.setBackground(M3Views.rippleBg(this, theme.errorContainer, M3Theme.withAlpha(theme.onErrorContainer, 40), 16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(M3Views.dp(this, 32), M3Views.dp(this, 32));
        lp.setMarginStart(M3Views.dp(this, 8));
        rmBox.setLayoutParams(lp);
        ImageView rmIv = M3Views.icon(this, R.drawable.ic_remove, theme.onErrorContainer, 18);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(M3Views.dp(this, 18), M3Views.dp(this, 18));
        ilp.gravity = Gravity.CENTER;
        rmBox.addView(rmIv, ilp);
        rmBox.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                ViewGroup parent = (ViewGroup) targetToRemove.getParent();
                if (parent != null) parent.removeView(targetToRemove);
            }
        });
        return rmBox;
    }

    private void addSimpleTextRow(LinearLayout container, String hint, String val) {
        LinearLayout card = M3Views.card(this, theme);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(M3Views.dp(this, 12), M3Views.dp(this, 10), M3Views.dp(this, 12), M3Views.dp(this, 4));
        EditText et = M3Views.outlinedInput(this, theme, hint);
        et.setText(val);
        et.setTag("val");
        et.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(et);
        card.addView(buildRemoveBadge(card));
        container.addView(card);
    }

    private void addCatRow(LinearLayout container, final String kind, String catVal, String val, int inputType) {
        final LinearLayout card = M3Views.card(this, theme);
        card.setPadding(M3Views.dp(this, 12), M3Views.dp(this, 12), M3Views.dp(this, 12), M3Views.dp(this, 6));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        final TextView catBtn = buildPickerPill(ReferenceData.localizeLabel(catVal));
        catBtn.setTag("cat");
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.bottomMargin = M3Views.dp(this, 8);
        catBtn.setLayoutParams(clp);
        top.addView(catBtn);
        top.addView(buildRemoveBadge(card));
        card.addView(top);

        bindPickerWithCustomInput(card, catBtn, I18n.t("select_item"), "",
                ReferenceData.getCategories(kind), catVal, "custom_cat", null);

        EditText valEt = M3Views.outlinedInput(this, theme, kind.equals("phones") ? "+7..." : "...");
        valEt.setInputType(inputType);
        valEt.setText(val);
        valEt.setTag("val");
        card.addView(valEt);
        container.addView(card);
    }

    private void addEmailRow(String provider, String emailType, String val) {
        final LinearLayout card = M3Views.card(this, theme);
        card.setPadding(M3Views.dp(this, 12), M3Views.dp(this, 12), M3Views.dp(this, 12), M3Views.dp(this, 6));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        final TextView provBtn = buildPickerPill(ReferenceData.localizeLabel(provider));
        provBtn.setTag("cat");
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        plp.bottomMargin = M3Views.dp(this, 8);
        plp.setMarginEnd(M3Views.dp(this, 6));
        provBtn.setLayoutParams(plp);
        top.addView(provBtn);

        final TextView typeBtn = buildPickerPill(ReferenceData.localizeLabel(emailType));
        typeBtn.setTag("etype");
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.bottomMargin = M3Views.dp(this, 8);
        typeBtn.setLayoutParams(tlp);
        top.addView(typeBtn);

        top.addView(buildRemoveBadge(card));
        card.addView(top);

        final EditText valEt = M3Views.outlinedInput(this, theme, "user@example.com");
        valEt.setInputType(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        valEt.setText(val);
        valEt.setTag("val");

        bindPickerWithCustomInput(card, provBtn, "Email", "",
                ReferenceData.getCategories("emails"), provider, "custom_cat", new OnPickerChanged() {
                    @Override
                    public void onPicked(String item) {
                        String dom = ReferenceData.emailDomains.get(item);
                        if (dom != null) {
                            String cur = valEt.getText().toString().trim();
                            if (!cur.isEmpty() && !cur.contains("@")) {
                                valEt.setText(cur + dom);
                            }
                        }
                    }
                });

        bindPickerWithCustomInput(card, typeBtn, I18n.t("emails"), "",
                ReferenceData.getFieldTypes("emailTypes"), emailType, "custom_etype", null);

        card.addView(valEt);
        emailsContainer.addView(card);
    }

    private void addTypedTextRow(LinearLayout container, final String kind, String typeVal, String val, String hint) {
        final LinearLayout card = M3Views.card(this, theme);
        card.setPadding(M3Views.dp(this, 12), M3Views.dp(this, 12), M3Views.dp(this, 12), M3Views.dp(this, 6));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        final TextView typeBtn = buildPickerPill(ReferenceData.localizeLabel(typeVal));
        typeBtn.setTag("type");
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.bottomMargin = M3Views.dp(this, 8);
        typeBtn.setLayoutParams(tlp);
        top.addView(typeBtn);
        top.addView(buildRemoveBadge(card));
        card.addView(top);

        bindPickerWithCustomInput(card, typeBtn, I18n.t("select_item"), "",
                ReferenceData.getFieldTypes(kind), typeVal, "custom_type", null);

        EditText valEt = M3Views.outlinedInput(this, theme, hint);
        valEt.setText(val);
        valEt.setTag("val");
        card.addView(valEt);
        container.addView(card);
    }

    private void addDualPickerRow(LinearLayout container, final String typeKind, String typeVal, final List<String> valueList, String val) {
        final LinearLayout card = M3Views.card(this, theme);
        card.setPadding(M3Views.dp(this, 12), M3Views.dp(this, 12), M3Views.dp(this, 12), M3Views.dp(this, 6));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        final TextView typeBtn = buildPickerPill(ReferenceData.localizeLabel(typeVal));
        typeBtn.setTag("type");
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.bottomMargin = M3Views.dp(this, 8);
        typeBtn.setLayoutParams(tlp);
        top.addView(typeBtn);
        top.addView(buildRemoveBadge(card));
        card.addView(top);

        bindPickerWithCustomInput(card, typeBtn, I18n.t("select_item"), "",
                ReferenceData.getFieldTypes(typeKind), typeVal, "custom_type", null);

        final TextView valBtn = buildPickerPill(val.isEmpty() ? I18n.t("select_item") : ReferenceData.localizeLabel(val));
        valBtn.setTag("val_btn");
        card.addView(valBtn);

        bindPickerWithCustomInput(card, valBtn, I18n.t("select_item"), "",
                valueList, val, "custom_val", null);

        container.addView(card);
    }

    private void addSbpRow(String typeVal, String bankVal, String phoneVal) {
        final LinearLayout card = M3Views.card(this, theme);
        card.setPadding(M3Views.dp(this, 12), M3Views.dp(this, 12), M3Views.dp(this, 12), M3Views.dp(this, 6));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        final TextView typeBtn = buildPickerPill(ReferenceData.localizeLabel(typeVal));
        typeBtn.setTag("type");
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.bottomMargin = M3Views.dp(this, 8);
        typeBtn.setLayoutParams(tlp);
        top.addView(typeBtn);
        top.addView(buildRemoveBadge(card));
        card.addView(top);

        bindPickerWithCustomInput(card, typeBtn, I18n.t("sbp_numbers"), "",
                ReferenceData.getFieldTypes("sbpNumbers"), typeVal, "custom_type", null);

        String initBank = bankVal.isEmpty() ? "Сбербанк" : bankVal;
        final TextView bankBtn = buildPickerPill(initBank);
        bankBtn.setTag("bank");
        card.addView(bankBtn);

        bindPickerWithCustomInput(card, bankBtn, I18n.t("banks"), "",
                ReferenceData.sbpBanks, initBank, "custom_bank", null);

        EditText phoneEt = M3Views.outlinedInput(this, theme, "+7...");
        phoneEt.setInputType(InputType.TYPE_CLASS_PHONE);
        phoneEt.setText(phoneVal);
        phoneEt.setTag("val");
        card.addView(phoneEt);

        sbpContainer.addView(card);
    }

    private void addAddressBlock(Contact.AddressItem ao) {
        final LinearLayout card = M3Views.card(this, theme);
        card.setPadding(M3Views.dp(this, 12), M3Views.dp(this, 12), M3Views.dp(this, 12), M3Views.dp(this, 6));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        String initAddrType = ao.type.isEmpty() ? "Домашний" : ao.type;
        final TextView typeBtn = buildPickerPill(ReferenceData.localizeLabel(initAddrType));
        typeBtn.setTag("addr_type");
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.bottomMargin = M3Views.dp(this, 8);
        typeBtn.setLayoutParams(tlp);
        top.addView(typeBtn);
        top.addView(buildRemoveBadge(card));
        card.addView(top);

        bindPickerWithCustomInput(card, typeBtn, I18n.t("addr_type"), "",
                ReferenceData.getFieldTypes("addresses"), initAddrType, "custom_addr_type", null);

        addAddrPickerField(card, "country", I18n.t("country"), ReferenceData.countries, ao.country);
        addAddrPickerField(card, "district", I18n.t("district"), ReferenceData.districts, ao.district);
        addAddrPickerField(card, "region", I18n.t("region"), ReferenceData.regions, ao.region);
        addAddrPickerField(card, "city", I18n.t("city"), ReferenceData.cities, ao.city);
        addAddrPickerField(card, "village", I18n.t("village"), ReferenceData.getVillages(this), ao.village);
        addAddrTextField(card, "street", I18n.t("street"), ao.street);
        addAddrTextField(card, "house", I18n.t("house"), ao.house);
        addAddrTextField(card, "entrance", I18n.t("entrance"), ao.entrance);
        addAddrTextField(card, "floor", I18n.t("floor"), ao.floor);
        addAddrTextField(card, "apt", I18n.t("apt"), ao.apt);
        addAddrTextField(card, "zip", I18n.t("zip"), ao.zip);
        addAddrTextField(card, "pobox", I18n.t("pobox"), ao.pobox);

        addressesContainer.addView(card);
    }

    private void addAddrPickerField(LinearLayout card, String tag, final String label, final List<String> list, String initVal) {
        final TextView btn = buildPickerPill(initVal.isEmpty() ? label : (label + ": " + ReferenceData.localizeLabel(initVal)));
        btn.setTag(tag);
        card.addView(btn);
        bindPickerWithCustomInput(card, btn, label, label, list, initVal, "custom_" + tag, null);
    }

    private void addAddrTextField(LinearLayout card, String tag, String hint, String initVal) {
        EditText et = M3Views.outlinedInput(this, theme, hint);
        et.setText(initVal);
        et.setTag(tag);
        card.addView(et);
    }

    private void openAvatarPickerDialog() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(M3Views.roundedBg(this, theme.surfaceContainerHigh, 28));
        root.setPadding(M3Views.dp(this, 22), M3Views.dp(this, 20), M3Views.dp(this, 22), M3Views.dp(this, 16));

        TextView title = new TextView(this);
        title.setText(I18n.t("add_photo"));
        title.setTextColor(theme.onSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 19));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPadding(0, 0, 0, M3Views.dp(this, 12));
        root.addView(title);

        final AlertDialog dlg = M3Views.createM3Dialog(this, root, true);

        LinearLayout galBtn = M3Views.filledIconButton(this, theme, R.drawable.ic_photo, I18n.t("from_gallery"));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.bottomMargin = M3Views.dp(this, 10);
        galBtn.setLayoutParams(glp);
        galBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                dlg.dismiss();
                try {
                    Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                    i.setType("image/*");
                    startActivityForResult(i, REQ_GALLERY);
                } catch (Exception ignored) {}
            }
        });
        root.addView(galBtn);

        LinearLayout camBtn = M3Views.tonalIconButton(this, theme, R.drawable.ic_camera, I18n.t("take_photo"));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = M3Views.dp(this, 12);
        camBtn.setLayoutParams(clp);
        camBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                dlg.dismiss();
                try {
                    startActivityForResult(new Intent(MediaStore.ACTION_IMAGE_CAPTURE), REQ_CAMERA);
                } catch (Exception ignored) {}
            }
        });
        root.addView(camBtn);

        TextView emoLbl = new TextView(this);
        emoLbl.setText(I18n.t("pick_emoji"));
        emoLbl.setTextColor(theme.onSurfaceVariant);
        emoLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 13));
        emoLbl.setGravity(Gravity.CENTER);
        emoLbl.setPadding(0, 0, 0, M3Views.dp(this, 8));
        root.addView(emoLbl);

        ScrollView sv = new ScrollView(this);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, M3Views.dp(this, 160)));
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(6);
        for (final String e : ReferenceData.emojis) {
            TextView cell = new TextView(this);
            cell.setText(e);
            cell.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 24);
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(M3Views.dp(this, 8), M3Views.dp(this, 8), M3Views.dp(this, 8), M3Views.dp(this, 8));
            cell.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    avatarType = "emoji";
                    avatarData = e;
                    refreshAvatarPreview();
                    dlg.dismiss();
                }
            });
            grid.addView(cell);
        }
        sv.addView(grid);
        root.addView(sv);

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.END);
        actions.setPadding(0, M3Views.dp(this, 10), 0, 0);
        TextView cancel = M3Views.tonalButton(this, theme, I18n.t("cancel"));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); }
        });
        actions.addView(cancel);
        root.addView(actions);

        dlg.show();
    }

    private Contact collectDraftContactFromUi() {
        Contact c = new Contact();
        if (editingContact != null) {
            c.id = editingContact.id;
            c.systemContactId = editingContact.systemContactId;
        } else if (isMeCard) {
            c.id = "me_profile";
        }
        c.isMeCard = isMeCard;
        c.isPrivate = !isMeCard && isPrivate;
        c.customRingtoneUri = customRingtoneUri;
        c.customRingtoneTitle = customRingtoneTitle;
        c.firstName = firstNameEt.getText().toString().trim();
        c.lastName = lastNameEt.getText().toString().trim();
        c.middleName = middleNameEt.getText().toString().trim();
        c.nickname = nicknameEt.getText().toString().trim();
        c.importance = importance;
        c.dob = dobEt.getText().toString().trim();
        c.notes = notesEt.getText().toString().trim();
        c.favorite = !isMeCard && isFavorite;
        c.avatarType = avatarType;
        c.avatar = avatarData;

        c.organizations = new ArrayList<>();
        for (int i = 0; i < orgsContainer.getChildCount(); i++) {
            EditText et = orgsContainer.getChildAt(i).findViewWithTag("val");
            if (et != null && !et.getText().toString().trim().isEmpty()) {
                c.organizations.add(et.getText().toString().trim());
            }
        }
        c.jobs = readTypedContainer(jobsContainer, "Основная");
        c.websites = readTypedContainer(websitesContainer, "Личный");
        c.banks = readDualPickerContainer(banksContainer);
        c.paymentSystems = readDualPickerContainer(psContainer);
        if (!bankCardsUnlockedInSession && bankCardsProtected && !bankCardsPinHash.isEmpty()) {
            c.bankCards = new ArrayList<>();
            for (Contact.TypedValue tv : lockedBankCardsBackup) {
                c.bankCards.add(new Contact.TypedValue(tv.type, tv.val));
            }
        } else {
            c.bankCards = readTypedContainer(cardsContainer, "Основной");
        }
        c.bankCardsProtected = bankCardsProtected && !bankCardsPinHash.isEmpty();
        c.bankCardsPinHash = c.bankCardsProtected ? bankCardsPinHash : "";
        c.events = readTypedContainer(eventsContainer, "Годовщина");

        c.relations = new ArrayList<>();
        for (int i = 0; i < relationsContainer.getChildCount(); i++) {
            View card = relationsContainer.getChildAt(i);
            String rType = readPickedField(card, "type", "custom_type", "Друг", false);
            String tid = descOf(card.findViewWithTag("target_btn"), "");
            String tname = textOf(card.findViewWithTag("target_name"));
            if (!tid.isEmpty()) {
                Contact linked = repo.findActiveById(tid);
                if (linked != null) tname = repo.getFullName(linked, true);
            }
            if (!tid.isEmpty() || !tname.isEmpty()) {
                c.relations.add(new Contact.RelatedPerson(rType, tid, tname));
            }
        }

        c.sbpNumbers = new ArrayList<>();
        for (int i = 0; i < sbpContainer.getChildCount(); i++) {
            View card = sbpContainer.getChildAt(i);
            String sbpType = readPickedField(card, "type", "custom_type", "Основной", false);
            String sbpBank = readPickedField(card, "bank", "custom_bank", "", true);
            String v = textOf(card.findViewWithTag("val"));
            if (!v.isEmpty()) {
                c.sbpNumbers.add(new Contact.SbpItem(sbpType, sbpBank, v));
            }
        }

        c.phones = readCatContainer(phonesContainer, "Мобильный");
        c.messengers = readCatContainer(messengersContainer, "WhatsApp*");
        c.socials = readCatContainer(socialsContainer, "VK");
        c.emails = readEmailsContainer();
        c.groups = new ArrayList<>(selectedGroups);

        c.addresses = new ArrayList<>();
        for (int i = 0; i < addressesContainer.getChildCount(); i++) {
            View card = addressesContainer.getChildAt(i);
            Contact.AddressItem ao = new Contact.AddressItem();
            ao.type = readPickedField(card, "addr_type", "custom_addr_type", "Домашний", false);
            ao.country = readPickedField(card, "country", "custom_country", "", true);
            ao.district = readPickedField(card, "district", "custom_district", "", true);
            ao.region = readPickedField(card, "region", "custom_region", "", true);
            ao.city = readPickedField(card, "city", "custom_city", "", true);
            ao.village = readPickedField(card, "village", "custom_village", "", true);
            ao.street = textOf(card.findViewWithTag("street"));
            ao.house = textOf(card.findViewWithTag("house"));
            ao.entrance = textOf(card.findViewWithTag("entrance"));
            ao.floor = textOf(card.findViewWithTag("floor"));
            ao.apt = textOf(card.findViewWithTag("apt"));
            ao.zip = textOf(card.findViewWithTag("zip"));
            ao.pobox = textOf(card.findViewWithTag("pobox"));
            if (ao.hasAnyValue()) c.addresses.add(ao);
        }
        return c;
    }

    private void saveContact() {
        Contact draft = collectDraftContactFromUi();

        boolean anyNameFieldVisible = repo.isFieldVisible("firstName")
                || repo.isFieldVisible("lastName")
                || repo.isFieldVisible("middleName")
                || repo.isFieldVisible("organization");

        if (draft.firstName.isEmpty() && draft.lastName.isEmpty() && draft.middleName.isEmpty()
                && draft.nickname.isEmpty() && draft.organizations.isEmpty()) {
            boolean allowPhoneOrEmailFallback = (!anyNameFieldVisible || editingContact != null)
                    && (!draft.phones.isEmpty() || !draft.emails.isEmpty());
            if (!allowPhoneOrEmailFallback) {
                M3Views.showAlert(this, theme, I18n.t("contacts"), I18n.t("enter_name_error"));
                return;
            }
        }

        final Contact c = editingContact != null ? editingContact : new Contact();
        if (c.id == null || c.id.isEmpty()) {
            c.id = isMeCard ? "me_profile" : (System.currentTimeMillis() + "_" + (int) (Math.random() * 10000));
        }
        final long previousSysId = c.systemContactId;

        c.isMeCard = draft.isMeCard;
        c.isPrivate = draft.isPrivate;
        c.customRingtoneUri = draft.customRingtoneUri;
        c.customRingtoneTitle = draft.customRingtoneTitle;
        c.firstName = draft.firstName;
        c.lastName = draft.lastName;
        c.middleName = draft.middleName;
        c.nickname = draft.nickname;
        c.importance = draft.importance;
        c.dob = draft.dob;
        c.notes = draft.notes;
        c.favorite = draft.favorite;
        c.avatarType = draft.avatarType;
        c.avatar = draft.avatar;
        c.organizations = draft.organizations;
        c.jobs = draft.jobs;
        c.websites = draft.websites;
        c.banks = draft.banks;
        c.paymentSystems = draft.paymentSystems;
        c.bankCards = draft.bankCards;
        c.bankCardsProtected = draft.bankCardsProtected;
        c.bankCardsPinHash = draft.bankCardsPinHash;
        c.events = draft.events;
        c.relations = draft.relations;
        c.sbpNumbers = draft.sbpNumbers;
        c.phones = draft.phones;
        c.messengers = draft.messengers;
        c.socials = draft.socials;
        c.emails = draft.emails;
        c.groups = draft.groups;
        c.addresses = draft.addresses;

        final boolean canPushNow = !c.isPrivate && !c.isMeCard
                && repo.isAutoSyncSystem() && SystemContactsManager.hasWritePermission(this);

        if (c.isPrivate) {
            c.systemContactId = -1;
            c.systemDirty = false;
        } else if (!c.isMeCard) {
            c.systemDirty = true;
        }

        repo.upsertContact(c);
        deleteDraftCache();

        // Perform ContactsContract IPC asynchronously so tapping Save returns instantaneously
        final Context appCtx = getApplicationContext();
        final Contact snapshot;
        try {
            snapshot = Contact.fromJson(c.toJson());
        } catch (Exception e) {
            finish();
            return;
        }

        if ((c.isPrivate && previousSysId > 0) || canPushNow) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    if (snapshot.isPrivate && previousSysId > 0) {
                        SystemContactsManager.deleteFromSystem(appCtx, previousSysId);
                    } else if (canPushNow) {
                        long sysId;
                        if (snapshot.systemContactId <= 0) {
                            sysId = SystemContactsManager.writeContactToSystem(appCtx, snapshot);
                        } else {
                            sysId = SystemContactsManager.updateContactInSystem(appCtx, snapshot);
                        }
                        if (sysId > 0) {
                            ContactRepository r = ContactRepository.get(appCtx);
                            synchronized (r) {
                                Contact live = r.findById(snapshot.id);
                                if (live != null) {
                                    live.systemContactId = sysId;
                                    live.systemDirty = false;
                                    r.saveContacts();
                                }
                            }
                        }
                    }
                }
            }).start();
        }

        finish();
    }

    private List<Contact.EmailItem> readEmailsContainer() {
        List<Contact.EmailItem> res = new ArrayList<>();
        for (int i = 0; i < emailsContainer.getChildCount(); i++) {
            View card = emailsContainer.getChildAt(i);
            String v = textOf(card.findViewWithTag("val"));
            if (!v.isEmpty()) {
                String cat = readPickedField(card, "cat", "custom_cat", SystemContactsManager.detectEmailProvider(v), false);
                String etype = readPickedField(card, "etype", "custom_etype", "Домашняя", false);
                res.add(new Contact.EmailItem(cat, etype, v));
            }
        }
        return res;
    }

    private List<Contact.CatValue> readCatContainer(LinearLayout container, String defCat) {
        List<Contact.CatValue> res = new ArrayList<>();
        for (int i = 0; i < container.getChildCount(); i++) {
            View card = container.getChildAt(i);
            String v = textOf(card.findViewWithTag("val"));
            if (!v.isEmpty()) {
                String cat = readPickedField(card, "cat", "custom_cat", defCat, false);
                res.add(new Contact.CatValue(cat, v));
            }
        }
        return res;
    }

    private List<Contact.TypedValue> readTypedContainer(LinearLayout container, String defType) {
        List<Contact.TypedValue> res = new ArrayList<>();
        for (int i = 0; i < container.getChildCount(); i++) {
            View card = container.getChildAt(i);
            String v = textOf(card.findViewWithTag("val"));
            if (!v.isEmpty()) {
                String t = readPickedField(card, "type", "custom_type", defType, false);
                res.add(new Contact.TypedValue(t, v));
            }
        }
        return res;
    }

    private List<Contact.TypedValue> readDualPickerContainer(LinearLayout container) {
        List<Contact.TypedValue> res = new ArrayList<>();
        for (int i = 0; i < container.getChildCount(); i++) {
            View card = container.getChildAt(i);
            String t = readPickedField(card, "type", "custom_type", "Основной", false);
            String val = readPickedField(card, "val_btn", "custom_val", "", true);
            if (!val.isEmpty()) {
                res.add(new Contact.TypedValue(t, val));
            }
        }
        return res;
    }

    private String descOf(View v, String fallback) {
        if (v != null && v.getContentDescription() != null) {
            String s = v.getContentDescription().toString().trim();
            if (!s.isEmpty()) return s;
        }
        return fallback;
    }

    private String textOf(View v) {
        if (v instanceof EditText) return ((EditText) v).getText().toString().trim();
        return "";
    }

    private void renderBankCardsPinBar() {
        if (cardsPinBarHost == null) return;
        cardsPinBarHost.removeAllViews();

        boolean isProtected = bankCardsProtected && !bankCardsPinHash.isEmpty();
        boolean isLocked = isProtected && !bankCardsUnlockedInSession;

        if (cardsContainer != null) {
            cardsContainer.setVisibility(isLocked ? View.GONE : View.VISIBLE);
        }
        if (addCardBtn != null) {
            addCardBtn.setVisibility(isLocked ? View.GONE : View.VISIBLE);
        }

        LinearLayout box = M3Views.card(this, theme);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(M3Views.dp(this, 14), M3Views.dp(this, 12), M3Views.dp(this, 14), M3Views.dp(this, 12));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.bottomMargin = M3Views.dp(this, 8);
        box.setLayoutParams(blp);

        if (isLocked) {
            LinearLayout hdr = new LinearLayout(this);
            hdr.setOrientation(LinearLayout.HORIZONTAL);
            hdr.setGravity(Gravity.CENTER_VERTICAL);
            ImageView iv = M3Views.icon(this, R.drawable.ic_lock, theme.primary, 20);
            ((LinearLayout.LayoutParams) iv.getLayoutParams()).setMarginEnd(M3Views.dp(this, 10));
            hdr.addView(iv);
            TextView tv = new TextView(this);
            tv.setText(I18n.t("card_pin_protected_badge"));
            tv.setTextColor(theme.onSurface);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 14.5f));
            tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            hdr.addView(tv);
            box.addView(hdr);

            if (!lockedBankCardsBackup.isEmpty()) {
                StringBuilder masked = new StringBuilder();
                for (int i = 0; i < lockedBankCardsBackup.size(); i++) {
                    if (i > 0) masked.append("\n");
                    Contact.TypedValue cd = lockedBankCardsBackup.get(i);
                    masked.append(ReferenceData.localizeLabel(cd.type))
                            .append(": ")
                            .append(Contact.maskCardNumber(cd.val));
                }
                TextView preview = new TextView(this);
                preview.setText(masked.toString());
                preview.setTextColor(theme.onSurfaceVariant);
                preview.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 13));
                preview.setPadding(0, M3Views.dp(this, 6), 0, M3Views.dp(this, 10));
                box.addView(preview);
            }

            TextView unlockBtn = M3Views.filledButton(this, theme, I18n.t("card_pin_unlock_btn"));
            unlockBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showUnlockBankCardsEditorDialog(); }
            });
            box.addView(unlockBtn);
        } else if (isProtected) {
            LinearLayout hdr = new LinearLayout(this);
            hdr.setOrientation(LinearLayout.HORIZONTAL);
            hdr.setGravity(Gravity.CENTER_VERTICAL);
            ImageView iv = M3Views.icon(this, R.drawable.ic_shield, theme.primary, 20);
            ((LinearLayout.LayoutParams) iv.getLayoutParams()).setMarginEnd(M3Views.dp(this, 10));
            hdr.addView(iv);
            TextView tv = new TextView(this);
            tv.setText(I18n.t("card_pin_protected_badge"));
            tv.setTextColor(theme.primary);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 14));
            tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            hdr.addView(tv);
            box.addView(hdr);

            LinearLayout btns = new LinearLayout(this);
            btns.setOrientation(LinearLayout.HORIZONTAL);
            btns.setPadding(0, M3Views.dp(this, 10), 0, 0);

            TextView changeBtn = M3Views.tonalButton(this, theme, I18n.t("card_pin_change"));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            clp.setMarginEnd(M3Views.dp(this, 8));
            changeBtn.setLayoutParams(clp);
            changeBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showSetBankCardsPinDialog(); }
            });
            btns.addView(changeBtn);

            TextView removeBtn = M3Views.dangerTonalButton(this, theme, I18n.t("card_pin_remove"));
            removeBtn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            removeBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    bankCardsProtected = false;
                    bankCardsPinHash = "";
                    bankCardsUnlockedInSession = true;
                    lockedBankCardsBackup.clear();
                    renderBankCardsPinBar();
                }
            });
            btns.addView(removeBtn);
            box.addView(btns);
        } else {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(M3Views.rippleBg(this, 0x00000000, M3Theme.withAlpha(theme.primary, 30), 12));
            ImageView iv = M3Views.icon(this, R.drawable.ic_lock, theme.onSurfaceVariant, 20);
            ((LinearLayout.LayoutParams) iv.getLayoutParams()).setMarginEnd(M3Views.dp(this, 10));
            row.addView(iv);
            TextView tv = new TextView(this);
            tv.setText(I18n.t("card_pin_protect_opt"));
            tv.setTextColor(theme.onSurface);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 14));
            tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(tv);
            ImageView chev = M3Views.icon(this, R.drawable.ic_chevron_right, theme.onSurfaceVariant, 20);
            row.addView(chev);
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showSetBankCardsPinDialog(); }
            });
            box.addView(row);
        }

        cardsPinBarHost.addView(box);
    }

    private void showSetBankCardsPinDialog() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(M3Views.roundedBg(this, theme.surfaceContainerHigh, 28));
        root.setPadding(M3Views.dp(this, 22), M3Views.dp(this, 20), M3Views.dp(this, 22), M3Views.dp(this, 16));

        TextView title = new TextView(this);
        title.setText(I18n.t("card_pin_set_title"));
        title.setTextColor(theme.onSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 19));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPadding(0, 0, 0, M3Views.dp(this, 12));
        root.addView(title);

        final EditText pin1 = M3Views.outlinedInput(this, theme, I18n.t("card_pin_enter_hint"));
        pin1.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        LinearLayout.LayoutParams p1lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p1lp.bottomMargin = M3Views.dp(this, 10);
        pin1.setLayoutParams(p1lp);
        root.addView(pin1);

        final EditText pin2 = M3Views.outlinedInput(this, theme, I18n.t("card_pin_confirm_hint"));
        pin2.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        root.addView(pin2);

        final AlertDialog dlg = M3Views.createM3Dialog(this, root, false);
        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.END);
        actions.setPadding(0, M3Views.dp(this, 14), 0, 0);

        TextView cancel = M3Views.tonalButton(this, theme, I18n.t("cancel"));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMarginEnd(M3Views.dp(this, 8));
        cancel.setLayoutParams(clp);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); }
        });
        actions.addView(cancel);

        TextView save = M3Views.filledButton(this, theme, I18n.t("save"));
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String a = pin1.getText().toString().trim();
                String b = pin2.getText().toString().trim();
                if (a.length() < 4) {
                    Toast.makeText(ContactEditorActivity.this, I18n.t("card_pin_too_short"), Toast.LENGTH_SHORT).show();
                    return;
                }
                if (!a.equals(b)) {
                    Toast.makeText(ContactEditorActivity.this, I18n.t("card_pin_mismatch"), Toast.LENGTH_SHORT).show();
                    return;
                }
                bankCardsProtected = true;
                bankCardsPinHash = CryptoBackup.sha256(a);
                bankCardsUnlockedInSession = true;
                dlg.dismiss();
                renderBankCardsPinBar();
                Toast.makeText(ContactEditorActivity.this, I18n.t("done"), Toast.LENGTH_SHORT).show();
            }
        });
        actions.addView(save);
        root.addView(actions);
        dlg.show();
    }

    private void showUnlockBankCardsEditorDialog() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(M3Views.roundedBg(this, theme.surfaceContainerHigh, 28));
        root.setPadding(M3Views.dp(this, 22), M3Views.dp(this, 20), M3Views.dp(this, 22), M3Views.dp(this, 16));

        TextView title = new TextView(this);
        title.setText(I18n.t("card_pin_set_title"));
        title.setTextColor(theme.onSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 19));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPadding(0, 0, 0, M3Views.dp(this, 12));
        root.addView(title);

        final EditText pinEt = M3Views.outlinedInput(this, theme, I18n.t("card_pin_enter_hint"));
        pinEt.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        root.addView(pinEt);

        final AlertDialog dlg = M3Views.createM3Dialog(this, root, false);
        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.END);
        actions.setPadding(0, M3Views.dp(this, 14), 0, 0);

        TextView cancel = M3Views.tonalButton(this, theme, I18n.t("cancel"));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMarginEnd(M3Views.dp(this, 8));
        cancel.setLayoutParams(clp);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); }
        });
        actions.addView(cancel);

        TextView ok = M3Views.filledButton(this, theme, I18n.t("unlock"));
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String entered = pinEt.getText().toString().trim();
                if (bankCardsPinHash.equals(CryptoBackup.sha256(entered))) {
                    bankCardsUnlockedInSession = true;
                    cardsContainer.removeAllViews();
                    for (Contact.TypedValue cd : lockedBankCardsBackup) {
                        addTypedTextRow(cardsContainer, "bankCards", cd.type, cd.val, "0000 0000 0000 0000");
                    }
                    dlg.dismiss();
                    renderBankCardsPinBar();
                } else {
                    Toast.makeText(ContactEditorActivity.this, I18n.t("card_pin_wrong"), Toast.LENGTH_SHORT).show();
                }
            }
        });
        actions.addView(ok);
        root.addView(actions);
        dlg.show();
    }

    private Bitmap centerCropScale(Bitmap src, int size) {
        int min = Math.max(1, Math.min(src.getWidth(), src.getHeight()));
        int x = Math.max(0, (src.getWidth() - min) / 2);
        int y = Math.max(0, (src.getHeight() - min) / 2);
        Bitmap cropped = Bitmap.createBitmap(src, x, y, min, min);
        Bitmap scaled = Bitmap.createScaledBitmap(cropped, size, size, true);
        if (cropped != src && cropped != scaled) cropped.recycle();
        return scaled;
    }
}
