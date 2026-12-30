package org.busya.contacts;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.busya.contacts.data.BirthdayReminderReceiver;
import org.busya.contacts.data.ContactRepository;
import org.busya.contacts.data.ReferenceData;
import org.busya.contacts.data.SystemContactsManager;
import org.busya.contacts.i18n.I18n;
import org.busya.contacts.model.Contact;
import org.busya.contacts.ui.M3Theme;
import org.busya.contacts.ui.M3Views;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class MainActivity extends Activity {
    private static final int REQ_QR_SCAN = 4001;
    private static final int REQ_SYSTEM_LOCK = 4002;

    private ContactRepository repo;
    private M3Theme theme;

    private String activeTab = "contacts"; // contacts | favorites | groups
    private String sourceFilter = "all";   // all | local | android | private | vip
    private String searchQuery = "";
    private boolean didAutoSyncThisSession = false;
    private boolean skipNextResumeBuild = false;

    private boolean selectionMode = false;
    private final Set<String> selectedIds = new HashSet<>();

    private AlertDialog activeDuplicateDialog = null;
    private AlertDialog activeImportAlert = null;

    private FrameLayout rootFrame;
    private LinearLayout mainColumn;
    private ScrollView mainScrollView;
    private LinearLayout listContainer;
    private LinearLayout permBannerContainer;
    private LinearLayout recentSearchesContainer;
    private LinearLayout actionRowContainer;
    private LinearLayout selectionBarContainer;
    private LinearLayout fastScrollerRail;
    private LinearLayout navBar;
    private EditText searchEt;

    private final Map<String, View> letterAnchorViews = new LinkedHashMap<>();
    private List<Contact> currentFilteredContacts = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        I18n.init(this);
        ReferenceData.init(this);
        repo = ContactRepository.get(this);

        if (savedInstanceState != null) {
            activeTab = savedInstanceState.getString("active_tab", "contacts");
            sourceFilter = savedInstanceState.getString("source_filter", "all");
            searchQuery = savedInstanceState.getString("search_query", "");
            didAutoSyncThisSession = savedInstanceState.getBoolean("did_auto_sync", false);
            selectionMode = savedInstanceState.getBoolean("selection_mode", false);
            ArrayList<String> savedSel = savedInstanceState.getStringArrayList("selected_ids");
            if (savedSel != null) selectedIds.addAll(savedSel);
        }

        if (repo.isBirthdayRemindersEnabled()) {
            BirthdayReminderReceiver.scheduleDailyCheck(this);
        }

        pruneStaleSelection();
        skipNextResumeBuild = true;
        buildUi();
        handleIncomingVcfIntent(getIntent());

        if (SystemContactsManager.hasReadPermission(this) && repo.isAutoSyncSystem() && !didAutoSyncThisSession) {
            didAutoSyncThisSession = true;
            runSystemSync(false);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("active_tab", activeTab);
        outState.putString("source_filter", sourceFilter);
        outState.putString("search_query", searchQuery);
        outState.putBoolean("did_auto_sync", didAutoSyncThisSession);
        outState.putBoolean("selection_mode", selectionMode);
        outState.putStringArrayList("selected_ids", new ArrayList<>(selectedIds));
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingVcfIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        I18n.init(this);
        repo.purgeExpiredTrash();
        pruneStaleSelection();
        if (skipNextResumeBuild) {
            skipNextResumeBuild = false;
        } else {
            buildUi();
        }
        if (repo.isSuggestMergeDuplicates()) {
            checkDuplicatesQuietly();
        }
    }

    private void pruneStaleSelection() {
        if (selectedIds.isEmpty()) {
            if (selectionMode) selectionMode = false;
            return;
        }
        boolean allowPrivate = repo.isPrivateVaultAccessible();
        Iterator<String> it = selectedIds.iterator();
        while (it.hasNext()) {
            String id = it.next();
            Contact c = repo.findActiveById(id);
            if (c == null || (c.isPrivate && !allowPrivate)) {
                it.remove();
            }
        }
        if (selectedIds.isEmpty()) {
            selectionMode = false;
        }
        if (!allowPrivate && "private".equals(sourceFilter)) {
            sourceFilter = "all";
        }
    }

    @Override
    public void onBackPressed() {
        if (selectionMode) {
            exitSelectionMode();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_QR_SCAN && resultCode == RESULT_OK && data != null) {
            String contents = data.getStringExtra("SCAN_RESULT");
            if (contents != null && !contents.trim().isEmpty()) {
                int count = repo.importFromVcfString(contents);
                buildUi();
                activeImportAlert = M3Views.showAlert(this, theme, I18n.t("scan_qr"), I18n.t("imported_ok") + ": " + count);
            }
        } else if (requestCode == REQ_SYSTEM_LOCK && resultCode == RESULT_OK) {
            repo.setPrivateVaultUnlocked(true);
            // onResume() will rebuild UI cleanly
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == SystemContactsManager.REQ_CONTACTS_PERMISSIONS) {
            boolean granted = false;
            for (int r : grantResults) {
                if (r == PackageManager.PERMISSION_GRANTED) {
                    granted = true;
                    break;
                }
            }
            if (granted) {
                didAutoSyncThisSession = true;
                runSystemSync(true);
            } else {
                renderPermBanner();
                Toast.makeText(this, I18n.t("perm_denied"), Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void handleIncomingVcfIntent(final Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        Uri uri = null;
        String inlineVcf = null;

        if (Intent.ACTION_VIEW.equals(action)) {
            Uri dataUri = intent.getData();
            String type = intent.getType();
            if (dataUri != null && ((type != null && type.toLowerCase(Locale.ROOT).contains("vcard"))
                    || dataUri.toString().toLowerCase(Locale.ROOT).endsWith(".vcf"))) {
                uri = dataUri;
            }
        } else if (Intent.ACTION_SEND.equals(action)) {
            Uri streamUri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (streamUri != null) {
                uri = streamUri;
            } else {
                String txt = intent.getStringExtra(Intent.EXTRA_TEXT);
                if (txt != null && txt.toUpperCase(Locale.ROOT).contains("BEGIN:VCARD")) {
                    inlineVcf = txt;
                }
            }
        }

        if (uri == null && inlineVcf == null) return;

        intent.setAction(null);
        intent.setData(null);
        intent.removeExtra(Intent.EXTRA_STREAM);
        intent.removeExtra(Intent.EXTRA_TEXT);

        final Uri finalUri = uri;
        final String finalInline = inlineVcf;
        final AlertDialog progress = M3Views.showProgressDialog(this, theme, I18n.t("import_vcf"));
        new Thread(new Runnable() {
            @Override
            public void run() {
                int importedCount = 0;
                Exception err = null;
                try {
                    String rawVcf = finalInline;
                    if (finalUri != null) {
                        InputStream is = getContentResolver().openInputStream(finalUri);
                        if (is != null) {
                            try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                                StringBuilder sb = new StringBuilder();
                                String line;
                                while ((line = br.readLine()) != null) sb.append(line).append("\n");
                                rawVcf = sb.toString();
                            }
                        }
                    }
                    if (rawVcf != null && !rawVcf.trim().isEmpty()) {
                        importedCount = repo.importFromVcfString(rawVcf);
                    }
                } catch (Exception e) {
                    err = e;
                }
                final int finalCount = importedCount;
                final Exception finalErr = err;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            if (progress.isShowing()) progress.dismiss();
                        } catch (Exception ignored) {}
                        if (isFinishing() || isDestroyed()) return;
                        buildUi();
                        if (finalErr != null) {
                            activeImportAlert = M3Views.showAlert(MainActivity.this, theme, I18n.t("import_vcf"),
                                    finalErr.getMessage() != null ? finalErr.getMessage() : "Error");
                        } else {
                            activeImportAlert = M3Views.showAlert(MainActivity.this, theme, I18n.t("import_vcf"),
                                    I18n.t("imported_ok") + ": " + finalCount);
                        }
                    }
                });
            }
        }).start();
    }

    private void launchEditorForNewContact(boolean meCard) {
        if (!meCard && org.busya.contacts.data.ParentalControlManager.isEnabled(this)
                && org.busya.contacts.data.ParentalControlManager.isRestrictAddContacts(this)) {
            M3Views.showAlert(this, theme, I18n.t("pc_title"), I18n.t("pc_add_blocked_msg"));
            return;
        }
        Intent i = new Intent(MainActivity.this, ContactEditorActivity.class);
        if (meCard) i.putExtra("is_me_card", true);
        i.putExtra("internal_token", repo.getInternalNavToken());
        startActivity(i);
    }

    private void buildUi() {
        theme = M3Theme.of(this);
        I18n.applyLayoutDirection(this);

        if (!repo.isTabVisible(activeTab)) {
            if (repo.isTabVisible("contacts")) activeTab = "contacts";
            else if (repo.isTabVisible("favorites")) activeTab = "favorites";
            else activeTab = "groups";
        }

        rootFrame = new FrameLayout(this);
        M3Theme.applyWindowChrome(this, theme, rootFrame);

        mainColumn = new LinearLayout(this);
        mainColumn.setOrientation(LinearLayout.VERTICAL);
        rootFrame.addView(mainColumn, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 1. M3 Search Bar + Quick Tools Header
        LinearLayout topWrap = new LinearLayout(this);
        topWrap.setOrientation(LinearLayout.VERTICAL);
        topWrap.setPadding(M3Views.dp(this, 16), M3Views.dp(this, 10), M3Views.dp(this, 16), M3Views.dp(this, 6));

        LinearLayout searchBar = new LinearLayout(this);
        searchBar.setOrientation(LinearLayout.HORIZONTAL);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        searchBar.setBackground(M3Views.roundedBg(this, theme.surfaceContainerHigh, 28));
        searchBar.setPaddingRelative(M3Views.dp(this, 14), M3Views.dp(this, 4), M3Views.dp(this, 4), M3Views.dp(this, 4));
        searchBar.setMinimumHeight(M3Views.dp(this, 52));

        ImageView searchIcon = M3Views.icon(this, R.drawable.ic_search, theme.onSurfaceVariant, 20);
        ((LinearLayout.LayoutParams) searchIcon.getLayoutParams()).setMarginEnd(M3Views.dp(this, 10));
        searchBar.addView(searchIcon);

        searchEt = new EditText(this);
        searchEt.setHint(I18n.t("search_contacts"));
        searchEt.setHintTextColor(theme.onSurfaceVariant);
        searchEt.setTextColor(theme.onSurface);
        searchEt.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 15.5f));
        searchEt.setBackground(null);
        searchEt.setSingleLine(true);
        searchEt.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchEt.setText(searchQuery);
        searchEt.setSelection(searchQuery.length());
        searchEt.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        searchEt.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                repo.addRecentSearch(searchQuery);
                renderRecentSearches();
                return false;
            }
        });
        searchEt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s.toString();
                renderRecentSearches();
                renderContent();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        searchBar.addView(searchEt);

        // QR Scan / Import button
        ImageView qrScanBtn = M3Views.iconButton(this, R.drawable.ic_qr_code, theme.onSurfaceVariant,
                M3Theme.withAlpha(theme.primary, 35), 20, 38);
        qrScanBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openQrScanOrPasteDialog(); }
        });
        searchBar.addView(qrScanBtn);

        // Birthdays & Dates Hub button
        ImageView eventsBtn = M3Views.iconButton(this, R.drawable.ic_cake, theme.onSurfaceVariant,
                M3Theme.withAlpha(theme.primary, 35), 20, 38);
        eventsBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, EventsHubActivity.class));
            }
        });
        searchBar.addView(eventsBtn);

        // Trash Bin button
        ImageView trashBtn = M3Views.iconButton(this, R.drawable.ic_restore, theme.onSurfaceVariant,
                M3Theme.withAlpha(theme.primary, 35), 20, 38);
        trashBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, TrashActivity.class));
            }
        });
        searchBar.addView(trashBtn);

        // Private Vault Toggle button (if vault protected)
        if (repo.isVaultProtected()) {
            boolean unlocked = repo.isPrivateVaultAccessible();
            ImageView vaultBtn = M3Views.iconButton(this,
                    unlocked ? R.drawable.ic_visibility : R.drawable.ic_visibility_off,
                    unlocked ? theme.primary : theme.onSurfaceVariant,
                    M3Theme.withAlpha(theme.primary, 35), 20, 38);
            vaultBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { togglePrivateVault(); }
            });
            searchBar.addView(vaultBtn);
        }

        // Settings button
        ImageView settingsBtn = M3Views.iconButton(this, R.drawable.ic_settings, theme.onSurfaceVariant,
                M3Theme.withAlpha(theme.primary, 40), 21, 38);
        settingsBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, SettingsActivity.class));
            }
        });
        searchBar.addView(settingsBtn);

        topWrap.addView(searchBar);

        // Recent searches chips container
        recentSearchesContainer = new LinearLayout(this);
        recentSearchesContainer.setOrientation(LinearLayout.VERTICAL);
        topWrap.addView(recentSearchesContainer);

        // Contextual Multi-select Bar
        selectionBarContainer = new LinearLayout(this);
        selectionBarContainer.setOrientation(LinearLayout.HORIZONTAL);
        selectionBarContainer.setGravity(Gravity.CENTER_VERTICAL);
        selectionBarContainer.setVisibility(selectionMode ? View.VISIBLE : View.GONE);
        topWrap.addView(selectionBarContainer);

        // Horizontal Scrollable Filter & Sort Chips Row
        HorizontalScrollView filterHScroll = new HorizontalScrollView(this);
        filterHScroll.setHorizontalScrollBarEnabled(false);
        actionRowContainer = new LinearLayout(this);
        actionRowContainer.setOrientation(LinearLayout.HORIZONTAL);
        actionRowContainer.setGravity(Gravity.CENTER_VERTICAL);
        actionRowContainer.setPadding(0, M3Views.dp(this, 8), 0, M3Views.dp(this, 2));
        filterHScroll.addView(actionRowContainer);
        topWrap.addView(filterHScroll);

        mainColumn.addView(topWrap);

        // 2. Scrollable Body + Vertical Fast Scroller Overlay
        FrameLayout bodyFrame = new FrameLayout(this);
        bodyFrame.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        mainScrollView = new ScrollView(this);
        mainScrollView.setFillViewport(true);

        LinearLayout scrollInner = new LinearLayout(this);
        scrollInner.setOrientation(LinearLayout.VERTICAL);
        // Use setPaddingRelative so 26dp trailing clearance aligns with Gravity.END fastScrollerRail in both LTR and RTL!
        scrollInner.setPaddingRelative(M3Views.dp(this, 16), M3Views.dp(this, 4), M3Views.dp(this, 26), M3Views.dp(this, 96));

        permBannerContainer = new LinearLayout(this);
        permBannerContainer.setOrientation(LinearLayout.VERTICAL);
        scrollInner.addView(permBannerContainer);

        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        scrollInner.addView(listContainer);

        scrollInner.addView(M3Views.buildLegalFooter(this, theme));
        mainScrollView.addView(scrollInner);
        bodyFrame.addView(mainScrollView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Alphabet Fast Scroller Rail on trailing edge
        fastScrollerRail = new LinearLayout(this);
        fastScrollerRail.setOrientation(LinearLayout.VERTICAL);
        fastScrollerRail.setGravity(Gravity.CENTER);
        fastScrollerRail.setPadding(M3Views.dp(this, 3), M3Views.dp(this, 6), M3Views.dp(this, 3), M3Views.dp(this, 6));
        fastScrollerRail.setBackground(M3Views.roundedBg(this, M3Theme.withAlpha(theme.surfaceContainerHigh, 200), 12));
        FrameLayout.LayoutParams fsLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fsLp.gravity = Gravity.CENTER_VERTICAL | Gravity.END;
        fsLp.setMarginEnd(M3Views.dp(this, 3));
        bodyFrame.addView(fastScrollerRail, fsLp);

        mainColumn.addView(bodyFrame);

        // 3. M3 Bottom Navigation Bar
        navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setBackgroundColor(theme.surfaceContainer);
        navBar.setPadding(M3Views.dp(this, 8), M3Views.dp(this, 8), M3Views.dp(this, 8), M3Views.dp(this, 8));
        navBar.setElevation(M3Views.dp(this, 4));
        mainColumn.addView(navBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 4. M3 Floating Action Buttons (Blue Dialpad + Add)
        LinearLayout fabRow = new LinearLayout(this);
        fabRow.setOrientation(LinearLayout.HORIZONTAL);
        fabRow.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout dialFab = new FrameLayout(this);
        dialFab.setBackground(M3Views.rippleBg(this, 0xFF1976D2, 0x55FFFFFF, 16));
        dialFab.setElevation(M3Views.dp(this, 6));
        dialFab.setClickable(true);
        dialFab.setFocusable(true);
        ImageView dialIcon = M3Views.icon(this, R.drawable.ic_dialpad, 0xFFFFFFFF, 26);
        FrameLayout.LayoutParams diLp = new FrameLayout.LayoutParams(M3Views.dp(this, 26), M3Views.dp(this, 26));
        diLp.gravity = Gravity.CENTER;
        dialFab.addView(dialIcon, diLp);
        dialFab.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, DialpadActivity.class));
            }
        });
        LinearLayout.LayoutParams dialLp = new LinearLayout.LayoutParams(
                M3Views.dp(this, 56), M3Views.dp(this, 56));
        dialLp.setMarginEnd(M3Views.dp(this, 12));
        fabRow.addView(dialFab, dialLp);

        FrameLayout fabBox = new FrameLayout(this);
        fabBox.setBackground(M3Views.rippleBg(this, theme.primaryContainer,
                M3Theme.withAlpha(theme.onPrimaryContainer, 45), 16));
        fabBox.setElevation(M3Views.dp(this, 6));
        fabBox.setClickable(true);
        fabBox.setFocusable(true);
        ImageView fabIcon = M3Views.icon(this, R.drawable.ic_add, theme.onPrimaryContainer, 26);
        FrameLayout.LayoutParams fiLp = new FrameLayout.LayoutParams(M3Views.dp(this, 26), M3Views.dp(this, 26));
        fiLp.gravity = Gravity.CENTER;
        fabBox.addView(fabIcon, fiLp);
        fabBox.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if ("groups".equals(activeTab)) {
                    promptCreateGroup();
                } else {
                    launchEditorForNewContact(false);
                }
            }
        });
        fabRow.addView(fabBox, new LinearLayout.LayoutParams(
                M3Views.dp(this, 56), M3Views.dp(this, 56)));

        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fabLp.gravity = Gravity.BOTTOM | Gravity.END;
        fabLp.setMarginEnd(M3Views.dp(this, 24));
        fabLp.bottomMargin = M3Views.dp(this, 84);
        rootFrame.addView(fabRow, fabLp);

        setContentView(rootFrame);

        renderNavBar();
        renderPermBanner();
        renderRecentSearches();
        renderSelectionBar();
        renderActionRow();
        renderContent();
    }

    private void renderRecentSearches() {
        recentSearchesContainer.removeAllViews();
        if (!searchQuery.trim().isEmpty()) return;
        List<String> recent = repo.getRecentSearches();
        if (recent.isEmpty()) return;

        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, M3Views.dp(this, 6), 0, 0);

        for (final String q : recent) {
            LinearLayout ch = M3Views.iconChip(this, theme, R.drawable.ic_history, q, false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(M3Views.dp(this, 6));
            ch.setLayoutParams(lp);
            ch.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    searchEt.setText(q);
                    searchEt.setSelection(q.length());
                }
            });
            row.addView(ch);
        }

        TextView clearBtn = M3Views.chip(this, theme, I18n.t("clear"), false);
        clearBtn.setTextColor(theme.error);
        clearBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                repo.clearRecentSearches();
                renderRecentSearches();
            }
        });
        row.addView(clearBtn);
        hsv.addView(row);
        recentSearchesContainer.addView(hsv);
    }

    private void renderSelectionBar() {
        selectionBarContainer.removeAllViews();
        if (!selectionMode) {
            selectionBarContainer.setVisibility(View.GONE);
            return;
        }
        selectionBarContainer.setVisibility(View.VISIBLE);
        selectionBarContainer.setBackground(M3Views.roundedBg(this, theme.secondaryContainer, 16));
        selectionBarContainer.setPadding(M3Views.dp(this, 8), M3Views.dp(this, 6), M3Views.dp(this, 8), M3Views.dp(this, 6));
        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sblp.topMargin = M3Views.dp(this, 8);
        selectionBarContainer.setLayoutParams(sblp);

        ImageView closeIv = M3Views.iconButton(this, R.drawable.ic_close, theme.onSecondaryContainer,
                M3Theme.withAlpha(theme.onSecondaryContainer, 35), 20, 36);
        closeIv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { exitSelectionMode(); }
        });
        selectionBarContainer.addView(closeIv);

        TextView countTv = new TextView(this);
        countTv.setText(I18n.t("selected_count") + ": " + selectedIds.size());
        countTv.setTextColor(theme.onSecondaryContainer);
        countTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 14));
        countTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        countTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        countTv.setPaddingRelative(M3Views.dp(this, 6), 0, 0, 0);
        selectionBarContainer.addView(countTv);

        // Select All
        ImageView allBtn = M3Views.iconButton(this, R.drawable.ic_checklist, theme.onSecondaryContainer,
                M3Theme.withAlpha(theme.onSecondaryContainer, 35), 20, 36);
        allBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                for (Contact c : currentFilteredContacts) selectedIds.add(c.id);
                renderSelectionBar();
                renderContent();
            }
        });
        selectionBarContainer.addView(allBtn);

        // Add to Group
        ImageView grpBtn = M3Views.iconButton(this, R.drawable.ic_group, theme.onSecondaryContainer,
                M3Theme.withAlpha(theme.onSecondaryContainer, 35), 20, 36);
        grpBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { batchAddToGroup(); }
        });
        selectionBarContainer.addView(grpBtn);

        // Toggle Favorite
        boolean allFav = !selectedIds.isEmpty();
        for (String id : selectedIds) {
            Contact c = repo.findActiveById(id);
            if (c != null && !c.favorite) {
                allFav = false;
                break;
            }
        }
        final boolean targetFavState = !allFav;
        ImageView favBtn = M3Views.iconButton(this,
                allFav ? R.drawable.ic_star_outline : R.drawable.ic_star,
                theme.starColor,
                M3Theme.withAlpha(theme.starColor, 35), 20, 36);
        favBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final boolean syncSys = repo.isAutoSyncSystem() && SystemContactsManager.hasWritePermission(MainActivity.this);
                final List<Long> sysIds = new ArrayList<>();
                List<Contact> batch = new ArrayList<>();
                for (String id : selectedIds) {
                    Contact c = repo.findActiveById(id);
                    if (c != null) {
                        c.favorite = targetFavState;
                        if (syncSys && c.systemContactId > 0 && !c.isPrivate) {
                            sysIds.add(c.systemContactId);
                        } else if (!c.isPrivate) {
                            c.systemDirty = true;
                        }
                        batch.add(c);
                    }
                }
                repo.upsertContactsBatch(batch);
                if (!sysIds.isEmpty()) {
                    final Context appCtx = getApplicationContext();
                    new Thread(new Runnable() {
                        @Override
                        public void run() {
                            for (Long sid : sysIds) {
                                SystemContactsManager.updateStarred(appCtx, sid, targetFavState);
                            }
                        }
                    }).start();
                }
                exitSelectionMode();
            }
        });
        selectionBarContainer.addView(favBtn);

        // Share VCF
        ImageView shBtn = M3Views.iconButton(this, R.drawable.ic_share, theme.onSecondaryContainer,
                M3Theme.withAlpha(theme.onSecondaryContainer, 35), 20, 36);
        shBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                List<Contact> list = new ArrayList<>();
                for (String id : selectedIds) {
                    Contact c = repo.findActiveById(id);
                    if (c != null) list.add(c);
                }
                if (!list.isEmpty()) M3Views.shareContactsVcf(MainActivity.this, list, repo);
            }
        });
        selectionBarContainer.addView(shBtn);

        // Move selected to Trash
        ImageView delBtn = M3Views.iconButton(this, R.drawable.ic_delete, theme.error,
                M3Theme.withAlpha(theme.error, 35), 20, 36);
        delBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                M3Views.showConfirm(MainActivity.this, theme, I18n.t("move_to_trash"),
                        I18n.t("selected_count") + ": " + selectedIds.size() + "?", new Runnable() {
                            @Override public void run() {
                                int blocked = 0;
                                for (String id : new ArrayList<>(selectedIds)) {
                                    if (org.busya.contacts.data.ParentalControlManager.isDeleteProtected(MainActivity.this, id)) {
                                        blocked++;
                                    } else {
                                        repo.moveToTrash(id);
                                    }
                                }
                                if (blocked > 0) {
                                    Toast.makeText(MainActivity.this, I18n.t("pc_delete_blocked_msg"), Toast.LENGTH_LONG).show();
                                }
                                exitSelectionMode();
                            }
                        });
            }
        });
        selectionBarContainer.addView(delBtn);
    }

    private void exitSelectionMode() {
        selectionMode = false;
        selectedIds.clear();
        renderSelectionBar();
        renderContent();
    }

    private void batchAddToGroup() {
        final List<String> grps = repo.getGroups();
        if (grps.isEmpty()) {
            promptCreateGroup();
            return;
        }
        M3Views.showSearchIndexPickerDialog(this, theme, I18n.t("add_to_group"), grps, new M3Views.OnIndexSelected() {
            @Override public void onSelected(int idx, String g) {
                List<Contact> batch = new ArrayList<>();
                for (String id : selectedIds) {
                    Contact c = repo.findActiveById(id);
                    if (c != null && !c.groups.contains(g)) {
                        c.groups.add(g);
                        batch.add(c);
                    }
                }
                repo.upsertContactsBatch(batch);
                exitSelectionMode();
            }
        });
    }

    private void renderNavBar() {
        navBar.removeAllViews();
        int visibleCount = 0;
        if (repo.isTabVisible("contacts")) {
            navBar.addView(buildNavItem("contacts", R.drawable.ic_person, I18n.t("contacts")));
            visibleCount++;
        }
        if (repo.isTabVisible("favorites")) {
            navBar.addView(buildNavItem("favorites", R.drawable.ic_star, I18n.t("favorites")));
            visibleCount++;
        }
        if (repo.isTabVisible("groups")) {
            navBar.addView(buildNavItem("groups", R.drawable.ic_group, I18n.t("groups")));
            visibleCount++;
        }
        navBar.setVisibility(visibleCount > 1 ? View.VISIBLE : View.GONE);
    }

    private View buildNavItem(final String tabKey, int iconRes, String label) {
        boolean active = tabKey.equals(activeTab);
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER_HORIZONTAL);
        item.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        item.setPadding(0, M3Views.dp(this, 4), 0, M3Views.dp(this, 4));
        item.setBackground(M3Views.rippleBg(this, 0x00000000, M3Theme.withAlpha(theme.primary, 28), 12));

        FrameLayout pill = new FrameLayout(this);
        pill.setBackground(active
                ? M3Views.roundedBg(this, theme.secondaryContainer, 16)
                : M3Views.roundedBg(this, 0x00000000, 16));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                M3Views.dp(this, 64), M3Views.dp(this, 32));
        plp.gravity = Gravity.CENTER_HORIZONTAL;
        pill.setLayoutParams(plp);

        ImageView iv = M3Views.icon(this, iconRes, active ? theme.onSecondaryContainer : theme.onSurfaceVariant, 22);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(M3Views.dp(this, 22), M3Views.dp(this, 22));
        ilp.gravity = Gravity.CENTER;
        pill.addView(iv, ilp);
        item.addView(pill);

        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 12));
        tv.setTextColor(active ? theme.onSurface : theme.onSurfaceVariant);
        tv.setTypeface(Typeface.create("sans-serif-medium", active ? Typeface.BOLD : Typeface.NORMAL));
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(0, M3Views.dp(this, 4), 0, 0);
        tv.setSingleLine(true);
        item.addView(tv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        item.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!activeTab.equals(tabKey)) {
                    activeTab = tabKey;
                    selectionMode = false;
                    selectedIds.clear();
                    renderNavBar();
                    renderSelectionBar();
                    renderActionRow();
                    renderContent();
                }
            }
        });
        return item;
    }

    private void renderPermBanner() {
        permBannerContainer.removeAllViews();
        if (SystemContactsManager.hasAllContactsPermissions(this)) return;

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(M3Views.roundedBg(this, theme.primaryContainer, 20));
        card.setPadding(M3Views.dp(this, 16), M3Views.dp(this, 14), M3Views.dp(this, 16), M3Views.dp(this, 14));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = M3Views.dp(this, 12);
        card.setLayoutParams(clp);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        ImageView lockIv = M3Views.icon(this, R.drawable.ic_lock, theme.onPrimaryContainer, 20);
        ((LinearLayout.LayoutParams) lockIv.getLayoutParams()).setMarginEnd(M3Views.dp(this, 8));
        titleRow.addView(lockIv);

        TextView title = new TextView(this);
        title.setText(I18n.t("perm_banner_title"));
        title.setTextColor(theme.onPrimaryContainer);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 15));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        titleRow.addView(title);
        card.addView(titleRow);

        TextView desc = new TextView(this);
        desc.setText(I18n.t("perm_banner_desc"));
        desc.setTextColor(theme.onPrimaryContainer);
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 13));
        desc.setPadding(0, M3Views.dp(this, 6), 0, M3Views.dp(this, 10));
        card.addView(desc);

        TextView grantBtn = M3Views.filledButton(this, theme, I18n.t("grant_permission"));
        grantBtn.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        grantBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                SystemContactsManager.requestContactsPermissions(MainActivity.this);
            }
        });
        card.addView(grantBtn);
        permBannerContainer.addView(card);
    }

    private void renderActionRow() {
        actionRowContainer.removeAllViews();

        if ("groups".equals(activeTab)) {
            LinearLayout addG = M3Views.iconChip(this, theme, R.drawable.ic_add, I18n.t("create_group"), true);
            addMarginEnd(addG, 8);
            addG.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { promptCreateGroup(); }
            });
            actionRowContainer.addView(addG);

            if (!repo.getGroups().isEmpty()) {
                LinearLayout delAll = M3Views.iconChip(this, theme, R.drawable.ic_delete, I18n.t("delete_all_groups"), false);
                delAll.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        M3Views.showConfirm(MainActivity.this, theme, I18n.t("confirm"),
                                I18n.t("delete_all_groups") + "?", new Runnable() {
                                    @Override public void run() {
                                        repo.deleteAllGroups();
                                        renderActionRow();
                                        renderContent();
                                    }
                                });
                    }
                });
                actionRowContainer.addView(delAll);
            }
            return;
        }

        // Sort chip
        LinearLayout sortChip = M3Views.iconChip(this, theme, R.drawable.ic_sort, sortLabel(repo.getSortOrder()), true);
        addMarginEnd(sortChip, 8);
        sortChip.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showSortPicker(); }
        });
        actionRowContainer.addView(sortChip);

        // Source / Category Filter Chips with total count
        int totalCount = repo.getContacts().size();
        addFilterChip("all", I18n.t("filter_all") + " (" + totalCount + ")");
        addFilterChip("local", I18n.t("filter_local"));
        addFilterChip("android", I18n.t("filter_android"));
        if (repo.isPrivateVaultAccessible()) {
            addFilterChip("private", I18n.t("filter_private"));
        }
        addFilterChip("vip", I18n.t("filter_vip"));

        if ("favorites".equals(activeTab)) {
            LinearLayout clearFav = M3Views.iconChip(this, theme, R.drawable.ic_delete, I18n.t("clear_favorites"), false);
            clearFav.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    M3Views.showConfirm(MainActivity.this, theme, I18n.t("confirm"),
                            I18n.t("clear_favorites") + "?", new Runnable() {
                                @Override public void run() {
                                    repo.clearAllFavorites();
                                    renderContent();
                                }
                            });
                }
            });
            actionRowContainer.addView(clearFav);
        } else if (SystemContactsManager.hasReadPermission(this)) {
            LinearLayout syncChip = M3Views.iconChip(this, theme, R.drawable.ic_sync, I18n.t("sync_now"), false);
            syncChip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { runSystemSync(true); }
            });
            actionRowContainer.addView(syncChip);
        }
    }

    private void addFilterChip(final String key, String label) {
        TextView ch = M3Views.chip(this, theme, label, key.equals(sourceFilter));
        addMarginEnd(ch, 8);
        ch.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                sourceFilter = key;
                renderActionRow();
                renderContent();
            }
        });
        actionRowContainer.addView(ch);
    }

    private void addMarginEnd(View v, int dpVal) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(M3Views.dp(this, dpVal));
        v.setLayoutParams(lp);
    }

    private void renderContent() {
        listContainer.removeAllViews();
        letterAnchorViews.clear();
        fastScrollerRail.removeAllViews();
        fastScrollerRail.setVisibility(View.GONE);

        String q = searchQuery.trim().toLowerCase();

        if ("groups".equals(activeTab)) {
            renderGroupsList(q);
            return;
        }

        // Pinned "My Profile" (Me Card) at top of Contacts tab when not searching
        if ("contacts".equals(activeTab) && q.isEmpty() && !selectionMode) {
            listContainer.addView(buildMeProfileCard());
        }

        List<Contact> all = repo.getContacts();
        List<Contact> filtered = new ArrayList<>();
        for (Contact c : all) {
            if (repo.isOnlyWithPhones() && c.phones.isEmpty()) continue;
            if ("favorites".equals(activeTab) && !c.favorite) continue;
            if ("local".equals(sourceFilter) && (c.systemContactId > 0 || c.isPrivate)) continue;
            if ("android".equals(sourceFilter) && c.systemContactId <= 0) continue;
            if ("private".equals(sourceFilter) && !c.isPrivate) continue;
            if ("vip".equals(sourceFilter) && c.importance < 8) continue;
            if (!q.isEmpty() && !matchesQuery(c, q)) continue;
            filtered.add(c);
        }
        repo.sortContacts(filtered);
        currentFilteredContacts = filtered;

        if (filtered.isEmpty()) {
            renderEmptyState(
                    "favorites".equals(activeTab) ? I18n.t("no_favorites") : I18n.t("no_contacts"),
                    I18n.t("add_contact"),
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            launchEditorForNewContact(false);
                        }
                    }
            );
            return;
        }

        boolean showAlphaSections = !"importance".equals(repo.getSortOrder());
        if (!showAlphaSections) {
            LinearLayout card = M3Views.card(this, theme);
            for (int i = 0; i < filtered.size(); i++) {
                card.addView(buildContactRow(filtered.get(i)));
                if (i < filtered.size() - 1) card.addView(M3Views.divider(this, theme));
            }
            listContainer.addView(card);
            return;
        }

        // Group by initial section letter + build Alphabet Fast Scroller
        String curLetter = null;
        LinearLayout curCard = null;
        for (int i = 0; i < filtered.size(); i++) {
            Contact c = filtered.get(i);
            String letter = repo.getSectionLetter(c);
            if (!letter.equals(curLetter)) {
                curLetter = letter;
                TextView header = M3Views.sectionTitle(this, theme, letter);
                header.setPadding(M3Views.dp(this, 10), M3Views.dp(this, 10), M3Views.dp(this, 10), M3Views.dp(this, 4));
                listContainer.addView(header);
                letterAnchorViews.put(letter, header);
                curCard = M3Views.card(this, theme);
                listContainer.addView(curCard);
            } else if (curCard != null) {
                curCard.addView(M3Views.divider(this, theme));
            }
            if (curCard != null) curCard.addView(buildContactRow(c));
        }

        buildFastScrollerRail();
    }

    private View buildMeProfileCard() {
        final Contact me = repo.getMeContact();
        LinearLayout card = M3Views.card(this, theme);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPaddingRelative(M3Views.dp(this, 16), M3Views.dp(this, 12), M3Views.dp(this, 10), M3Views.dp(this, 12));
        card.setBackground(M3Views.rippleBg(this, theme.surfaceContainerHigh, M3Theme.withAlpha(theme.primary, 30), 20));

        if (me != null) {
            View av = M3Views.avatarView(this, theme, me, repo, 46);
            ((LinearLayout.LayoutParams) av.getLayoutParams()).setMarginEnd(M3Views.dp(this, 14));
            card.addView(av);
        } else {
            FrameLayout badgeBox = new FrameLayout(this);
            badgeBox.setBackground(M3Views.roundedBg(this, theme.primaryContainer, 23));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(M3Views.dp(this, 46), M3Views.dp(this, 46));
            blp.setMarginEnd(M3Views.dp(this, 14));
            badgeBox.setLayoutParams(blp);
            ImageView bIv = M3Views.icon(this, R.drawable.ic_badge, theme.onPrimaryContainer, 24);
            FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(M3Views.dp(this, 24), M3Views.dp(this, 24));
            ilp.gravity = Gravity.CENTER;
            badgeBox.addView(bIv, ilp);
            card.addView(badgeBox);
        }

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(this);
        title.setText(me != null ? repo.getFullName(me, true) : I18n.t("my_profile"));
        title.setTextColor(theme.onSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 16));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        col.addView(title);

        TextView sub = new TextView(this);
        sub.setText(me != null ? I18n.t("my_profile") : I18n.t("setup_my_profile"));
        sub.setTextColor(theme.primary);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 12.5f));
        col.addView(sub);
        card.addView(col);

        if (me != null) {
            ImageView qrBtn = M3Views.iconButton(this, R.drawable.ic_qr_code, theme.primary,
                    M3Theme.withAlpha(theme.primary, 35), 20, 40);
            qrBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    M3Views.showQrDialog(MainActivity.this, theme, me, repo);
                }
            });
            card.addView(qrBtn);

            ImageView shBtn = M3Views.iconButton(this, R.drawable.ic_share, theme.primary,
                    M3Theme.withAlpha(theme.primary, 35), 20, 40);
            shBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    M3Views.showShareDialog(MainActivity.this, theme, me, repo);
                }
            });
            card.addView(shBtn);
        } else {
            ImageView chev = M3Views.icon(this, R.drawable.ic_chevron_right, theme.onSurfaceVariant, 20);
            if (I18n.isRtl()) chev.setScaleX(-1f);
            card.addView(chev);
        }

        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (me != null) {
                    Intent i = new Intent(MainActivity.this, ContactDetailActivity.class);
                    i.putExtra("contact_id", me.id);
                    startActivity(i);
                } else {
                    launchEditorForNewContact(true);
                }
            }
        });
        return card;
    }

    private void buildFastScrollerRail() {
        if (letterAnchorViews.size() < 2) return;
        fastScrollerRail.setVisibility(View.VISIBLE);
        final List<String> allLetters = new ArrayList<>(letterAnchorViews.keySet());
        final List<String> letters = new ArrayList<>();
        if (allLetters.size() <= 34) {
            letters.addAll(allLetters);
        } else {
            for (int i = 0; i < 34; i++) {
                int idx = Math.min(allLetters.size() - 1, Math.round(i * (allLetters.size() - 1) / 33f));
                String candidate = allLetters.get(idx);
                if (letters.isEmpty() || !letters.get(letters.size() - 1).equals(candidate)) {
                    letters.add(candidate);
                }
            }
        }

        float fontDp = letters.size() > 26 ? 9.0f : (letters.size() > 18 ? 9.8f : 10.5f);
        int vPad = letters.size() > 22 ? 0 : M3Views.dp(this, 1);

        for (final String l : letters) {
            TextView tv = new TextView(this);
            tv.setText(l);
            tv.setTextColor(theme.primary);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, fontDp);
            tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(M3Views.dp(this, 4), vPad, M3Views.dp(this, 4), vPad);
            fastScrollerRail.addView(tv);
        }
        fastScrollerRail.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (event.getAction() == MotionEvent.ACTION_DOWN || event.getAction() == MotionEvent.ACTION_MOVE) {
                    int h = v.getHeight();
                    if (h > 0 && !allLetters.isEmpty()) {
                        int idx = Math.max(0, Math.min(allLetters.size() - 1,
                                (int) ((event.getY() / h) * allLetters.size())));
                        View target = letterAnchorViews.get(allLetters.get(idx));
                        if (target != null) {
                            int y = listContainer.getTop() + target.getTop();
                            mainScrollView.smoothScrollTo(0, Math.max(0, y));
                        }
                    }
                    return true;
                }
                return false;
            }
        });
    }

    private View buildContactRow(final Contact c) {
        final LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        boolean isSelected = selectionMode && selectedIds.contains(c.id);
        row.setPaddingRelative(M3Views.dp(this, 16), M3Views.dp(this, 12), M3Views.dp(this, 14), M3Views.dp(this, 12));
        row.setBackground(M3Views.rippleBg(this,
                isSelected ? M3Theme.withAlpha(theme.primary, 28) : 0x00000000,
                M3Theme.withAlpha(theme.primary, 30), 0));

        if (selectionMode) {
            CheckBox cb = new CheckBox(this);
            cb.setChecked(isSelected);
            cb.setClickable(false);
            cb.setFocusable(false);
            LinearLayout.LayoutParams cblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cblp.setMarginEnd(M3Views.dp(this, 8));
            cb.setLayoutParams(cblp);
            row.addView(cb);
        }

        View av = M3Views.avatarView(this, theme, c, repo, 46);
        ((LinearLayout.LayoutParams) av.getLayoutParams()).setMarginEnd(M3Views.dp(this, 14));
        row.addView(av);

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView nameTv = new TextView(this);
        nameTv.setText(repo.getFullName(c, false));
        nameTv.setTextColor(theme.onSurface);
        nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 16));
        nameTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        textCol.addView(nameTv);

        StringBuilder sub = new StringBuilder();
        if (repo.isFieldVisible("organization") && !c.organizations.isEmpty()) {
            sub.append(c.organizations.get(0));
        }
        if (repo.isFieldVisible("phones") && !c.phones.isEmpty()) {
            if (sub.length() > 0) sub.append(" • ");
            sub.append(c.phones.get(0).val);
        }
        if (sub.length() > 0) {
            TextView subTv = new TextView(this);
            subTv.setText(sub.toString());
            subTv.setTextColor(theme.onSurfaceVariant);
            subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 13));
            subTv.setPadding(0, M3Views.dp(this, 2), 0, 0);
            textCol.addView(subTv);
        }
        row.addView(textCol);

        // Badges & favorite star
        LinearLayout rightCol = new LinearLayout(this);
        rightCol.setOrientation(LinearLayout.HORIZONTAL);
        rightCol.setGravity(Gravity.CENTER_VERTICAL);

        if (c.isPrivate) {
            ImageView shIv = M3Views.icon(this, R.drawable.ic_shield, theme.primary, 16);
            ((LinearLayout.LayoutParams) shIv.getLayoutParams()).setMarginEnd(M3Views.dp(this, 6));
            rightCol.addView(shIv);
        } else if (c.systemContactId > 0) {
            TextView sysBadge = new TextView(this);
            sysBadge.setText(I18n.t("synced_badge"));
            sysBadge.setTextColor(theme.onTertiaryContainer);
            sysBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 10));
            sysBadge.setBackground(M3Views.roundedBg(this, theme.tertiaryContainer, 999));
            sysBadge.setPadding(M3Views.dp(this, 8), M3Views.dp(this, 3), M3Views.dp(this, 8), M3Views.dp(this, 3));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.setMarginEnd(M3Views.dp(this, 6));
            sysBadge.setLayoutParams(blp);
            rightCol.addView(sysBadge);
        }

        LinearLayout impPill = new LinearLayout(this);
        impPill.setOrientation(LinearLayout.HORIZONTAL);
        impPill.setGravity(Gravity.CENTER_VERTICAL);
        impPill.setBackground(M3Views.roundedBg(this, theme.secondaryContainer, 999));
        impPill.setPadding(M3Views.dp(this, 7), M3Views.dp(this, 3), M3Views.dp(this, 8), M3Views.dp(this, 3));
        ImageView boltIv = M3Views.icon(this, R.drawable.ic_bolt, theme.onSecondaryContainer, 13);
        ((LinearLayout.LayoutParams) boltIv.getLayoutParams()).setMarginEnd(M3Views.dp(this, 2));
        impPill.addView(boltIv);
        TextView impTv = new TextView(this);
        impTv.setText(String.valueOf(c.importance));
        impTv.setTextColor(theme.onSecondaryContainer);
        impTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 11));
        impTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        impPill.addView(impTv);
        rightCol.addView(impPill);

        if (c.favorite) {
            ImageView starIv = M3Views.icon(this, R.drawable.ic_star, theme.starColor, 18);
            ((LinearLayout.LayoutParams) starIv.getLayoutParams()).setMarginStart(M3Views.dp(this, 6));
            rightCol.addView(starIv);
        }
        row.addView(rightCol);

        // Swipe Right = Call, Swipe Left = SMS
        if (!selectionMode && !c.phones.isEmpty()) {
            attachSwipeCallSmsGesture(row, c);
        }

        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (selectionMode) {
                    if (selectedIds.contains(c.id)) selectedIds.remove(c.id);
                    else selectedIds.add(c.id);
                    if (selectedIds.isEmpty()) selectionMode = false;
                    renderSelectionBar();
                    renderContent();
                    return;
                }
                if (!searchQuery.trim().isEmpty()) {
                    repo.addRecentSearch(searchQuery);
                }
                Intent i = new Intent(MainActivity.this, ContactDetailActivity.class);
                i.putExtra("contact_id", c.id);
                startActivity(i);
            }
        });

        row.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                selectionMode = true;
                selectedIds.add(c.id);
                renderSelectionBar();
                renderContent();
                return true;
            }
        });

        return row;
    }

    private void attachSwipeCallSmsGesture(final View row, final Contact c) {
        final float thresholdPx = M3Views.dp(this, 85);
        row.setOnTouchListener(new View.OnTouchListener() {
            float downX = 0, downY = 0;
            boolean dragging = false;

            @Override
            public boolean onTouch(View v, MotionEvent ev) {
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = ev.getRawX();
                        downY = ev.getRawY();
                        dragging = false;
                        break;
                    case MotionEvent.ACTION_MOVE:
                        float dx = ev.getRawX() - downX;
                        float dy = ev.getRawY() - downY;
                        if (!dragging && Math.abs(dx) > M3Views.dp(MainActivity.this, 18) && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                            dragging = true;
                            v.getParent().requestDisallowInterceptTouchEvent(true);
                        }
                        if (dragging) {
                            v.setTranslationX(dx * 0.55f);
                            return true;
                        }
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (dragging) {
                            float totalDx = ev.getRawX() - downX;
                            v.animate().translationX(0).setDuration(150).start();
                            dragging = false;
                            if (ev.getActionMasked() == MotionEvent.ACTION_UP) {
                                String clean = ContactDetailActivity.cleanDialablePhone(c.phones.get(0).val);
                                if (!clean.isEmpty()) {
                                    try {
                                        if (totalDx >= thresholdPx) {
                                            startActivity(new Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", clean, null)));
                                        } else if (totalDx <= -thresholdPx) {
                                            startActivity(new Intent(Intent.ACTION_SENDTO, Uri.fromParts("sms", clean, null)));
                                        }
                                    } catch (Exception e) {
                                        M3Views.showAlert(MainActivity.this, theme, I18n.t("contacts"), I18n.t("app_not_installed"));
                                    }
                                }
                            }
                            return true;
                        }
                        v.setTranslationX(0);
                        break;
                }
                return false;
            }
        });
    }

    private void togglePrivateVault() {
        if (repo.isPrivateVaultAccessible() && repo.isVaultProtected()) {
            repo.setPrivateVaultUnlocked(false);
            pruneStaleSelection();
            buildUi();
            return;
        }
        if (repo.isUseSystemLock()) {
            KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
            if (km != null && km.isKeyguardSecure()) {
                Intent i = km.createConfirmDeviceCredentialIntent(I18n.t("private_vault"), I18n.t("enter_pin"));
                if (i != null) {
                    startActivityForResult(i, REQ_SYSTEM_LOCK);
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

            LinearLayout actions = new LinearLayout(this);
            actions.setGravity(Gravity.END);

            TextView cancel = M3Views.tonalButton(this, theme, I18n.t("cancel"));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.setMarginEnd(M3Views.dp(this, 10));
            cancel.setLayoutParams(clp);
            cancel.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { dlg.dismiss(); }
            });
            actions.addView(cancel);

            TextView ok = M3Views.filledButton(this, theme, I18n.t("ok"));
            ok.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (repo.verifyPin(pinEt.getText().toString())) {
                        repo.setPrivateVaultUnlocked(true);
                        dlg.dismiss();
                        buildUi();
                    } else {
                        Toast.makeText(MainActivity.this, I18n.t("wrong_pin"), Toast.LENGTH_SHORT).show();
                    }
                }
            });
            actions.addView(ok);
            root.addView(actions);
            dlg.show();
        }
    }

    private void openQrScanOrPasteDialog() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(M3Views.roundedBg(this, theme.surfaceContainerHigh, 28));
        root.setPadding(M3Views.dp(this, 24), M3Views.dp(this, 22), M3Views.dp(this, 24), M3Views.dp(this, 18));

        TextView title = new TextView(this);
        title.setText(I18n.t("scan_qr"));
        title.setTextColor(theme.onSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 19));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPadding(0, 0, 0, M3Views.dp(this, 12));
        root.addView(title);

        final AlertDialog dlg = M3Views.createM3Dialog(this, root, true);

        LinearLayout camScan = M3Views.filledIconButton(this, theme, R.drawable.ic_camera, I18n.t("scan_qr"));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = M3Views.dp(this, 12);
        camScan.setLayoutParams(clp);
        camScan.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    Intent scan = new Intent("com.google.zxing.client.android.SCAN");
                    scan.putExtra("SCAN_MODE", "QR_CODE_MODE");
                    startActivityForResult(scan, REQ_QR_SCAN);
                    dlg.dismiss();
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, I18n.t("paste_qr_vcard"), Toast.LENGTH_SHORT).show();
                }
            }
        });
        root.addView(camScan);

        final EditText vcfEt = M3Views.outlinedInput(this, theme, I18n.t("paste_qr_vcard"));
        vcfEt.setMinLines(4);
        vcfEt.setGravity(Gravity.TOP | Gravity.START);
        root.addView(vcfEt);

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.END);
        actions.setPadding(0, M3Views.dp(this, 10), 0, 0);

        TextView cancelBtn = M3Views.tonalButton(this, theme, I18n.t("cancel"));
        LinearLayout.LayoutParams cnlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cnlp.setMarginEnd(M3Views.dp(this, 10));
        cancelBtn.setLayoutParams(cnlp);
        cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); }
        });
        actions.addView(cancelBtn);

        TextView impBtn = M3Views.filledButton(this, theme, I18n.t("ok"));
        impBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String raw = vcfEt.getText().toString().trim();
                if (!raw.isEmpty()) {
                    int count = repo.importFromVcfString(raw);
                    dlg.dismiss();
                    buildUi();
                    activeImportAlert = M3Views.showAlert(MainActivity.this, theme, I18n.t("scan_qr"), I18n.t("imported_ok") + ": " + count);
                }
            }
        });
        actions.addView(impBtn);
        root.addView(actions);
        dlg.show();
    }

    private void renderGroupsList(String q) {
        List<String> groups = repo.getGroups();
        List<String> filtered = new ArrayList<>();
        for (String g : groups) {
            String locG = ReferenceData.localizeLabel(g);
            if (q.isEmpty() || g.toLowerCase().contains(q) || locG.toLowerCase().contains(q)) {
                filtered.add(g);
            }
        }
        if (filtered.isEmpty()) {
            renderEmptyState(I18n.t("no_groups"), I18n.t("create_group"), new View.OnClickListener() {
                @Override public void onClick(View v) { promptCreateGroup(); }
            });
            return;
        }

        List<Contact> allContacts = repo.getContacts();
        LinearLayout card = M3Views.card(this, theme);
        for (int i = 0; i < filtered.size(); i++) {
            final String g = filtered.get(i);
            final String gDisp = ReferenceData.localizeLabel(g);
            int count = 0;
            for (Contact c : allContacts) {
                if (c.groups.contains(g)) count++;
            }

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPaddingRelative(M3Views.dp(this, 16), M3Views.dp(this, 14), M3Views.dp(this, 10), M3Views.dp(this, 14));
            row.setBackground(M3Views.rippleBg(this, 0x00000000, M3Theme.withAlpha(theme.primary, 30), 0));

            FrameLayout iconBox = new FrameLayout(this);
            iconBox.setBackground(M3Views.roundedBg(this, theme.secondaryContainer, 22));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(M3Views.dp(this, 44), M3Views.dp(this, 44));
            ilp.setMarginEnd(M3Views.dp(this, 14));
            iconBox.setLayoutParams(ilp);
            ImageView grpIv = M3Views.icon(this, R.drawable.ic_group, theme.onSecondaryContainer, 22);
            FrameLayout.LayoutParams gLp = new FrameLayout.LayoutParams(M3Views.dp(this, 22), M3Views.dp(this, 22));
            gLp.gravity = Gravity.CENTER;
            iconBox.addView(grpIv, gLp);
            row.addView(iconBox);

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView gTv = new TextView(this);
            gTv.setText(gDisp);
            gTv.setTextColor(theme.onSurface);
            gTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 16));
            gTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            col.addView(gTv);

            TextView cTv = new TextView(this);
            cTv.setText(I18n.t("contacts_count") + ": " + count);
            cTv.setTextColor(theme.onSurfaceVariant);
            cTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 13));
            col.addView(cTv);
            row.addView(col);

            ImageView del = M3Views.iconButton(this, R.drawable.ic_delete, theme.error,
                    M3Theme.withAlpha(theme.error, 35), 20, 40);
            del.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    M3Views.showConfirm(MainActivity.this, theme, I18n.t("delete"), gDisp + "?", new Runnable() {
                        @Override public void run() {
                            repo.deleteGroup(g);
                            renderActionRow();
                            renderContent();
                        }
                    });
                }
            });
            row.addView(del);

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent intent = new Intent(MainActivity.this, GroupDetailActivity.class);
                    intent.putExtra("group_name", g);
                    startActivity(intent);
                }
            });

            card.addView(row);
            if (i < filtered.size() - 1) card.addView(M3Views.divider(this, theme));
        }
        listContainer.addView(card);
    }

    private void renderEmptyState(String title, String btnText, View.OnClickListener click) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(M3Views.dp(this, 24), M3Views.dp(this, 56), M3Views.dp(this, 24), M3Views.dp(this, 32));

        FrameLayout circle = new FrameLayout(this);
        circle.setBackground(M3Views.roundedBg(this, theme.surfaceContainerHigh, 48));
        circle.setLayoutParams(new LinearLayout.LayoutParams(M3Views.dp(this, 96), M3Views.dp(this, 96)));
        ImageView iv = M3Views.icon(this, R.drawable.ic_contacts, theme.onSurfaceVariant, 44);
        FrameLayout.LayoutParams ivLp = new FrameLayout.LayoutParams(M3Views.dp(this, 44), M3Views.dp(this, 44));
        ivLp.gravity = Gravity.CENTER;
        circle.addView(iv, ivLp);
        box.addView(circle);

        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextColor(theme.onSurface);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 19));
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(0, M3Views.dp(this, 18), 0, M3Views.dp(this, 18));
        box.addView(tv);

        LinearLayout btn = M3Views.filledIconButton(this, theme, R.drawable.ic_add, btnText);
        btn.setOnClickListener(click);
        box.addView(btn);

        listContainer.addView(box);
    }

    private void promptCreateGroup() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(M3Views.roundedBg(this, theme.surfaceContainerHigh, 28));
        root.setPadding(M3Views.dp(this, 24), M3Views.dp(this, 22), M3Views.dp(this, 24), M3Views.dp(this, 18));

        TextView title = new TextView(this);
        title.setText(I18n.t("create_group"));
        title.setTextColor(theme.onSurface);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, M3Views.sp(this, 19));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setPadding(0, 0, 0, M3Views.dp(this, 14));
        root.addView(title);

        final EditText et = M3Views.outlinedInput(this, theme, I18n.t("group_name_hint"));
        root.addView(et);

        final AlertDialog dlg = M3Views.createM3Dialog(this, root, true);

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.END);
        actions.setPadding(0, M3Views.dp(this, 10), 0, 0);

        TextView cancel = M3Views.tonalButton(this, theme, I18n.t("cancel"));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMarginEnd(M3Views.dp(this, 10));
        cancel.setLayoutParams(clp);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); }
        });

        TextView ok = M3Views.filledButton(this, theme, I18n.t("ok"));
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String name = et.getText().toString().trim();
                if (!name.isEmpty()) {
                    repo.addGroup(name);
                    renderActionRow();
                    renderContent();
                }
                dlg.dismiss();
            }
        });

        actions.addView(cancel);
        actions.addView(ok);
        root.addView(actions);
        dlg.show();
    }

    private void showSortPicker() {
        final List<String> keys = Arrays.asList("ru_other_num", "en_other_num", "num_ru_other", "other_ru_num", "importance");
        final List<String> labels = Arrays.asList(
                I18n.t("sort_ru"),
                I18n.t("sort_en"),
                I18n.t("sort_num"),
                I18n.t("sort_other"),
                I18n.t("sort_importance")
        );
        M3Views.showSearchIndexPickerDialog(this, theme, I18n.t("sort_by"), labels, new M3Views.OnIndexSelected() {
            @Override
            public void onSelected(int idx, String item) {
                if (idx >= 0 && idx < keys.size()) {
                    repo.setSortOrder(keys.get(idx));
                    renderActionRow();
                    renderContent();
                }
            }
        });
    }

    private String sortLabel(String key) {
        if ("en_other_num".equals(key)) return I18n.t("sort_en");
        if ("num_ru_other".equals(key)) return I18n.t("sort_num");
        if ("other_ru_num".equals(key)) return I18n.t("sort_other");
        if ("importance".equals(key)) return I18n.t("sort_importance");
        return I18n.t("sort_ru");
    }

    private void runSystemSync(final boolean showToast) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final int count = SystemContactsManager.syncFromSystem(MainActivity.this, repo);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed()) return;
                        renderPermBanner();
                        renderActionRow();
                        renderContent();
                        if (showToast) {
                            Toast.makeText(MainActivity.this,
                                    I18n.t("sync_complete") + ": " + count, Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        }).start();
    }

    private void checkDuplicatesQuietly() {
        if ((activeDuplicateDialog != null && activeDuplicateDialog.isShowing())
                || (activeImportAlert != null && activeImportAlert.isShowing())) {
            return;
        }
        final Contact[] pair = repo.findFirstDuplicatePair();
        if (pair != null) {
            activeDuplicateDialog = M3Views.showConfirm(this, theme, I18n.t("confirm"),
                    I18n.t("duplicates_found") + "\n" + repo.getFullName(pair[0], true),
                    new Runnable() {
                        @Override
                        public void run() {
                            repo.mergeContacts(pair[0], pair[1]);
                            renderActionRow();
                            renderContent();
                        }
                    });
        }
    }

    private static boolean containsAnyLetter(String s) {
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            if (Character.isLetter(cp)) return true;
            i += Character.charCount(cp);
        }
        return false;
    }

    private boolean matchesQuery(Contact c, String q) {
        String full = repo.getFullName(c, true);
        if (full.toLowerCase().contains(q)) return true;
        if (ContactRepository.matchesT9(full, q)) return true;
        if (c.nickname.toLowerCase().contains(q)) return true;
        if (c.notes.toLowerCase().contains(q)) return true;
        for (String o : c.organizations) if (o.toLowerCase().contains(q)) return true;
        for (Contact.TypedValue j : c.jobs) if (j.val.toLowerCase().contains(q)) return true;
        for (Contact.TypedValue w : c.websites) if (w.val.toLowerCase().contains(q)) return true;
        for (String g : c.groups) {
            if (g.toLowerCase().contains(q) || ReferenceData.localizeLabel(g).toLowerCase().contains(q)) {
                return true;
            }
        }
        for (Contact.RelatedPerson r : c.relations) {
            if (r.targetName.toLowerCase().contains(q)) return true;
            if (!r.targetId.isEmpty()) {
                Contact linked = repo.findActiveById(r.targetId);
                if (linked != null && (!linked.isPrivate || repo.isPrivateVaultAccessible())
                        && repo.getFullName(linked, true).toLowerCase().contains(q)) {
                    return true;
                }
            }
        }
        for (Contact.AddressItem a : c.addresses) {
            if (a.country.toLowerCase().contains(q)
                    || a.region.toLowerCase().contains(q)
                    || a.district.toLowerCase().contains(q)
                    || a.city.toLowerCase().contains(q)
                    || a.village.toLowerCase().contains(q)
                    || a.street.toLowerCase().contains(q)
                    || a.house.toLowerCase().contains(q)
                    || a.zip.toLowerCase().contains(q)) {
                return true;
            }
        }

        // Only match stripped phone digits when query is numeric/phone-formatted (no letters, so "office 2" won't match every phone containing '2')
        boolean numericQuery = !containsAnyLetter(q);
        String qDigits = numericQuery ? q.replaceAll("\\D", "") : "";
        for (Contact.CatValue p : c.phones) {
            if (p.val.toLowerCase().contains(q)) return true;
            if (!qDigits.isEmpty() && ContactRepository.phoneMatchesDigitQuery(p.val, qDigits)) return true;
        }
        for (Contact.CatValue m : c.messengers) if (m.val.toLowerCase().contains(q)) return true;
        for (Contact.EmailItem e : c.emails) if (e.val.toLowerCase().contains(q)) return true;
        for (Contact.CatValue s : c.socials) if (s.val.toLowerCase().contains(q)) return true;
        for (Contact.TypedValue b : c.banks) if (b.val.toLowerCase().contains(q)) return true;
        for (Contact.SbpItem sbp : c.sbpNumbers) {
            if (sbp.val.toLowerCase().contains(q) || sbp.bank.toLowerCase().contains(q)) return true;
            if (!qDigits.isEmpty() && ContactRepository.phoneMatchesDigitQuery(sbp.val, qDigits)) return true;
        }
        return false;
    }
}
