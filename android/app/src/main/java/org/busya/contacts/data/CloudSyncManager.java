package org.busya.contacts.data;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import org.busya.contacts.model.Contact;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Socket;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.SSLSocketFactory;

/**
 * Optional, user-initiated Cloud & Account Sync engine.
 * Supports:
 * - Direct CardDAV (iCloud, Yandex, Nextcloud, Fastmail, Posteo, Mailbox.org, Zoho, GMX, Radicale/Baikal/Synology NAS)
 * - Direct Cloud APIs (Google People API, Microsoft Graph API) via OAuth Bearer token
 * - Android System Accounts (Google, Microsoft/Outlook/Exchange, DAVx5, Samsung Cloud, Xiaomi Cloud, Huawei Cloud)
 *
 * Strictly zero network traffic occurs unless the user explicitly taps Test/Sync in CloudSyncActivity.
 * Private Vault contacts and the "Me" card are NEVER uploaded.
 */
public class CloudSyncManager {
    private static final String PREFS = "busya_cloud_sync_prefs";
    private static final int TIMEOUT_MS = 15000;

    public static final int MODE_CARDDAV = 1;
    public static final int MODE_SYSTEM = 2;
    public static final int MODE_GOOGLE_HYBRID = 3;
    public static final int MODE_MICROSOFT_HYBRID = 4;

    public static class ProviderSpec {
        public final String id;
        public final String name;
        public final int mode;
        public final String defaultUrl;
        public final String guideKey;
        public final String[] accountTypePatterns;

        public ProviderSpec(String id, String name, int mode, String defaultUrl,
                            String guideKey, String... accountTypePatterns) {
            this.id = id;
            this.name = name;
            this.mode = mode;
            this.defaultUrl = defaultUrl != null ? defaultUrl : "";
            this.guideKey = guideKey;
            this.accountTypePatterns = accountTypePatterns != null ? accountTypePatterns : new String[0];
        }

        public boolean matchesAccountType(String accountType) {
            if (accountType == null || accountType.isEmpty() || accountTypePatterns.length == 0) return false;
            String low = accountType.toLowerCase(Locale.ROOT);
            for (String pat : accountTypePatterns) {
                if (low.contains(pat)) return true;
            }
            return false;
        }
    }

    public static class SyncConfig {
        public String serverUrl = "";
        public String username = "";
        public String secret = ""; // Password, App-Specific Password, or OAuth Bearer Token
        public long lastSyncAt = 0L;

        public boolean isConfigured(int mode) {
            if (mode == MODE_CARDDAV) {
                return !serverUrl.trim().isEmpty() && !username.trim().isEmpty() && !secret.trim().isEmpty();
            }
            if (mode == MODE_GOOGLE_HYBRID || mode == MODE_MICROSOFT_HYBRID) {
                return !secret.trim().isEmpty();
            }
            return false;
        }
    }

    public static class SyncResult {
        public final boolean ok;
        public final int importedCount;
        public final int uploadedCount;
        public final String message;

        public SyncResult(boolean ok, int importedCount, int uploadedCount, String message) {
            this.ok = ok;
            this.importedCount = importedCount;
            this.uploadedCount = uploadedCount;
            this.message = message != null ? message : "";
        }
    }

    private static final List<ProviderSpec> PROVIDERS = new ArrayList<>();

    static {
        // Direct CardDAV providers
        PROVIDERS.add(new ProviderSpec("icloud", "Apple iCloud", MODE_CARDDAV,
                "https://contacts.icloud.com/", "sync_guide_icloud"));
        PROVIDERS.add(new ProviderSpec("yandex", "Яндекс (Yandex)", MODE_CARDDAV,
                "https://carddav.yandex.ru/", "sync_guide_yandex", "yandex"));
        PROVIDERS.add(new ProviderSpec("nextcloud", "Nextcloud", MODE_CARDDAV,
                "https://cloud.example.com/remote.php/dav/addressbooks/users/USER/contacts/",
                "sync_guide_nextcloud", "nextcloud"));
        PROVIDERS.add(new ProviderSpec("fastmail", "Fastmail", MODE_CARDDAV,
                "https://carddav.fastmail.com/", "sync_guide_fastmail"));
        PROVIDERS.add(new ProviderSpec("posteo", "Posteo", MODE_CARDDAV,
                "https://posteo.de:8843/addressbooks/USER/default/", "sync_guide_posteo"));
        PROVIDERS.add(new ProviderSpec("mailbox", "Mailbox.org", MODE_CARDDAV,
                "https://dav.mailbox.org/carddav/", "sync_guide_mailbox"));
        PROVIDERS.add(new ProviderSpec("zoho", "Zoho", MODE_CARDDAV,
                "https://contacts.zoho.com/carddav/", "sync_guide_zoho"));
        PROVIDERS.add(new ProviderSpec("gmx", "GMX", MODE_CARDDAV,
                "https://carddav.gmx.net/", "sync_guide_gmx"));
        PROVIDERS.add(new ProviderSpec("selfhosted", "Radicale / Baïkal / Synology NAS", MODE_CARDDAV,
                "https://your-server:5232/USER/contacts/", "sync_guide_selfhosted"));

        // Hybrid (Android System Account + Direct API) & System Account providers
        PROVIDERS.add(new ProviderSpec("google", "Google / Google Contacts (People API)", MODE_GOOGLE_HYBRID,
                "https://people.googleapis.com/v1/people/me/connections", "sync_guide_google", "com.google"));
        PROVIDERS.add(new ProviderSpec("microsoft", "Microsoft / Outlook / Exchange", MODE_MICROSOFT_HYBRID,
                "https://graph.microsoft.com/v1.0/me/contacts", "sync_guide_microsoft",
                "microsoft", "outlook", "exchange", "activesync", ".eas"));
        PROVIDERS.add(new ProviderSpec("davx5", "DAVx⁵", MODE_SYSTEM,
                "", "sync_guide_davx5", "davdroid", "davx5", "carddav"));
        PROVIDERS.add(new ProviderSpec("samsung", "Samsung Cloud", MODE_SYSTEM,
                "", "sync_guide_samsung", "osp.app.signin", "samsung", "vnd.sec.contact"));
        PROVIDERS.add(new ProviderSpec("xiaomi", "Xiaomi Cloud", MODE_SYSTEM,
                "", "sync_guide_xiaomi", "xiaomi", "miui"));
        PROVIDERS.add(new ProviderSpec("huawei", "Huawei Cloud", MODE_SYSTEM,
                "", "sync_guide_huawei", "huawei", "hwid"));
    }

