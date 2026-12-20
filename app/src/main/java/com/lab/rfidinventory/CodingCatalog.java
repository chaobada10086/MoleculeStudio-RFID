package com.lab.rfidinventory;

import org.json.JSONObject;

import java.util.Iterator;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * CAS check-digit validation and 128-bit structured UHF chemical EPC codec (MS128).
 *
 * 128-bit EPC layout (16 bytes = 32 hex chars, designed for 128-bit UHF stickers such as KU7):
 *   [0..1]   0x4D53 ('MS' magic header)
 *   [2..6]   cas_digits    (uint40, up to 10-digit CAS incl. check digit, 0 = none)
 *   [7..8]   (brand_code: 12-bit 0..4095) << 4 | (unit_code: 4-bit 0..15)
 *   [9..10]  location_code (uint16, 0..65535)
 *   [11..12] spec_val_x10  (uint16, 0..65535 -> 0.0..6553.5)
 *   [13]     bottle_seq    (uint8, 1..255 disambiguator for identical bottles)
 *   [14..15] CRC-16/CCITT-FALSE over bytes 0..13
 */
public final class CodingCatalog {

    public static final String[] BRANDS = {
            "毕得医药", "乐研", "安耐吉 (Energy)", "阿拉丁", "麦克林", "TCI", "Sigma-Aldrich", "国药", "其他"
    };

    public static final String[] UNITS = {
            "", "mg", "g", "kg", "μL", "mL", "L", "支", "瓶", "盒", "套", "袋"
    };

    public static final String[] PURITIES = {
            "99%", "98%", "97%", "95%", "AR (分析纯)", "GR (优级纯)", "HPLC", "超干 (SuperDry)"
    };

    public static final String[] STATUSES = {
            "在库", "已空瓶", "已用完", "外借", "待处理"
    };

    public static final String[] DEFAULT_LOCATIONS = {
            "A柜/1层", "A柜/2层", "B柜/1层", "溶剂柜", "冰箱 4℃", "冰箱 -20℃", "手套箱", "干燥器"
    };

    private static final Pattern SPEC_PAT = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*([a-zA-Z\u03bc\u00b5\u4e00-\u9fff]+)?");

    public static final class Ms128Info {
        public String epcHex = "";
        public String cas = "";
        public int brandCode = 0;
        public int locationCode = 0;
        public int unitCode = 0;
        public int specValX10 = 0;
        public String spec = "";
        public int bottleSeq = 1;
        public String shortCode = "";
    }

    private CodingCatalog() {}

    public static String formatCas(String raw) {
        if (raw == null) return "";
        String s = raw.trim().replace(" ", "");
        if (s.indexOf('-') >= 0) return s;
        String digits = s.replaceAll("[^0-9]", "");
        if (digits.length() >= 5 && digits.length() <= 10) {
            int n = digits.length();
            return digits.substring(0, n - 3) + "-" + digits.substring(n - 3, n - 1) + "-" + digits.substring(n - 1);
        }
        return s;
    }

    public static boolean isValidCas(String cas) {
        if (cas == null) return false;
        String s = cas.trim();
        if (!s.matches("^\\d{2,7}-\\d{2}-\\d$")) return false;
        String digits = s.replace("-", "");
        int check = digits.charAt(digits.length() - 1) - '0';
        int sum = 0;
        int weight = 1;
        for (int i = digits.length() - 2; i >= 0; i--) {
            sum += (digits.charAt(i) - '0') * weight;
            weight++;
        }
        return (sum % 10) == check;
    }

    public static int crc16Ccitt(byte[] data, int len) {
        int crc = 0xFFFF;
        for (int i = 0; i < len; i++) {
            crc ^= ((data[i] & 0xFF) << 8);
            for (int b = 0; b < 8; b++) {
                if ((crc & 0x8000) != 0) {
                    crc = ((crc << 1) ^ 0x1021) & 0xFFFF;
                } else {
                    crc = (crc << 1) & 0xFFFF;
                }
            }
        }
        return crc & 0xFFFF;
    }

    public static int unitToCode(String unitRaw) {
        if (unitRaw == null) return 0;
        String u = unitRaw.trim().replace('\u00b5', '\u03bc').toLowerCase(Locale.US);
        if ("mg".equals(u) || "毫克".equals(u)) return 1;
        if ("g".equals(u) || "克".equals(u)) return 2;
        if ("kg".equals(u) || "千克".equals(u) || "公斤".equals(u)) return 3;
        if ("\u03bcl".equals(u) || "ul".equals(u) || "微升".equals(u)) return 4;
        if ("ml".equals(u) || "毫升".equals(u)) return 5;
        if ("l".equals(u) || "升".equals(u)) return 6;
        if ("支".equals(u)) return 7;
        if ("瓶".equals(u)) return 8;
        if ("盒".equals(u)) return 9;
        if ("套".equals(u)) return 10;
        if ("袋".equals(u)) return 11;
        return 0;
    }

