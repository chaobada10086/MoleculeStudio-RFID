package com.lab.rfidinventory;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Local SQLite cache for MoleculeStudio reagents plus offline pending-sync queue.
 */
public final class DatabaseHelper extends SQLiteOpenHelper {
    private static final String DB_NAME = "ms_rfid_inventory.db";
    private static final int DB_VERSION = 1;
    private static DatabaseHelper instance;

    private DatabaseHelper(Context context) {
        super(context.getApplicationContext(), DB_NAME, null, DB_VERSION);
    }

    public static synchronized DatabaseHelper getInstance(Context context) {
        if (instance == null) {
            instance = new DatabaseHelper(context);
        }
        return instance;
    }

    public static String normalizeHex(String raw) {
        if (raw == null) return "";
        return raw.replaceAll("[^0-9a-fA-F]", "").toUpperCase(Locale.US);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL(
                "CREATE TABLE reagents (" +
                        "uuid TEXT PRIMARY KEY," +
                        "cas TEXT DEFAULT ''," +
                        "name_zh TEXT DEFAULT ''," +
                        "name_en TEXT DEFAULT ''," +
                        "formula TEXT DEFAULT ''," +
                        "smiles TEXT DEFAULT ''," +
                        "brand TEXT DEFAULT ''," +
                        "supplier TEXT DEFAULT ''," +
                        "purity TEXT DEFAULT ''," +
                        "spec TEXT DEFAULT ''," +
                        "quantity TEXT DEFAULT '1'," +
                        "location TEXT DEFAULT ''," +
                        "status TEXT DEFAULT '在库'," +
                        "epc_hex TEXT DEFAULT ''," +
                        "short_code TEXT DEFAULT ''," +
                        "tid_hex TEXT DEFAULT ''," +
                        "batch_no TEXT DEFAULT ''," +
                        "creator TEXT DEFAULT ''," +
                        "notes TEXT DEFAULT ''," +
                        "created_date TEXT DEFAULT ''," +
                        "updated_at TEXT DEFAULT ''," +
                        "pending_sync INTEGER DEFAULT 0" +
                        ")"
        );
        db.execSQL("CREATE INDEX idx_reagents_epc ON reagents(epc_hex)");
        db.execSQL("CREATE INDEX idx_reagents_cas ON reagents(cas)");
        db.execSQL("CREATE INDEX idx_reagents_loc ON reagents(location)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        db.execSQL("DROP TABLE IF EXISTS reagents");
        onCreate(db);
    }

    public synchronized void upsertLocal(ItemRecord item) {
        if (item.uuid == null || item.uuid.trim().length() == 0) {
            item.uuid = UUID.randomUUID().toString().replace("-", "").substring(0, 24);
        }
        SQLiteDatabase db = getWritableDatabase();
        db.insertWithOnConflict("reagents", null, toValues(item), SQLiteDatabase.CONFLICT_REPLACE);
    }

    public synchronized void replaceSyncedCache(List<ItemRecord> remoteItems) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            // Keep any unsynced local records intact; replace all already-synced rows
            db.delete("reagents", "pending_sync = 0", null);
            for (ItemRecord r : remoteItems) {
                r.pendingSync = false;
                // Do not overwrite a record that has newer local pending changes
                Cursor c = db.rawQuery("SELECT pending_sync FROM reagents WHERE uuid = ?", new String[]{r.uuid});
                boolean hasPending = false;
                if (c != null) {
                    try {
                        if (c.moveToFirst() && c.getInt(0) == 1) hasPending = true;
                    } finally {
                        c.close();
                    }
                }
                if (!hasPending) {
                    db.insertWithOnConflict("reagents", null, toValues(r), SQLiteDatabase.CONFLICT_REPLACE);
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public synchronized void deleteLocal(String uuid) {
        if (uuid == null || uuid.length() == 0) return;
        getWritableDatabase().delete("reagents", "uuid = ?", new String[]{uuid});
    }

    public synchronized ItemRecord findByUuid(String uuid) {
        if (uuid == null || uuid.length() == 0) return null;
        Cursor c = getReadableDatabase().rawQuery("SELECT * FROM reagents WHERE uuid = ? LIMIT 1", new String[]{uuid});
        try {
            if (c.moveToFirst()) return fromCursor(c);
            return null;
        } finally {
            c.close();
        }
    }

    public synchronized ItemRecord findByEpc(String epc) {
        String clean = normalizeHex(epc);
        if (clean.length() == 0) return null;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT * FROM reagents WHERE epc_hex = ? OR tid_hex = ? OR short_code = ? LIMIT 1",
                new String[]{clean, clean, epc.trim()}
        );
        try {
            if (c.moveToFirst()) return fromCursor(c);
            return null;
        } finally {
            c.close();
        }
    }

    public synchronized List<ItemRecord> listPendingSync() {
        List<ItemRecord> out = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery("SELECT * FROM reagents WHERE pending_sync = 1 ORDER BY updated_at ASC", null);
        try {
            while (c.moveToNext()) out.add(fromCursor(c));
        } finally {
            c.close();
        }
        return out;
    }

    public synchronized int countPendingSync() {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM reagents WHERE pending_sync = 1", null);
        try {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } finally {
            c.close();
        }
    }

    public synchronized int countAll() {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM reagents", null);
        try {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } finally {
            c.close();
        }
    }

    public synchronized List<ItemRecord> search(String query, String locationFilter, int limit) {
        List<String> where = new ArrayList<>();
        List<String> args = new ArrayList<>();
        if (query != null && query.trim().length() > 0) {
            String like = "%" + query.trim() + "%";
            where.add("(cas LIKE ? OR name_zh LIKE ? OR name_en LIKE ? OR epc_hex LIKE ? OR short_code LIKE ? OR brand LIKE ? OR location LIKE ? OR notes LIKE ?)");
            for (int i = 0; i < 8; i++) args.add(like);
        }
        if (locationFilter != null && locationFilter.trim().length() > 0) {
            where.add("location = ?");
            args.add(locationFilter.trim());
        }
        String sql = "SELECT * FROM reagents";
        if (!where.isEmpty()) {
            StringBuilder sb = new StringBuilder(sql).append(" WHERE ");
            for (int i = 0; i < where.size(); i++) {
                if (i > 0) sb.append(" AND ");
                sb.append(where.get(i));
            }
            sql = sb.toString();
        }
        sql += " ORDER BY pending_sync DESC, updated_at DESC, created_date DESC LIMIT " + Math.max(1, limit);
        List<ItemRecord> out = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(sql, args.toArray(new String[0]));
        try {
            while (c.moveToNext()) out.add(fromCursor(c));
        } finally {
            c.close();
        }
        return out;
    }

    public synchronized List<String> listKnownLocations() {
        Set<String> set = new LinkedHashSet<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT DISTINCT location FROM reagents WHERE location IS NOT NULL AND TRIM(location) != '' ORDER BY location ASC",
                null
        );
        try {
            while (c.moveToNext()) {
                String loc = c.getString(0);
                if (loc != null && loc.trim().length() > 0) set.add(loc.trim());
            }
        } finally {
            c.close();
        }
        for (String preset : CodingCatalog.DEFAULT_LOCATIONS) {
            set.add(preset);
        }
        return new ArrayList<>(set);
    }

    public synchronized List<String> listDistinctValues(String fieldKey) {
        String col = null;
        if ("location".equals(fieldKey)) col = "location";
        else if ("spec".equals(fieldKey)) col = "spec";
        else if ("purity".equals(fieldKey)) col = "purity";
        else if ("brand".equals(fieldKey)) col = "brand";
        else if ("supplier".equals(fieldKey)) col = "supplier";
        if (col == null) return new ArrayList<>();
        Set<String> set = new LinkedHashSet<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT DISTINCT " + col + " FROM reagents WHERE " + col + " IS NOT NULL AND TRIM(" + col + ") != '' ORDER BY " + col + " ASC LIMIT 60",
                null
        );
        try {
            while (c.moveToNext()) {
                String v = c.getString(0);
                if (v != null && v.trim().length() > 0) set.add(v.trim());
            }
        } finally {
            c.close();
        }
        return new ArrayList<>(set);
    }

