package com.lab.rfidinventory;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import java.util.UUID;

public final class AppSettings {
    private static final String FILE = "ms_rfid_settings";
    private final SharedPreferences prefs;

    public AppSettings(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public String getMemberId() {
        String id = prefs.getString("member_id", "");
        if (id == null || id.length() == 0) {
            id = "uhf_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
            prefs.edit().putString("member_id", id).apply();
        }
        return id;
    }

    public String getMemberName() {
        String name = prefs.getString("member_name", "");
        if (name == null || name.trim().length() == 0) {
            String model = Build.MODEL == null ? "Android6" : Build.MODEL.trim();
            return "UHF手持机(" + model + ")";
        }
        return name.trim();
    }

    public void setMemberName(String name) {
        prefs.edit().putString("member_name", name == null ? "" : name.trim()).apply();
    }

    public String getServerUrl() {
        return prefs.getString("server_url", "");
    }

    public void setServerUrl(String url) {
        String clean = normalizeUrl(url);
        prefs.edit().putString("server_url", clean).apply();
    }

    public static String normalizeUrl(String url) {
        if (url == null) return "";
        String s = url.trim();
        if (s.length() == 0) return "";
        if (!s.startsWith("http://") && !s.startsWith("https://")) {
            s = "http://" + s;
        }
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }

    public String getPin() {
        return prefs.getString("pin", "");
    }

    public void setPin(String pin) {
        prefs.edit().putString("pin", pin == null ? "" : pin.trim()).apply();
    }

    public String getActiveLibId() {
        return prefs.getString("active_lib_id", "");
    }

    public String getActiveLibName() {
        return prefs.getString("active_lib_name", "");
    }

    public void setActiveLib(String id, String name) {
        prefs.edit()
                .putString("active_lib_id", id == null ? "" : id.trim())
                .putString("active_lib_name", name == null ? "" : name.trim())
                .apply();
    }

    public String getLastLocation() {
        return prefs.getString("last_location", "");
    }

    public void setLastLocation(String loc) {
        prefs.edit().putString("last_location", loc == null ? "" : loc.trim()).apply();
    }

    public int getModuleType() {
        int v = prefs.getInt("module_type", 1);
        if (v == 2) {
            prefs.edit().putInt("module_type", 1).apply();
            return 1;
        }
        return v;
    }

    public int getReadPower() {
        return prefs.getInt("read_power", 26);
    }

    public int getLocatePower() {
        return prefs.getInt("locate_power", 30);
    }

    public int getWritePower() {
        return prefs.getInt("write_power", getReadPower());
    }

    public int getInventoryPower() {
        return prefs.getInt("inventory_power", 10);
    }

    public long getLastSyncAt() {
        return prefs.getLong("last_sync_at", 0L);
    }

    public void setLastSyncAt(long ts) {
        prefs.edit().putLong("last_sync_at", ts).apply();
    }

    public String getUiSettingsJson() {
        return prefs.getString("ui_settings_json", "");
    }

    public void setUiSettingsJson(String json) {
        prefs.edit().putString("ui_settings_json", json == null ? "" : json).apply();
    }

    public String getCodebooksJson() {
        return prefs.getString("rfid_codebooks_json", "");
    }

    public void setCodebooksJson(String json) {
        prefs.edit().putString("rfid_codebooks_json", json == null ? "" : json).apply();
    }

    public void saveUhfSettings(int moduleType, int readPower, int locatePower, int writePower, int inventoryPower) {
        prefs.edit()
                .putInt("module_type", moduleType)
                .putInt("read_power", clampPower(readPower))
                .putInt("locate_power", clampPower(locatePower))
                .putInt("write_power", clampPower(writePower))
                .putInt("inventory_power", clampPower(inventoryPower))
                .apply();
    }

    private static int clampPower(int p) {
        if (p < 5) return 5;
        if (p > 30) return 30;
        return p;
    }
}