    public static String makeMs128Epc(String cas, int brandCode, int locationCode, String spec, int bottleSeq) {
        String digits = cas == null ? "" : cas.replaceAll("[^0-9]", "");
        if (digits.length() > 10) digits = digits.substring(0, 10);
        long casU40 = digits.length() > 0 ? Long.parseLong(digits) : 0L;

        int valX10 = 0;
        int unitCode = 0;
        if (spec != null && spec.trim().length() > 0) {
            Matcher m = SPEC_PAT.matcher(spec.trim());
            if (m.find()) {
                try {
                    valX10 = (int) Math.round(Double.parseDouble(m.group(1)) * 10.0);
                } catch (Exception ignored) {
                }
                valX10 = Math.max(0, Math.min(65535, valX10));
                unitCode = unitToCode(m.group(2));
            }
        }

        int bCode = Math.max(0, Math.min(4095, brandCode));
        int lCode = Math.max(0, Math.min(65535, locationCode));
        int seq = Math.max(1, Math.min(255, bottleSeq));
        int brandUnit = ((bCode & 0x0FFF) << 4) | (unitCode & 0x0F);

        byte[] buf = new byte[16];
        buf[0] = 0x4D; // 'M'
        buf[1] = 0x53; // 'S'
        buf[2] = (byte) ((casU40 >>> 32) & 0xFF);
        buf[3] = (byte) ((casU40 >>> 24) & 0xFF);
        buf[4] = (byte) ((casU40 >>> 16) & 0xFF);
        buf[5] = (byte) ((casU40 >>> 8) & 0xFF);
        buf[6] = (byte) (casU40 & 0xFF);
        buf[7] = (byte) ((brandUnit >>> 8) & 0xFF);
        buf[8] = (byte) (brandUnit & 0xFF);
        buf[9] = (byte) ((lCode >>> 8) & 0xFF);
        buf[10] = (byte) (lCode & 0xFF);
        buf[11] = (byte) ((valX10 >>> 8) & 0xFF);
        buf[12] = (byte) (valX10 & 0xFF);
        buf[13] = (byte) (seq & 0xFF);
        int crc = crc16Ccitt(buf, 14);
        buf[14] = (byte) ((crc >>> 8) & 0xFF);
        buf[15] = (byte) (crc & 0xFF);
        return RfidManager.bytesToHex(buf);
    }

    public static Ms128Info parseMs128Epc(String epcHex) {
        String clean = DatabaseHelper.normalizeHex(epcHex);
        if (clean.length() != 32 || !clean.startsWith("4D53")) return null;
        try {
            byte[] b = RfidManager.hexToBytes(clean);
            int expected = crc16Ccitt(b, 14);
            int actual = ((b[14] & 0xFF) << 8) | (b[15] & 0xFF);
            if (expected != actual) return null;

            Ms128Info info = new Ms128Info();
            info.epcHex = clean;
            long casU40 = ((b[2] & 0xFFL) << 32)
                    | ((b[3] & 0xFFL) << 24)
                    | ((b[4] & 0xFFL) << 16)
                    | ((b[5] & 0xFFL) << 8)
                    | (b[6] & 0xFFL);
            if (casU40 > 0) {
                String d = Long.toString(casU40);
                info.cas = d.length() >= 5
                        ? (d.substring(0, d.length() - 3) + "-" + d.substring(d.length() - 3, d.length() - 1) + "-" + d.substring(d.length() - 1))
                        : d;
            }
            int bu = ((b[7] & 0xFF) << 8) | (b[8] & 0xFF);
            info.brandCode = (bu >>> 4) & 0x0FFF;
            info.unitCode = bu & 0x0F;
            info.locationCode = ((b[9] & 0xFF) << 8) | (b[10] & 0xFF);
            info.specValX10 = ((b[11] & 0xFF) << 8) | (b[12] & 0xFF);
            info.bottleSeq = b[13] & 0xFF;
            String unitStr = info.unitCode < UNITS.length ? UNITS[info.unitCode] : "";
            if (info.specValX10 > 0) {
                String num = (info.specValX10 % 10 == 0)
                        ? String.valueOf(info.specValX10 / 10)
                        : String.format(Locale.US, "%.1f", info.specValX10 / 10.0);
                info.spec = (num + " " + unitStr).trim();
            }
            info.shortCode = String.format(Locale.US, "B%03d-L%03d-%02d", info.brandCode, info.locationCode, info.bottleSeq);
            return info;
        } catch (Exception e) {
            return null;
        }
    }