    public synchronized List<ItemRecord> listExpectedAtLocation(String targetLocation) {
        String loc = targetLocation == null ? "" : targetLocation.trim();
        List<ItemRecord> out = new ArrayList<>();
        Cursor c;
        if (loc.length() == 0) {
            c = getReadableDatabase().rawQuery(
                    "SELECT * FROM reagents WHERE status = '在库' AND epc_hex != ''",
                    null
            );
        } else {
            String locLow = loc.toLowerCase(Locale.US);
            c = getReadableDatabase().rawQuery(
                    "SELECT * FROM reagents WHERE status = '在库' AND epc_hex != '' AND (LOWER(TRIM(location)) = ? OR LOWER(TRIM(location)) LIKE ?)",
                    new String[]{locLow, locLow + "/%"}
            );
        }
        try {
            while (c.moveToNext()) out.add(fromCursor(c));
        } finally {
            c.close();
        }
        return out;
    }

    private static ContentValues toValues(ItemRecord r) {
        ContentValues v = new ContentValues();
        v.put("uuid", r.uuid);
        v.put("cas", safe(r.cas));
        v.put("name_zh", safe(r.nameZh));
        v.put("name_en", safe(r.nameEn));
        v.put("formula", safe(r.formula));
        v.put("smiles", safe(r.smiles));
        v.put("brand", safe(r.brand));
        v.put("supplier", safe(r.supplier));
        v.put("purity", safe(r.purity));
        v.put("spec", safe(r.spec));
        v.put("quantity", safe(r.quantity));
        v.put("location", safe(r.location));
        v.put("status", safe(r.status));
        v.put("epc_hex", normalizeHex(r.epcHex));
        v.put("short_code", safe(r.shortCode));
        v.put("tid_hex", normalizeHex(r.tidHex));
        v.put("batch_no", safe(r.batchNo));
        v.put("creator", safe(r.creator));
        v.put("notes", safe(r.notes));
        v.put("created_date", safe(r.createdDate));
        v.put("updated_at", safe(r.updatedAt));
        v.put("pending_sync", r.pendingSync ? 1 : 0);
        return v;
    }