    public static List<ProviderSpec> getAllProviders() {
        return Collections.unmodifiableList(PROVIDERS);
    }

    public static List<ProviderSpec> getCardDavProviders() {
        List<ProviderSpec> out = new ArrayList<>();
        for (ProviderSpec p : PROVIDERS) {
            if (p.mode == MODE_CARDDAV) out.add(p);
        }
        return out;
    }

    public static List<ProviderSpec> getCloudAndAccountProviders() {
        List<ProviderSpec> out = new ArrayList<>();
        for (ProviderSpec p : PROVIDERS) {
            if (p.mode != MODE_CARDDAV) out.add(p);
        }
        return out;
    }

    public static ProviderSpec findProvider(String id) {
        for (ProviderSpec p : PROVIDERS) {
            if (p.id.equals(id)) return p;
        }
        return null;
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static SyncConfig loadConfig(Context ctx, ProviderSpec spec) {
        SharedPreferences sp = prefs(ctx);
        SyncConfig cfg = new SyncConfig();
        cfg.serverUrl = sp.getString(spec.id + "_url", spec.defaultUrl);
        cfg.username = sp.getString(spec.id + "_user", "");
        cfg.secret = sp.getString(spec.id + "_secret", "");
        cfg.lastSyncAt = sp.getLong(spec.id + "_last", 0L);
        return cfg;
    }

    public static void saveConfig(Context ctx, ProviderSpec spec, String url, String user, String secret) {
        prefs(ctx).edit()
                .putString(spec.id + "_url", url != null ? url.trim() : "")
                .putString(spec.id + "_user", user != null ? user.trim() : "")
                .putString(spec.id + "_secret", secret != null ? secret.trim() : "")
                .apply();
    }

    public static void clearConfig(Context ctx, ProviderSpec spec) {
        prefs(ctx).edit()
                .remove(spec.id + "_url")
                .remove(spec.id + "_user")
                .remove(spec.id + "_secret")
                .remove(spec.id + "_last")
                .apply();
    }

    private static void markSyncedNow(Context ctx, ProviderSpec spec) {
        prefs(ctx).edit().putLong(spec.id + "_last", System.currentTimeMillis()).apply();
    }

    public static int countConfiguredDirectProviders(Context ctx) {
        int n = 0;
        for (ProviderSpec p : PROVIDERS) {
            if (loadConfig(ctx, p).isConfigured(p.mode)) n++;
        }
        return n;
    }

    public static String getBriefStatus(Context ctx, ContactRepository repo, String optionalLabel) {
        int direct = countConfiguredDirectProviders(ctx);
        String accName = repo.getSyncAccountName();
        String accType = repo.getSyncAccountType();
        boolean hasSysAcc = !accName.isEmpty() && !accType.isEmpty();
        if (direct == 0 && !hasSysAcc) {
            return optionalLabel;
        }
        if (hasSysAcc && direct == 0) {
            return new SystemContactsManager.SyncAccount(accName, accType).displayLabel(optionalLabel);
        }
        if (!hasSysAcc) {
            for (ProviderSpec p : PROVIDERS) {
                if (loadConfig(ctx, p).isConfigured(p.mode)) {
                    return direct == 1 ? p.name : (p.name + " +" + (direct - 1));
                }
            }
        }
        return accName + " +" + direct;
    }

    // ==================== CARDDAV ENGINE ====================

    private static class DavResponse {
        int statusCode;
        Map<String, String> headers = new HashMap<>();
        String body = "";
    }

    public static SyncResult testCardDavConnection(String serverUrl, String username, String password) {
        try {
            String abUrl = discoverAddressBookUrl(serverUrl, username, password);
            return new SyncResult(true, 0, 0, abUrl);
        } catch (Exception e) {
            return new SyncResult(false, 0, 0, e.getMessage());
        }
    }

    public static SyncResult syncCardDav(Context ctx, ProviderSpec spec, ContactRepository repo,
                                         String serverUrl, String username, String password,
                                         boolean doDownload, boolean doUpload) {
        try {
            String abUrl = discoverAddressBookUrl(serverUrl, username, password);
            int imported = 0;
            int uploaded = 0;

            if (doDownload) {
                String vcards = fetchAllVCardsFromCardDav(abUrl, username, password);
                if (vcards != null && !vcards.trim().isEmpty()) {
                    imported = repo.importFromVcfString(vcards);
                }
            }

            if (doUpload) {
                List<Contact> active = repo.getActiveContacts(false);
                String base = abUrl.endsWith("/") ? abUrl : (abUrl + "/");
                for (Contact c : active) {
                    if (c.isPrivate || c.isMeCard || c.deletedAt > 0L) continue;
                    String vcf = repo.exportContactsToVcf(Collections.singletonList(c), false);
                    if (vcf == null || vcf.trim().isEmpty()) continue;
                    String safeId = sanitizeId(c.id);
                    String target = base + safeId + ".vcf";
                    DavResponse putResp = davRequest("PUT", target, username, password,
                            "text/vcard; charset=utf-8", null, vcf);
                    if (putResp.statusCode >= 200 && putResp.statusCode < 300) {
                        uploaded++;
                    }
                }
            }

            markSyncedNow(ctx, spec);
            return new SyncResult(true, imported, uploaded, abUrl);
        } catch (Exception e) {
            return new SyncResult(false, 0, 0, e.getMessage());
        }
    }

    private static String sanitizeId(String id) {
        if (id == null || id.trim().isEmpty()) return "busya-" + UUID.randomUUID().toString();
        String s = id.replaceAll("[^a-zA-Z0-9._-]", "_");
        return s.isEmpty() ? ("busya-" + UUID.randomUUID().toString()) : s;
    }

    private static String discoverAddressBookUrl(String rawUrl, String user, String pass) throws Exception {
        String url = normalizeUrl(rawUrl, user);
        String propfindPrincipal = "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                + "<d:propfind xmlns:d=\"DAV:\" xmlns:card=\"urn:ietf:params:xml:ns:carddav\">"
                + "<d:prop><d:current-user-principal/><card:addressbook-home-set/><d:resourcetype/></d:prop>"
                + "</d:propfind>";

        DavResponse r = davRequest("PROPFIND", url, user, pass, "application/xml; charset=utf-8", "0", propfindPrincipal);
        if (r.statusCode == 401 || r.statusCode == 403) {
            throw new Exception("HTTP " + r.statusCode + " (Authentication failed)");
        }
        // If root URL failed with 404/405, try /.well-known/carddav
        if (r.statusCode == 404 || r.statusCode == 405) {
            URI u = new URI(url);
            String wellKnown = u.getScheme() + "://" + u.getAuthority() + "/.well-known/carddav";
            r = davRequest("PROPFIND", wellKnown, user, pass, "application/xml; charset=utf-8", "0", propfindPrincipal);
            if (r.statusCode >= 200 && r.statusCode < 300) {
                url = wellKnown;
            }
        }
        if (r.statusCode < 200 || r.statusCode >= 300) {
            throw new Exception("HTTP " + r.statusCode);
        }

        // Already an addressbook collection?
        if (containsTag(r.body, "addressbook")) {
            return url;
        }

        // Check for addressbook-home-set directly
        String homeHref = extractNestedHref(r.body, "addressbook-home-set");
        if (homeHref == null) {
            String principalHref = extractNestedHref(r.body, "current-user-principal");
            if (principalHref != null) {
                String principalUrl = resolveHref(url, principalHref);
                DavResponse pr = davRequest("PROPFIND", principalUrl, user, pass,
                        "application/xml; charset=utf-8", "0",
                        "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                                + "<d:propfind xmlns:d=\"DAV:\" xmlns:card=\"urn:ietf:params:xml:ns:carddav\">"
                                + "<d:prop><card:addressbook-home-set/></d:prop></d:propfind>");
                if (pr.statusCode >= 200 && pr.statusCode < 300) {
                    homeHref = extractNestedHref(pr.body, "addressbook-home-set");
                    url = principalUrl;
                }
            }
        }

        if (homeHref != null) {
            String homeUrl = resolveHref(url, homeHref);
            DavResponse hr = davRequest("PROPFIND", homeUrl, user, pass,
                    "application/xml; charset=utf-8", "1",
                    "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                            + "<d:propfind xmlns:d=\"DAV:\" xmlns:card=\"urn:ietf:params:xml:ns:carddav\">"
                            + "<d:prop><d:resourcetype/><d:displayname/></d:prop></d:propfind>");
            if (hr.statusCode >= 200 && hr.statusCode < 300) {
                String foundAb = findAddressBookHrefInMultistatus(hr.body, homeUrl);
                if (foundAb != null) return foundAb;
            }
            return homeUrl;
        }
        return url;
    }

    private static String fetchAllVCardsFromCardDav(String abUrl, String user, String pass) throws Exception {
        String reportXml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                + "<card:addressbook-query xmlns:d=\"DAV:\" xmlns:card=\"urn:ietf:params:xml:ns:carddav\">"
                + "<d:prop><d:getetag/><card:address-data/></d:prop>"
                + "</card:addressbook-query>";

        DavResponse rep = davRequest("REPORT", abUrl, user, pass, "application/xml; charset=utf-8", "1", reportXml);
        StringBuilder all = new StringBuilder();
        if (rep.statusCode >= 200 && rep.statusCode < 300) {
            List<String> cards = extractAllTagContents(rep.body, "address-data");
            for (String card : cards) {
                String unescaped = unescapeXml(stripCdata(card)).trim();
                if (unescaped.contains("BEGIN:VCARD")) {
                    all.append(unescaped).append("\n");
                }
            }
        }
        if (all.length() > 0) return all.toString();

        // Fallback: PROPFIND Depth:1 for .vcf resources + GET each
        DavResponse listResp = davRequest("PROPFIND", abUrl, user, pass,
                "application/xml; charset=utf-8", "1",
                "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                        + "<d:propfind xmlns:d=\"DAV:\"><d:prop><d:getcontenttype/></d:prop></d:propfind>");
        if (listResp.statusCode >= 200 && listResp.statusCode < 300) {
            Set<String> hrefs = new LinkedHashSet<>(extractAllTagContents(listResp.body, "href"));
            int fetched = 0;
            for (String h : hrefs) {
                String clean = unescapeXml(h).trim();
                if (!clean.toLowerCase(Locale.ROOT).endsWith(".vcf")) continue;
                String itemUrl = resolveHref(abUrl, clean);
                DavResponse g = davRequest("GET", itemUrl, user, pass, null, null, null);
                if (g.statusCode >= 200 && g.statusCode < 300 && g.body.contains("BEGIN:VCARD")) {
                    all.append(g.body.trim()).append("\n");
                    fetched++;
                    if (fetched >= 500) break;
                }
            }
        }
        return all.toString();
    }

    private static String normalizeUrl(String rawUrl, String user) throws Exception {
        String u = rawUrl == null ? "" : rawUrl.trim();
        if (u.isEmpty()) throw new Exception("Empty server URL");
        if (!u.startsWith("http://") && !u.startsWith("https://")) {
            u = "https://" + u;
        }
        if (u.contains("/USER/") && user != null && !user.trim().isEmpty()) {
            u = u.replace("/USER/", "/" + user.trim() + "/");
        }
        return u;
    }

    private static String resolveHref(String baseUrl, String href) throws Exception {
        URI base = new URI(baseUrl);
        return base.resolve(href.trim()).toString();
    }

    private static boolean containsTag(String xml, String localName) {
        if (xml == null) return false;
        Pattern p = Pattern.compile("<(?:[a-zA-Z0-9_-]+:)?" + Pattern.quote(localName) + "\\b", Pattern.CASE_INSENSITIVE);
        return p.matcher(xml).find();
    }

    private static String extractNestedHref(String xml, String parentLocalName) {
        if (xml == null) return null;
        Pattern p = Pattern.compile(
                "<(?:[a-zA-Z0-9_-]+:)?" + Pattern.quote(parentLocalName) + "\\b[^>]*>(.*?)</(?:[a-zA-Z0-9_-]+:)?" + Pattern.quote(parentLocalName) + ">",
                Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
        Matcher m = p.matcher(xml);
        if (m.find()) {
            List<String> hrefs = extractAllTagContents(m.group(1), "href");
            if (!hrefs.isEmpty()) return unescapeXml(hrefs.get(0)).trim();
        }
        return null;
    }

    private static String findAddressBookHrefInMultistatus(String xml, String baseUrl) throws Exception {
        if (xml == null) return null;
        Pattern respPat = Pattern.compile(
                "<(?:[a-zA-Z0-9_-]+:)?response\\b[^>]*>(.*?)</(?:[a-zA-Z0-9_-]+:)?response>",
                Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
        Matcher m = respPat.matcher(xml);
        while (m.find()) {
            String block = m.group(1);
            if (containsTag(block, "addressbook")) {
                List<String> hrefs = extractAllTagContents(block, "href");
                if (!hrefs.isEmpty()) {
                    return resolveHref(baseUrl, unescapeXml(hrefs.get(0)).trim());
                }
            }
        }
        return null;
    }

    private static List<String> extractAllTagContents(String xml, String localName) {
        List<String> out = new ArrayList<>();
        if (xml == null) return out;
        Pattern p = Pattern.compile(
                "<(?:[a-zA-Z0-9_-]+:)?" + Pattern.quote(localName) + "\\b[^>]*>(.*?)</(?:[a-zA-Z0-9_-]+:)?" + Pattern.quote(localName) + ">",
                Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
        Matcher m = p.matcher(xml);
        while (m.find()) {
            out.add(m.group(1));
        }
        return out;
    }

    private static String stripCdata(String s) {
        if (s == null) return "";
        String t = s.trim();
        if (t.startsWith("<![CDATA[") && t.endsWith("]]>")) {
            return t.substring(9, t.length() - 3);
        }
        return t;
    }

    private static String unescapeXml(String s) {
        if (s == null) return "";
        return s.replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&apos;", "'")
                .replace("&#13;", "\r")
                .replace("&#10;", "\n")
                .replace("&amp;", "&");
    }

    /**
     * Pure-Java HTTP/1.1 + TLS client supporting WebDAV/CardDAV methods (PROPFIND, REPORT, GET, PUT)
     * since Android's HttpURLConnection rejects non-standard WebDAV verbs.
     */
    private static DavResponse davRequest(String method, String urlStr, String user, String pass,
                                          String contentType, String depth, String body) throws Exception {
        String currentUrl = urlStr;
        for (int redirect = 0; redirect < 5; redirect++) {
            URI uri = new URI(currentUrl);
            boolean https = "https".equalsIgnoreCase(uri.getScheme());
            String host = uri.getHost();
            if (host == null || host.isEmpty()) throw new Exception("Invalid URL host");
            int port = uri.getPort();
            if (port <= 0) port = https ? 443 : 80;
            String path = uri.getRawPath();
            if (path == null || path.isEmpty()) path = "/";
            if (uri.getRawQuery() != null && !uri.getRawQuery().isEmpty()) {
                path = path + "?" + uri.getRawQuery();
            }

            Socket sock = null;
            try {
                sock = https
                        ? SSLSocketFactory.getDefault().createSocket(host, port)
                        : new Socket(host, port);
                sock.setSoTimeout(TIMEOUT_MS);

                byte[] bodyBytes = body != null ? body.getBytes(StandardCharsets.UTF_8) : new byte[0];
                StringBuilder req = new StringBuilder();
                req.append(method).append(" ").append(path).append(" HTTP/1.1\r\n");
                String hostHeader = (port == (https ? 443 : 80)) ? host : (host + ":" + port);
                req.append("Host: ").append(hostHeader).append("\r\n");
                req.append("User-Agent: BusyaContacts/4.0\r\n");
                req.append("Accept: */*\r\n");
                req.append("Connection: close\r\n");
                if (user != null && !user.isEmpty()) {
                    String token = Base64.encodeToString((user + ":" + (pass != null ? pass : ""))
                            .getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
                    req.append("Authorization: Basic ").append(token).append("\r\n");
                }
                if (depth != null) {
                    req.append("Depth: ").append(depth).append("\r\n");
                }
                if (contentType != null && bodyBytes.length > 0) {
                    req.append("Content-Type: ").append(contentType).append("\r\n");
                }
                if (bodyBytes.length > 0 || "PUT".equals(method) || "PROPFIND".equals(method) || "REPORT".equals(method)) {
                    req.append("Content-Length: ").append(bodyBytes.length).append("\r\n");
                }
                req.append("\r\n");

                OutputStream os = sock.getOutputStream();
                os.write(req.toString().getBytes(StandardCharsets.UTF_8));
                if (bodyBytes.length > 0) os.write(bodyBytes);
                os.flush();

                DavResponse resp = readHttpResponse(new BufferedInputStream(sock.getInputStream()));
                if ((resp.statusCode == 301 || resp.statusCode == 302 || resp.statusCode == 307 || resp.statusCode == 308)
                        && resp.headers.containsKey("location")) {
                    currentUrl = resolveHref(currentUrl, resp.headers.get("location"));
                    continue;
                }
                return resp;
            } finally {
                if (sock != null) try { sock.close(); } catch (Exception ignored) {}
            }
        }
        throw new Exception("Too many redirects");
    }

    private static DavResponse readHttpResponse(InputStream is) throws Exception {
        DavResponse resp = new DavResponse();
        String statusLine = readLine(is);
        if (statusLine == null || statusLine.isEmpty()) throw new Exception("Empty server response");
        String[] parts = statusLine.split(" ");
        if (parts.length >= 2) {
            try { resp.statusCode = Integer.parseInt(parts[1].trim()); } catch (Exception ignored) {}
        }
        while (true) {
            String line = readLine(is);
            if (line == null || line.isEmpty()) break;
            int idx = line.indexOf(':');
            if (idx > 0) {
                String k = line.substring(0, idx).trim().toLowerCase(Locale.ROOT);
                String v = line.substring(idx + 1).trim();
                resp.headers.put(k, v);
            }
        }

        String te = resp.headers.get("transfer-encoding");
        if (te != null && te.toLowerCase(Locale.ROOT).contains("chunked")) {
            resp.body = readChunkedBody(is);
        } else {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) {
                bos.write(buf, 0, n);
            }
            resp.body = new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
        return resp;
    }

    private static String readLine(InputStream is) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        int prev = -1;
        int b;
        while ((b = is.read()) != -1) {
            if (b == '\n') {
                byte[] arr = bos.toByteArray();
                int len = arr.length;
                if (len > 0 && prev == '\r') len--;
                return new String(arr, 0, len, StandardCharsets.UTF_8);
            }
            bos.write(b);
            prev = b;
        }
        return bos.size() == 0 ? null : new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String readChunkedBody(InputStream is) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        while (true) {
            String sizeLine = readLine(is);
            if (sizeLine == null) break;
            int semi = sizeLine.indexOf(';');
            if (semi >= 0) sizeLine = sizeLine.substring(0, semi);
            sizeLine = sizeLine.trim();
            if (sizeLine.isEmpty()) continue;
            int chunkSize = Integer.parseInt(sizeLine, 16);
            if (chunkSize == 0) break;
            byte[] buf = new byte[chunkSize];
            int read = 0;
            while (read < chunkSize) {
                int r = is.read(buf, read, chunkSize - read);
                if (r == -1) break;
                read += r;
            }
            out.write(buf, 0, read);
            readLine(is); // trailing CRLF
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    // ==================== GOOGLE PEOPLE API (DIRECT OPTIONAL) ====================

    public static SyncResult syncGooglePeopleApi(Context ctx, ProviderSpec spec, ContactRepository repo,
                                                 String bearerToken, boolean doDownload, boolean doUpload) {
        try {
            if (bearerToken == null || bearerToken.trim().isEmpty()) {
                throw new Exception("OAuth Bearer Token is empty");
            }
            String token = bearerToken.trim();
            int imported = 0;
            int uploaded = 0;

            if (doDownload) {
                String url = "https://people.googleapis.com/v1/people/me/connections"
                        + "?personFields=names,phoneNumbers,emailAddresses,organizations,birthdays,biographies&pageSize=200";
                String jsonStr = bearerHttpRequest("GET", url, token, null);
                JSONObject root = new JSONObject(jsonStr);
                JSONArray conns = root.optJSONArray("connections");
                if (conns != null) {
                    List<Contact> existing = repo.getActiveContacts(false);
                    List<Contact> toAdd = new ArrayList<>();
                    for (int i = 0; i < conns.length(); i++) {
                        JSONObject p = conns.optJSONObject(i);
                        if (p == null) continue;
                        Contact c = parseGooglePerson(p);
                        if (!isEmptyContact(c) && !hasDuplicateMatch(existing, c)) {
                            toAdd.add(c);
                            existing.add(c);
                        }
                    }
                    if (!toAdd.isEmpty()) {
                        repo.upsertContactsBatch(toAdd);
                        imported = toAdd.size();
                    }
                }
            }

            if (doUpload) {
                List<Contact> active = repo.getActiveContacts(false);
                for (Contact c : active) {
                    if (c.isPrivate || c.isMeCard || c.deletedAt > 0L) continue;
                    JSONObject body = buildGooglePersonJson(c);
                    bearerHttpRequest("POST", "https://people.googleapis.com/v1/people:createContact",
                            token, body.toString());
                    uploaded++;
                }
            }

            markSyncedNow(ctx, spec);
            return new SyncResult(true, imported, uploaded, "Google People API");
        } catch (Exception e) {
            return new SyncResult(false, 0, 0, e.getMessage());
        }
    }

    private static Contact parseGooglePerson(JSONObject p) {
        Contact c = new Contact();
        c.id = UUID.randomUUID().toString();
        JSONArray names = p.optJSONArray("names");
        if (names != null && names.length() > 0) {
            JSONObject n = names.optJSONObject(0);
            if (n != null) {
                c.firstName = n.optString("givenName", "").trim();
                c.lastName = n.optString("familyName", "").trim();
                c.middleName = n.optString("middleName", "").trim();
                if (c.firstName.isEmpty() && c.lastName.isEmpty()) {
                    c.firstName = n.optString("displayName", "").trim();
                }
            }
        }
        JSONArray phones = p.optJSONArray("phoneNumbers");
        if (phones != null) {
            for (int i = 0; i < phones.length(); i++) {
                JSONObject ph = phones.optJSONObject(i);
                if (ph == null) continue;
                String v = ph.optString("value", "").trim();
                if (!v.isEmpty()) c.phones.add(new Contact.CatValue("Мобильный", v));
            }
        }
        JSONArray emails = p.optJSONArray("emailAddresses");
        if (emails != null) {
            for (int i = 0; i < emails.length(); i++) {
                JSONObject em = emails.optJSONObject(i);
                if (em == null) continue;
                String v = em.optString("value", "").trim();
                if (!v.isEmpty()) c.emails.add(new Contact.EmailItem("Gmail", "Домашняя", v));
            }
        }
        JSONArray orgs = p.optJSONArray("organizations");
        if (orgs != null && orgs.length() > 0) {
            JSONObject o = orgs.optJSONObject(0);
            if (o != null) {
                String comp = o.optString("name", "").trim();
                String title = o.optString("title", "").trim();
                String dept = o.optString("department", "").trim();
                if (!comp.isEmpty()) c.organizations.add(comp);
                if (!title.isEmpty()) c.jobs.add(new Contact.TypedValue("Работа", title));
                if (!dept.isEmpty()) c.department = dept;
            }
        }
        JSONArray bios = p.optJSONArray("biographies");
        if (bios != null && bios.length() > 0) {
            JSONObject b = bios.optJSONObject(0);
            if (b != null) c.notes = b.optString("value", "").trim();
        }
        return c;
    }

    private static JSONObject buildGooglePersonJson(Contact c) throws Exception {
        JSONObject root = new JSONObject();
        JSONArray names = new JSONArray();
        JSONObject n = new JSONObject();
        n.put("givenName", c.firstName);
        n.put("familyName", c.lastName);
        if (!c.middleName.isEmpty()) n.put("middleName", c.middleName);
        names.put(n);
        root.put("names", names);

        if (!c.phones.isEmpty()) {
            JSONArray phones = new JSONArray();
            for (Contact.CatValue ph : c.phones) {
                if (ph.val != null && !ph.val.trim().isEmpty()) {
                    phones.put(new JSONObject().put("value", ph.val.trim()));
                }
            }
            root.put("phoneNumbers", phones);
        }
        if (!c.emails.isEmpty()) {
            JSONArray emails = new JSONArray();
            for (Contact.EmailItem em : c.emails) {
                if (em.val != null && !em.val.trim().isEmpty()) {
                    emails.put(new JSONObject().put("value", em.val.trim()));
                }
            }
            root.put("emailAddresses", emails);
        }
        if (!c.organizations.isEmpty() || !c.jobs.isEmpty()) {
            JSONArray orgs = new JSONArray();
            JSONObject o = new JSONObject();
            if (!c.organizations.isEmpty()) o.put("name", c.organizations.get(0));
            if (!c.jobs.isEmpty()) o.put("title", c.jobs.get(0).val);
            if (!c.department.isEmpty()) o.put("department", c.department);
            orgs.put(o);
            root.put("organizations", orgs);
        }
        if (!c.notes.isEmpty()) {
            root.put("biographies", new JSONArray().put(new JSONObject().put("value", c.notes)));
        }
        return root;
    }

    // ==================== MICROSOFT GRAPH API (DIRECT OPTIONAL) ====================

    public static SyncResult syncMicrosoftGraphApi(Context ctx, ProviderSpec spec, ContactRepository repo,
                                                   String bearerToken, boolean doDownload, boolean doUpload) {
        try {
            if (bearerToken == null || bearerToken.trim().isEmpty()) {
                throw new Exception("OAuth Bearer Token is empty");
            }
            String token = bearerToken.trim();
            int imported = 0;
            int uploaded = 0;

            if (doDownload) {
                String jsonStr = bearerHttpRequest("GET",
                        "https://graph.microsoft.com/v1.0/me/contacts?$top=200", token, null);
                JSONObject root = new JSONObject(jsonStr);
                JSONArray arr = root.optJSONArray("value");
                if (arr != null) {
                    List<Contact> existing = repo.getActiveContacts(false);
                    List<Contact> toAdd = new ArrayList<>();
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.optJSONObject(i);
                        if (o == null) continue;
                        Contact c = parseMicrosoftContact(o);
                        if (!isEmptyContact(c) && !hasDuplicateMatch(existing, c)) {
                            toAdd.add(c);
                            existing.add(c);
                        }
                    }
                    if (!toAdd.isEmpty()) {
                        repo.upsertContactsBatch(toAdd);
                        imported = toAdd.size();
                    }
                }
            }

            if (doUpload) {
                List<Contact> active = repo.getActiveContacts(false);
                for (Contact c : active) {
                    if (c.isPrivate || c.isMeCard || c.deletedAt > 0L) continue;
                    JSONObject body = buildMicrosoftContactJson(c);
                    bearerHttpRequest("POST", "https://graph.microsoft.com/v1.0/me/contacts",
                            token, body.toString());
                    uploaded++;
                }
            }

            markSyncedNow(ctx, spec);
            return new SyncResult(true, imported, uploaded, "Microsoft Graph API");
        } catch (Exception e) {
            return new SyncResult(false, 0, 0, e.getMessage());
        }
    }

    private static Contact parseMicrosoftContact(JSONObject o) {
        Contact c = new Contact();
        c.id = UUID.randomUUID().toString();
        c.firstName = o.optString("givenName", "").trim();
        c.lastName = o.optString("surname", "").trim();
        c.middleName = o.optString("middleName", "").trim();
        if (c.firstName.isEmpty() && c.lastName.isEmpty()) {
            c.firstName = o.optString("displayName", "").trim();
        }
        String mob = o.optString("mobilePhone", "").trim();
        if (!mob.isEmpty() && !"null".equalsIgnoreCase(mob)) {
            c.phones.add(new Contact.CatValue("Мобильный", mob));
        }
        JSONArray biz = o.optJSONArray("businessPhones");
        if (biz != null) {
            for (int i = 0; i < biz.length(); i++) {
                String v = biz.optString(i, "").trim();
                if (!v.isEmpty()) c.phones.add(new Contact.CatValue("Рабочий", v));
            }
        }
        JSONArray home = o.optJSONArray("homePhones");
        if (home != null) {
            for (int i = 0; i < home.length(); i++) {
                String v = home.optString(i, "").trim();
                if (!v.isEmpty()) c.phones.add(new Contact.CatValue("Домашний", v));
            }
        }
        JSONArray emails = o.optJSONArray("emailAddresses");
        if (emails != null) {
            for (int i = 0; i < emails.length(); i++) {
                JSONObject em = emails.optJSONObject(i);
                if (em == null) continue;
                String addr = em.optString("address", "").trim();
                if (!addr.isEmpty()) c.emails.add(new Contact.EmailItem("Outlook", "Рабочая", addr));
            }
        }
        String comp = o.optString("companyName", "").trim();
        if (!comp.isEmpty() && !"null".equalsIgnoreCase(comp)) c.organizations.add(comp);
        String job = o.optString("jobTitle", "").trim();
        if (!job.isEmpty() && !"null".equalsIgnoreCase(job)) c.jobs.add(new Contact.TypedValue("Работа", job));
        String dept = o.optString("department", "").trim();
        if (!dept.isEmpty() && !"null".equalsIgnoreCase(dept)) c.department = dept;
        String notes = o.optString("personalNotes", "").trim();
        if (!notes.isEmpty() && !"null".equalsIgnoreCase(notes)) c.notes = notes;
        return c;
    }

    private static JSONObject buildMicrosoftContactJson(Contact c) throws Exception {
        JSONObject o = new JSONObject();
        o.put("givenName", c.firstName);
        o.put("surname", c.lastName);
        if (!c.middleName.isEmpty()) o.put("middleName", c.middleName);
        if (!c.phones.isEmpty()) {
            o.put("mobilePhone", c.phones.get(0).val);
            if (c.phones.size() > 1) {
                JSONArray extra = new JSONArray();
                for (int i = 1; i < c.phones.size(); i++) extra.put(c.phones.get(i).val);
                o.put("businessPhones", extra);
            }
        }
        if (!c.emails.isEmpty()) {
            JSONArray emails = new JSONArray();
            for (Contact.EmailItem em : c.emails) {
                if (em.val != null && !em.val.trim().isEmpty()) {
                    emails.put(new JSONObject().put("address", em.val.trim()));
                }
            }
            o.put("emailAddresses", emails);
        }
        if (!c.organizations.isEmpty()) o.put("companyName", c.organizations.get(0));
        if (!c.jobs.isEmpty()) o.put("jobTitle", c.jobs.get(0).val);
        if (!c.department.isEmpty()) o.put("department", c.department);
        if (!c.notes.isEmpty()) o.put("personalNotes", c.notes);
        return o;
    }

    private static String bearerHttpRequest(String method, String urlStr, String bearerToken, String jsonBody) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(TIMEOUT_MS);
        conn.setReadTimeout(TIMEOUT_MS);
        conn.setRequestMethod(method);
        conn.setRequestProperty("Authorization", "Bearer " + bearerToken);
        conn.setRequestProperty("Accept", "application/json");
        if (jsonBody != null) {
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            byte[] b = jsonBody.getBytes(StandardCharsets.UTF_8);
            OutputStream os = conn.getOutputStream();
            os.write(b);
            os.flush();
            os.close();
        }
        int code = conn.getResponseCode();
        InputStream is = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
        String resp = "";
        if (is != null) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
            is.close();
            resp = new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
        conn.disconnect();
        if (code < 200 || code >= 300) {
            throw new Exception("HTTP " + code + (resp.isEmpty() ? "" : (": " + resp.substring(0, Math.min(180, resp.length())))));
        }
        return resp;
    }

    private static boolean isEmptyContact(Contact c) {
        return c.firstName.isEmpty() && c.lastName.isEmpty() && c.phones.isEmpty() && c.emails.isEmpty();
    }

    private static boolean hasDuplicateMatch(List<Contact> existing, Contact cand) {
        String candName = (cand.firstName + " " + cand.lastName).trim().toLowerCase(Locale.ROOT);
        String candPhone = cand.phones.isEmpty() ? "" : digitsOnly(cand.phones.get(0).val);
        String candEmail = cand.emails.isEmpty() ? "" : cand.emails.get(0).val.trim().toLowerCase(Locale.ROOT);
        for (Contact e : existing) {
            if (!candPhone.isEmpty() && candPhone.length() >= 7) {
                for (Contact.CatValue ph : e.phones) {
                    String d = digitsOnly(ph.val);
                    if (d.length() >= 7 && (d.equals(candPhone) || d.endsWith(candPhone) || candPhone.endsWith(d))) {
                        return true;
                    }
                }
            }
            if (!candEmail.isEmpty()) {
                for (Contact.EmailItem em : e.emails) {
                    if (candEmail.equalsIgnoreCase(em.val.trim())) return true;
                }
            }
            if (!candName.isEmpty()) {
                String eName = (e.firstName + " " + e.lastName).trim().toLowerCase(Locale.ROOT);
                if (candName.equals(eName)) return true;
            }
        }
        return false;
    }

    private static String digitsOnly(String s) {
        if (s == null) return "";
        return s.replaceAll("[^0-9]", "");
    }
}