    public static boolean isLegacyU9Epc(String epcHex) {
        String clean = DatabaseHelper.normalizeHex(epcHex);
        if (clean.length() != 24 || !clean.startsWith("4D53")) return false;
        try {
            byte[] b = RfidManager.hexToBytes(clean);
            int expected = crc16Ccitt(b, 10);
            int actual = ((b[10] & 0xFF) << 8) | (b[11] & 0xFF);
            return expected == actual;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Returns true if this EPC is already a formatted MoleculeStudio lab tag (128-bit MS128 or legacy 96-bit).
     * Factory-random / blank tags return false and are safe to write!
     */
    public static boolean isFormattedLabTag(String epcHex) {
        return parseMs128Epc(epcHex) != null || isLegacyU9Epc(epcHex);
    }

    public static String describeEpc(String epcHex) {
        return describeEpc(epcHex, "");
    }

    public static String describeEpc(String epcHex, String codebooksJson) {
        String clean = DatabaseHelper.normalizeHex(epcHex);
        if (clean.length() == 0) return "未绑定";
        Ms128Info m = parseMs128Epc(clean);
        if (m != null) {
            String brandName = lookupCodebookName(codebooksJson, "brands", m.brandCode);
            String locName = lookupCodebookName(codebooksJson, "locations", m.locationCode);
            StringBuilder sb = new StringBuilder();
            if (m.cas.length() > 0) sb.append("CAS ").append(m.cas);
            if (m.brandCode > 0) {
                if (sb.length() > 0) sb.append(" | ");
                sb.append(brandName.length() > 0 ? brandName : String.format(Locale.US, "品牌#%03d", m.brandCode));
            }
            if (m.locationCode > 0) {
                if (sb.length() > 0) sb.append(" | ");
                sb.append(locName.length() > 0 ? locName : String.format(Locale.US, "位置#%03d", m.locationCode));
            }
            if (m.spec.length() > 0) {
                if (sb.length() > 0) sb.append(" | ");
                sb.append(m.spec);
            }
            if (sb.length() > 0) sb.append(" | ");
            sb.append("#").append(m.bottleSeq);
            return sb.toString();
        }
        if (isLegacyU9Epc(clean)) {
            return "已编码旧标签 (" + clean.substring(clean.length() - 8) + ")";
        }
        return "空白乱码标签 (" + clean + ")";
    }

    public static int lookupCodebookId(String codebooksJson, String bucket, String name) {
        if (codebooksJson == null || codebooksJson.length() == 0 || name == null || name.trim().length() == 0) {
            return 0;
        }
        try {
            JSONObject root = new JSONObject(codebooksJson);
            JSONObject map = root.optJSONObject(bucket);
            if (map != null && map.has(name.trim())) {
                return map.optInt(name.trim(), 0);
            }
        } catch (Exception ignored) {
        }
        return 0;
    }

    public static String lookupCodebookName(String codebooksJson, String bucket, int code) {
        if (code <= 0 || codebooksJson == null || codebooksJson.length() == 0) return "";
        try {
            JSONObject root = new JSONObject(codebooksJson);
            JSONObject map = root.optJSONObject(bucket);
            if (map == null) return "";
            Iterator<String> it = map.keys();
            while (it.hasNext()) {
                String k = it.next();
                if (map.optInt(k, -1) == code) return k;
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    /**
     * Generates a 128-bit MS128 EPC 100% locally in <1ms using cached rfid_codebooks + local DB,
     * eliminating any PC round-trip delay before writing the UHF sticker.
     */
    public static String generateLocalMs128Epc(
            String cas,
            String brand,
            String location,
            String spec,
            AppSettings settings,
            DatabaseHelper db
    ) {
        int brandCode = getOrAllocLocalCode(settings, "brands", "next_brand_code", brand, 4095);
        int locCode = getOrAllocLocalCode(settings, "locations", "next_location_code", location, 65535);
        int seq = 1;
        String epc = makeMs128Epc(cas, brandCode, locCode, spec, seq);
        while (db != null && db.findByEpc(epc) != null && seq < 255) {
            seq++;
            epc = makeMs128Epc(cas, brandCode, locCode, spec, seq);
        }
        return epc;
    }

    private static int getOrAllocLocalCode(AppSettings settings, String bucket, String nextKey, String name, int maxVal) {
        String clean = name == null ? "" : name.trim();
        if (clean.length() == 0) return 0;
        try {
            String raw = settings.getCodebooksJson();
            JSONObject root = (raw != null && raw.trim().length() > 0) ? new JSONObject(raw) : new JSONObject();
            JSONObject map = root.optJSONObject(bucket);
            if (map == null) {
                map = new JSONObject();
                root.put(bucket, map);
            }
            if (map.has(clean)) {
                return map.optInt(clean, 0);
            }
            int next = root.optInt(nextKey, 1);
            int maxExisting = 0;
            Iterator<String> it = map.keys();
            while (it.hasNext()) {
                int v = map.optInt(it.next(), 0);
                if (v > maxExisting) maxExisting = v;
            }
            if (next <= maxExisting) next = maxExisting + 1;
            if (next > maxVal) next = maxVal;
            map.put(clean, next);
            root.put(nextKey, Math.min(maxVal, next + 1));
            settings.setCodebooksJson(root.toString());
            return next;
        } catch (Exception e) {
            return 0;
        }
    }
}