    private static ItemRecord fromCursor(Cursor c) {
        ItemRecord r = new ItemRecord();
        r.uuid = c.getString(c.getColumnIndex("uuid"));
        r.cas = c.getString(c.getColumnIndex("cas"));
        r.nameZh = c.getString(c.getColumnIndex("name_zh"));
        r.nameEn = c.getString(c.getColumnIndex("name_en"));
        r.formula = c.getString(c.getColumnIndex("formula"));
        r.smiles = c.getString(c.getColumnIndex("smiles"));
        r.brand = c.getString(c.getColumnIndex("brand"));
        r.supplier = c.getString(c.getColumnIndex("supplier"));
        r.purity = c.getString(c.getColumnIndex("purity"));
        r.spec = c.getString(c.getColumnIndex("spec"));
        r.quantity = c.getString(c.getColumnIndex("quantity"));
        r.location = c.getString(c.getColumnIndex("location"));
        r.status = c.getString(c.getColumnIndex("status"));
        r.epcHex = c.getString(c.getColumnIndex("epc_hex"));
        r.shortCode = c.getString(c.getColumnIndex("short_code"));
        r.tidHex = c.getString(c.getColumnIndex("tid_hex"));
        r.batchNo = c.getString(c.getColumnIndex("batch_no"));
        r.creator = c.getString(c.getColumnIndex("creator"));
        r.notes = c.getString(c.getColumnIndex("notes"));
        r.createdDate = c.getString(c.getColumnIndex("created_date"));
        r.updatedAt = c.getString(c.getColumnIndex("updated_at"));
        r.pendingSync = c.getInt(c.getColumnIndex("pending_sync")) == 1;
        return r;
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }
}
