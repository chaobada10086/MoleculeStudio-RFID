package com.lab.rfidinventory;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Direct LAN HTTP + UDP Discovery client for MoleculeStudio database_service.py (default port 18680).
 * Uses only standard Java 8 / Android API 21+ networking classes for rock-solid Android 6.0 compatibility.
 */
public final class MoleculeStudioClient {

    public static final int WEB_UDP_DISCOVERY_PORT = 18681;
    private static final String UDP_MAGIC = "MSDB_DISCOVER_V1";
    private static final String UDP_OFFER_PREFIX = "MSDB_WEB_OFFER_V1:";

    private final AppSettings settings;

    public MoleculeStudioClient(AppSettings settings) {
        this.settings = settings;
    }

    public static final class DiscoveredHost {
        public String ip = "";
        public int port = 18680;
        public String hostname = "";
        public String owner = "";
        public boolean hasPin = false;
        public int libraryCount = 0;
        public String libraryNames = "";

        public String url() {
            return "http://" + ip + ":" + port;
        }

        @Override
        public String toString() {
            String who = owner.length() > 0 ? owner : hostname;
            String libs = libraryNames.length() > 0 ? " [" + libraryNames + "]" : "";
            return who + " (" + ip + ":" + port + ")" + libs;
        }
    }

    public static final class ClientStatus {
        public boolean authorized;
        public boolean canEdit;
        public boolean canExport;
        public boolean hasPin;
        public boolean lanEnabled;
        public boolean lanReadonly;
        public String memberStatus = "";
        public String error = "";
        public String lanUrl = "";
        public String username = "";
    }

    public static final class LibraryInfo {
        public String id = "";
        public String name = "";
        public String kind = "";
        public String mode = "";

        @Override
        public String toString() {
            return name + " (" + id + ")";
        }
    }

    public static final class CasInfo {
        public String cas = "";
        public String nameZh = "";
        public String nameEn = "";
        public String smiles = "";
        public String formula = "";
        public double mw = 0.0;
        public String source = "";
    }

    public static final class AuditResult {
        public String targetLocation = "";
        public int scannedCount = 0;
        public boolean fromServer = false;
        public final List<ItemRecord> matched = new ArrayList<>();
        public final List<ItemRecord> missing = new ArrayList<>();
        public final List<ItemRecord> misplaced = new ArrayList<>();
        public final List<String> unknownEpcs = new ArrayList<>();
    }

    public static final class SyncSummary {
        public int pushedCount;
        public int pulledCount;
        public int failedPushCount;
        public String lastPushError = "";
    }

    public static final class AllocatedEpc {
        public String epcHex = "";
        public String shortCode = "";
        public int brandCode = 0;
        public int locationCode = 0;
        public int bottleSeq = 1;
    }

