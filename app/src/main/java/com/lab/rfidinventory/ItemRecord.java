package com.lab.rfidinventory;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Reagent inventory record aligned with MoleculeStudio database_service.py schema.
 */
public final class ItemRecord {
    public String uuid = "";
    public String cas = "";
    public String nameZh = "";
    public String nameEn = "";
    public String formula = "";
    public String smiles = "";
    public String brand = "";
    public String supplier = "";
    public String category = "";
    public String purity = "";
    public String spec = "";
    public String quantity = "1";
    public String location = "";
    public String status = "在库";
    public String epcHex = "";
    public String shortCode = "";
    public String tidHex = "";
    public String batchNo = "";
    public String expiryDate = "";
    public String price = "";
    public String barcode = "";
    public String creator = "";
    public String notes = "";
    public String createdDate = "";
    public String updatedAt = "";
    public boolean pendingSync = false;

    public String displayName() {
        if (nameZh != null && nameZh.trim().length() > 0) return nameZh.trim();
        if (nameEn != null && nameEn.trim().length() > 0) return nameEn.trim();
        if (cas != null && cas.trim().length() > 0) return "CAS " + cas.trim();
        if (shortCode != null && shortCode.trim().length() > 0) return shortCode.trim();
        return epcHex;
    }

    public String subtitle() {
        StringBuilder sb = new StringBuilder();
        if (cas != null && cas.length() > 0) sb.append("CAS ").append(cas);
        if (spec != null && spec.length() > 0) {
            if (sb.length() > 0) sb.append(" | ");
            sb.append(spec);
        }
        if (brand != null && brand.length() > 0) {
            if (sb.length() > 0) sb.append(" | ");
            sb.append(brand);
        }
        if (location != null && location.length() > 0) {
            if (sb.length() > 0) sb.append(" | ");
            sb.append(location);
        }
        if (status != null && status.length() > 0 && !"在库".equals(status)) {
            if (sb.length() > 0) sb.append(" | ");
            sb.append("[").append(status).append("]");
        }
        if (pendingSync) {
            if (sb.length() > 0) sb.append(" ");
            sb.append("(待同步)");
        }
        return sb.toString();
    }

    public static ItemRecord fromJson(JSONObject o) {
        ItemRecord r = new ItemRecord();
        if (o == null) return r;
        r.uuid = o.optString("uuid", "");
        r.cas = o.optString("cas", "");
        r.nameZh = o.optString("name_zh", "");
        r.nameEn = o.optString("name_en", "");
        r.formula = o.optString("formula", "");
        r.smiles = o.optString("smiles", "");
        r.brand = o.optString("brand", "");
        r.supplier = o.optString("supplier", "");
        r.category = o.optString("category", "");
        r.purity = o.optString("purity", "");
        r.spec = o.optString("spec", "");
        r.quantity = o.optString("quantity", "1");
        r.location = o.optString("location", "");
        r.status = o.optString("status", "在库");
        r.epcHex = DatabaseHelper.normalizeHex(o.optString("epc_hex", ""));
        r.shortCode = o.optString("short_code", "");
        r.tidHex = DatabaseHelper.normalizeHex(o.optString("tid_hex", ""));
        r.batchNo = o.optString("batch_no", "");
        r.expiryDate = o.optString("expiry_date", "");
        r.price = o.optString("price", "");
        r.barcode = o.optString("barcode", "");
        r.creator = o.optString("creator", "");
        r.notes = o.optString("notes", "");
        r.createdDate = o.optString("created_date", "");
        r.updatedAt = o.optString("updated_at", "");
        r.pendingSync = false;
        return r;
    }

    public JSONObject toUpsertJson() throws JSONException {
        JSONObject o = new JSONObject();
        if (uuid != null && uuid.length() > 0) o.put("uuid", uuid);
        o.put("cas", safe(cas));
        o.put("name_zh", safe(nameZh));
        o.put("name_en", safe(nameEn));
        if (smiles != null && smiles.length() > 0) o.put("smiles", smiles);
        o.put("brand", safe(brand));
        o.put("supplier", safe(supplier));
        if (category != null && category.length() > 0) o.put("category", safe(category));
        o.put("purity", safe(purity));
        o.put("spec", safe(spec));
        o.put("quantity", (quantity == null || quantity.trim().length() == 0) ? "1" : quantity.trim());
        o.put("location", safe(location));
        o.put("status", (status == null || status.trim().length() == 0) ? "在库" : status.trim());
        o.put("epc_hex", DatabaseHelper.normalizeHex(epcHex));
        if (shortCode != null && shortCode.length() > 0) o.put("short_code", shortCode);
        if (tidHex != null && tidHex.length() > 0) o.put("tid_hex", DatabaseHelper.normalizeHex(tidHex));
        o.put("batch_no", safe(batchNo));
        if (expiryDate != null && expiryDate.length() > 0) o.put("expiry_date", safe(expiryDate));
        if (price != null && price.length() > 0) o.put("price", safe(price));
        if (barcode != null && barcode.length() > 0) o.put("barcode", safe(barcode));
        o.put("creator", safe(creator));
        o.put("notes", safe(notes));
        if (createdDate != null && createdDate.length() > 0) o.put("created_date", createdDate);
        return o;
    }

    private static String safe(String s) {
        return s == null ? "" : s.trim();
    }
}