    /**
     * Broadcast UDP MSDB_DISCOVER_V1 to port 18681 to auto-discover MoleculeStudio instances on the LAN.
     */
    public List<DiscoveredHost> discoverLanHosts(int timeoutMs) {
        Map<String, DiscoveredHost> found = new LinkedHashMap<>();
        DatagramSocket socket = null;
        try {
            socket = new DatagramSocket();
            socket.setBroadcast(true);
            socket.setSoTimeout(350);
            byte[] probe = UDP_MAGIC.getBytes("UTF-8");
            DatagramPacket sendPkt = new DatagramPacket(
                    probe, probe.length, InetAddress.getByName("255.255.255.255"), WEB_UDP_DISCOVERY_PORT
            );
            socket.send(sendPkt);

            long deadline = System.currentTimeMillis() + Math.max(500, timeoutMs);
            byte[] buf = new byte[4096];
            while (System.currentTimeMillis() < deadline) {
                DatagramPacket recv = new DatagramPacket(buf, buf.length);
                try {
                    socket.receive(recv);
                    String msg = new String(recv.getData(), 0, recv.getLength(), "UTF-8");
                    if (msg.startsWith(UDP_OFFER_PREFIX)) {
                        String jsonStr = msg.substring(UDP_OFFER_PREFIX.length());
                        JSONObject o = new JSONObject(jsonStr);
                        DiscoveredHost h = new DiscoveredHost();
                        h.ip = o.optString("ip", recv.getAddress().getHostAddress());
                        h.port = o.optInt("port", 18680);
                        h.hostname = o.optString("hostname", "");
                        h.owner = o.optString("owner", "");
                        h.hasPin = o.optBoolean("has_pin", false);
                        h.libraryCount = o.optInt("library_count", 0);
                        JSONArray names = o.optJSONArray("library_names");
                        if (names != null && names.length() > 0) {
                            StringBuilder sb = new StringBuilder();
                            for (int i = 0; i < names.length(); i++) {
                                if (i > 0) sb.append(", ");
                                sb.append(names.optString(i, ""));
                            }
                            h.libraryNames = sb.toString();
                        }
                        found.put(h.url(), h);
                    }
                } catch (SocketTimeoutException ignored) {
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (socket != null) {
                try {
                    socket.close();
                } catch (Exception ignored) {
                }
            }
        }
        return new ArrayList<>(found.values());
    }

    public JSONObject checkHealth(String baseUrl) throws Exception {
        return httpGetJson(AppSettings.normalizeUrl(baseUrl) + "/api/health", 3500);
    }

    public ClientStatus getClientInfo() throws Exception {
        String base = requireServerUrl();
        JSONObject o = httpGetJson(base + "/api/client_info", 4500);
        ClientStatus st = new ClientStatus();
        st.authorized = o.optBoolean("authorized", false);
        st.canEdit = o.optBoolean("can_edit", false);
        st.canExport = o.optBoolean("can_export", false);
        st.hasPin = o.optBoolean("has_pin", false);
        st.lanEnabled = o.optBoolean("lan_enabled", true);
        st.lanReadonly = o.optBoolean("lan_readonly", false);
        st.memberStatus = o.optString("member_status", "");
        st.error = o.optString("error", "");
        st.lanUrl = o.optString("lan_url", base);
        st.username = o.optString("username", "");
        return st;
    }

    public JSONObject joinWithPin(String pin) throws Exception {
        String base = requireServerUrl();
        JSONObject req = new JSONObject();
        req.put("pin", pin == null ? "" : pin.trim());
        req.put("member_id", settings.getMemberId());
        req.put("member_name", settings.getMemberName());
        return httpPostJson(base + "/api/join_with_pin", req, 6000);
    }

    public JSONObject requestJoin() throws Exception {
        String base = requireServerUrl();
        JSONObject req = new JSONObject();
        req.put("member_id", settings.getMemberId());
        req.put("member_name", settings.getMemberName());
        return httpPostJson(base + "/api/join_request", req, 6000);
    }

    public List<LibraryInfo> fetchReagentLibraries() throws Exception {
        JSONObject req = new JSONObject();
        req.put("op", "get_registry");
        JSONObject resp = rpc(req, 6000);
        JSONObject reg = resp.optJSONObject("registry");
        List<LibraryInfo> out = new ArrayList<>();
        if (reg == null) return out;
        String activeId = reg.optString("active_reagent_lib_id", "");
        JSONArray libs = reg.optJSONArray("libraries");
        if (libs != null) {
            for (int i = 0; i < libs.length(); i++) {
                JSONObject lo = libs.optJSONObject(i);
                if (lo == null) continue;
                if (!"reagent".equals(lo.optString("kind", ""))) continue;
                LibraryInfo info = new LibraryInfo();
                info.id = lo.optString("id", "");
                info.name = lo.optString("name", info.id);
                info.kind = "reagent";
                info.mode = lo.optString("mode", "local");
                out.add(info);
            }
        }
        // Auto-select active reagent library if none saved yet
        if (settings.getActiveLibId().length() == 0 && !out.isEmpty()) {
            LibraryInfo chosen = out.get(0);
            for (LibraryInfo li : out) {
                if (li.id.equals(activeId)) {
                    chosen = li;
                    break;
                }
            }
            settings.setActiveLib(chosen.id, chosen.name);
        }
        return out;
    }

    public CasInfo lookupCas(String cas) throws Exception {
        JSONObject req = new JSONObject();
        req.put("op", "lookup_cas");
        req.put("cas", cas == null ? "" : cas.trim());
        String libId = settings.getActiveLibId();
        if (libId.length() > 0) req.put("lib_id", libId);
        JSONObject resp = rpc(req, 6000);
        CasInfo info = new CasInfo();
        info.cas = resp.optString("cas", cas);
        info.nameZh = resp.optString("name_zh", "");
        info.nameEn = resp.optString("name_en", "");
        info.smiles = resp.optString("smiles", "");
        info.formula = resp.optString("formula", "");
        info.mw = resp.optDouble("mw", 0.0);
        info.source = resp.optString("source", "");
        return info;
    }

    public List<ItemRecord> searchReagents(String text, String location, String status, int limit) throws Exception {
        String libId = requireLibId();
        JSONObject req = new JSONObject();
        req.put("op", "search_reagents");
        req.put("lib_id", libId);
        req.put("text", text == null ? "" : text.trim());
        req.put("location", location == null ? "" : location.trim());
        req.put("status", status == null ? "" : status.trim());
        req.put("limit", limit);
        JSONObject resp = rpc(req, 12000);
        List<ItemRecord> out = new ArrayList<>();
        JSONArray arr = resp.optJSONArray("items");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) out.add(ItemRecord.fromJson(o));
            }
        }
        return out;
    }

    public ItemRecord upsertReagent(ItemRecord item) throws Exception {
        String libId = requireLibId();
        JSONObject req = new JSONObject();
        req.put("op", "upsert_reagent");
        req.put("lib_id", libId);
        req.put("actor", settings.getMemberName());
        req.put("data", item.toUpsertJson());
        JSONObject resp = rpc(req, 10000);
        JSONObject cb = resp.optJSONObject("rfid_codebooks");
        if (cb != null) {
            settings.setCodebooksJson(cb.toString());
        }
        JSONObject saved = resp.optJSONObject("item");
        if (saved != null) {
            return ItemRecord.fromJson(saved);
        }
        item.pendingSync = false;
        return item;
    }

    public AllocatedEpc allocateRfid128Epc(String cas, String brand, String location, String spec) throws Exception {
        String libId = requireLibId();
        JSONObject req = new JSONObject();
        req.put("op", "allocate_rfid_128_epc");
        req.put("lib_id", libId);
        req.put("cas", cas == null ? "" : cas.trim());
        req.put("brand", brand == null ? "" : brand.trim());
        req.put("location", location == null ? "" : location.trim());
        req.put("spec", spec == null ? "" : spec.trim());
        JSONObject resp = rpc(req, 8000);
        JSONObject cb = resp.optJSONObject("rfid_codebooks");
        if (cb != null) {
            settings.setCodebooksJson(cb.toString());
        }
        AllocatedEpc out = new AllocatedEpc();
        out.epcHex = DatabaseHelper.normalizeHex(resp.optString("epc_hex", ""));
        out.shortCode = resp.optString("short_code", "");
        out.brandCode = resp.optInt("brand_code", 0);
        out.locationCode = resp.optInt("location_code", 0);
        out.bottleSeq = resp.optInt("bottle_seq", 1);
        return out;
    }

    public void deleteReagent(String uuid) throws Exception {
        String libId = requireLibId();
        JSONObject req = new JSONObject();
        req.put("op", "delete_reagent");
        req.put("lib_id", libId);
        req.put("actor", settings.getMemberName());
        req.put("uuid", uuid);
        rpc(req, 8000);
    }

    public AuditResult uhfAudit(List<String> scannedEpcs, String targetLocation) throws Exception {
        String libId = requireLibId();
        JSONObject req = new JSONObject();
        req.put("op", "uhf_audit");
        req.put("lib_id", libId);
        req.put("target_location", targetLocation == null ? "" : targetLocation.trim());
        JSONArray epcs = new JSONArray();
        for (String e : scannedEpcs) epcs.put(e);
        req.put("epcs", epcs);

        JSONObject resp = rpc(req, 12000);
        AuditResult res = new AuditResult();
        res.fromServer = true;
        res.targetLocation = resp.optString("target_location", targetLocation);
        res.scannedCount = resp.optInt("scanned_count", scannedEpcs.size());
        parseItemArray(resp.optJSONArray("matched"), res.matched);
        parseItemArray(resp.optJSONArray("missing"), res.missing);
        parseItemArray(resp.optJSONArray("misplaced"), res.misplaced);
        JSONArray unk = resp.optJSONArray("unknown");
        if (unk != null) {
            for (int i = 0; i < unk.length(); i++) {
                JSONObject uo = unk.optJSONObject(i);
                if (uo != null) {
                    String hex = uo.optString("epc_hex", "");
                    if (hex.length() > 0) res.unknownEpcs.add(hex);
                }
            }
        }
        return res;
    }

    public int uhfFixLocations(List<String> uuids, String newLocation) throws Exception {
        String libId = requireLibId();
        JSONObject req = new JSONObject();
        req.put("op", "uhf_fix_locations");
        req.put("lib_id", libId);
        req.put("actor", settings.getMemberName());
        req.put("location", newLocation == null ? "" : newLocation.trim());
        JSONArray arr = new JSONArray();
        for (String u : uuids) arr.put(u);
        req.put("uuids", arr);
        JSONObject resp = rpc(req, 10000);
        return resp.optInt("updated", uuids.size());
    }

    public SyncSummary syncWithServer(DatabaseHelper db) throws Exception {
        SyncSummary summary = new SyncSummary();
        // Ensure we have an active reagent library ID
        if (settings.getActiveLibId().length() == 0) {
            fetchReagentLibraries();
        }
        // 1. Push local pending offline records first
        List<ItemRecord> pending = db.listPendingSync();
        for (ItemRecord item : pending) {
            try {
                ItemRecord saved = upsertReagent(item);
                if (!saved.uuid.equals(item.uuid)) {
                    db.deleteLocal(item.uuid);
                }
                saved.pendingSync = false;
                db.upsertLocal(saved);
                summary.pushedCount++;
            } catch (Exception e) {
                summary.failedPushCount++;
                summary.lastPushError = e.getMessage();
            }
        }
        // 2. Pull latest inventory snapshot into local SQLite cache
        List<ItemRecord> remote = searchReagents("", "", "", 5000);
        db.replaceSyncedCache(remote);
        summary.pulledCount = remote.size();
        // 3. Also pull latest ui_settings (intake_fields, presets, location_tree) from MoleculeStudio
        try {
            fetchUiSettings();
        } catch (Exception ignored) {
        }
        settings.setLastSyncAt(System.currentTimeMillis());
        return summary;
    }

    public JSONObject fetchUiSettings() throws Exception {
        JSONObject req = new JSONObject();
        req.put("op", "get_ui_settings");
        JSONObject resp = rpc(req, 6000);
        JSONObject cb = resp.optJSONObject("rfid_codebooks");
        if (cb != null) {
            settings.setCodebooksJson(cb.toString());
        }
        JSONObject ui = resp.optJSONObject("ui_settings");
        if (ui != null) {
            settings.setUiSettingsJson(ui.toString());
            return ui;
        }
        return new JSONObject();
    }

    private static void parseItemArray(JSONArray arr, List<ItemRecord> dest) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null) dest.add(ItemRecord.fromJson(o));
        }
    }

    private String requireServerUrl() throws Exception {
        String base = settings.getServerUrl();
        if (base == null || base.trim().length() == 0) {
            throw new Exception("尚未连接 MoleculeStudio 主机，请先在「连接 MoleculeStudio」中配置地址");
        }
        return base;
    }

    private String requireLibId() throws Exception {
        String id = settings.getActiveLibId();
        if (id == null || id.trim().length() == 0) {
            fetchReagentLibraries();
            id = settings.getActiveLibId();
        }
        if (id == null || id.trim().length() == 0) {
            throw new Exception("MoleculeStudio 主机上尚未创建试剂库");
        }
        return id;
    }

    private JSONObject rpc(JSONObject payload, int timeoutMs) throws Exception {
        String base = requireServerUrl();
        return httpPostJson(base + "/api/rpc", payload, timeoutMs);
    }

    private JSONObject httpGetJson(String urlStr, int timeoutMs) throws Exception {
        HttpURLConnection conn = openConn(urlStr, "GET", timeoutMs);
        try {
            return readJsonResponse(conn);
        } finally {
            conn.disconnect();
        }
    }

    private JSONObject httpPostJson(String urlStr, JSONObject body, int timeoutMs) throws Exception {
        HttpURLConnection conn = openConn(urlStr, "POST", timeoutMs);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        byte[] bytes = body.toString().getBytes("UTF-8");
        conn.setFixedLengthStreamingMode(bytes.length);
        try {
            OutputStream os = conn.getOutputStream();
            os.write(bytes);
            os.flush();
            os.close();
            return readJsonResponse(conn);
        } finally {
            conn.disconnect();
        }
    }

    private HttpURLConnection openConn(String urlStr, String method, int timeoutMs) throws Exception {
        URL url = new URL(urlStr);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(timeoutMs);
        conn.setReadTimeout(timeoutMs);
        conn.setUseCaches(false);
        conn.setRequestProperty("X-MS-Member-Id", URLEncoder.encode(settings.getMemberId(), "UTF-8"));
        conn.setRequestProperty("X-MS-Member-Name", URLEncoder.encode(settings.getMemberName(), "UTF-8"));
        String pin = settings.getPin();
        if (pin != null && pin.length() > 0) {
            conn.setRequestProperty("X-MS-Web-Password", URLEncoder.encode(pin, "UTF-8"));
        }
        return conn;
    }

    private JSONObject readJsonResponse(HttpURLConnection conn) throws Exception {
        int code = conn.getResponseCode();
        InputStream is = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
        String text = readStream(is);
        JSONObject obj;
        try {
            obj = text.trim().length() > 0 ? new JSONObject(text) : new JSONObject();
        } catch (Exception e) {
            throw new Exception("HTTP " + code + ": " + text);
        }
        if (code >= 200 && code < 300 && obj.optBoolean("ok", true)) {
            return obj;
        }
        String err = obj.optString("error", "");
        if ("JOIN_REQUIRED".equals(err)) {
            throw new Exception("尚未通过主机验证，请先输入 4 位访问密码或申请主机同意");
        }
        if ("PENDING_APPROVAL".equals(err)) {
            throw new Exception("已发送加入申请，请在电脑端 MoleculeStudio 中点击「同意」");
        }
        if (err.length() == 0) err = "请求失败 (HTTP " + code + ")";
        throw new Exception(err);
    }

    private static String readStream(InputStream is) throws Exception {
        if (is == null) return "";
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = is.read(buf)) >= 0) {
            baos.write(buf, 0, n);
        }
        is.close();
        return new String(baos.toByteArray(), "UTF-8");
    }
}
