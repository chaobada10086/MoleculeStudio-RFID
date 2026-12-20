package com.lab.rfidinventory;

import android.content.Context;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Hardware UHF RFID driver wrapper preserving 100% compatibility with the
 * Android 6.0 handheld vendor SDK (com.RFID.RFIDReader in classes2.dex + libUHFRdAPI.so).
 */
public final class RfidManager {

    public interface ScanListener {
        void onTags(List<TagReading> tags);
        void onError(String message);
    }

    public static final class StrongestWriteResult {
        public final TagReading before;
        public final TagReading after;
        public final int beforeCount;
        public final int afterCount;

        public StrongestWriteResult(TagReading before, TagReading after, int beforeCount, int afterCount) {
            this.before = before;
            this.after = after;
            this.beforeCount = beforeCount;
            this.afterCount = afterCount;
        }
    }

    private static RfidManager instance;
    private final AppSettings settings;
    private Class<?> readerClass;
    private Object reader;
    private volatile boolean connected;
    private volatile boolean looping;
    private Thread loopThread;

    private RfidManager(Context context) {
        this.settings = new AppSettings(context);
    }

    public static synchronized RfidManager getInstance(Context context) {
        if (instance == null) {
            instance = new RfidManager(context.getApplicationContext());
        }
        return instance;
    }

    public boolean isConnected() {
        return connected;
    }

    public boolean isSdkPresent() {
        try {
            Class.forName("com.RFID.RFIDReader");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public synchronized void ensureConnected() throws Exception {
        if (connected && reader != null) return;
        try {
            readerClass = Class.forName("com.RFID.RFIDReader");
            reader = readerClass.newInstance();
            int moduleType = settings.getModuleType();
            boolean inited = (Boolean) call("Init", new Class<?>[]{int.class}, new Object[]{moduleType});
            if (!inited) {
                throw new Exception("RFID 初始化失败；模块类型=" + moduleType);
            }
            boolean ok = (Boolean) call("Connect", new Class<?>[0], new Object[0]);
            if (!ok) {
                Thread.sleep(900L);
                ok = (Boolean) call("Connect", new Class<?>[0], new Object[0]);
            }
            if (!ok) {
                String err = lastError();
                if (err != null && err.contains("类型错误")) {
                    throw new Exception("内置 UHF 连接类型错误；手持机应使用类型 1。请保存设备设置后重新连接");
                }
                throw new Exception("RFID 连接失败：" + err);
            }
            connected = true;
            try {
                setPower(settings.getReadPower());
            } catch (Exception ignored) {
                // Non-fatal on initial connect; module keeps its default power
            }
        } catch (ClassNotFoundException e) {
            throw new Exception("未找到原厂 RFID SDK（安装包缺少 vendor classes2.dex）", e);
        } catch (UnsatisfiedLinkError e) {
            throw new Exception("RFID 原生库无法加载；请确认设备为支持的 ARM 手持机", e);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            throw new Exception("RFID 调用失败：" + cause.getMessage(), cause);
        }
    }

    public synchronized void disconnect() {
        stopLoop();
        if (reader != null) {
            try {
                call("Disconnect", new Class<?>[0], new Object[0]);
            } catch (Throwable ignored) {
            }
        }
        connected = false;
        reader = null;
    }

    public synchronized void setPower(int power) throws Exception {
        if (!connected) return;
        int clamped = Math.max(5, Math.min(30, power));
        Boolean ok = (Boolean) call("SetTempPower", new Class<?>[]{int.class}, new Object[]{clamped});
        if (!ok) {
            ok = (Boolean) call("SetPower", new Class<?>[]{int.class}, new Object[]{clamped});
        }
        if (!ok) {
            try {
                Thread.sleep(120);
            } catch (InterruptedException ignored) {
            }
            ok = (Boolean) call("SetTempPower", new Class<?>[]{int.class}, new Object[]{clamped});
            if (!ok) {
                ok = (Boolean) call("SetPower", new Class<?>[]{int.class}, new Object[]{clamped});
            }
        }
        if (!ok) {
            throw new Exception("设置功率失败：" + lastError());
        }
    }

    public synchronized List<TagReading> inventoryBurst(int durationMs) throws Exception {
        ensureConnected();
        Object result = call("Inventory", new Class<?>[]{int.class}, new Object[]{durationMs});
        if (!(result instanceof List)) {
            return Collections.emptyList();
        }
        List<TagReading> out = new ArrayList<>();
        for (Object item : (List<?>) result) {
            if (item == null) continue;
            Class<?> c = item.getClass();
            byte[] epcBytes = (byte[]) c.getField("EpcId").get(item);
            int rssi = c.getField("RSSI").getInt(item);
            int cnt = c.getField("ReadCnt").getInt(item);
            String epc = bytesToHex(epcBytes);
            if (epc.length() > 0) {
                out.add(new TagReading(epc, rssi, Math.max(1, cnt)));
            }
        }
        Collections.sort(out, new Comparator<TagReading>() {
            @Override
            public int compare(TagReading a, TagReading b) {
                return b.rssi - a.rssi;
            }
        });
        return out;
    }

    public synchronized byte[] readMemory(String targetEpc, int bank, int wordPtr, int wordCnt, String accessPwd) throws Exception {
        ensureConnected();
        applyMask(targetEpc);
        try {
            byte[] buf = new byte[wordCnt * 2];
            byte[] pwd = passwordBytes(accessPwd);
            boolean ok = (Boolean) call(
                    "ReadTagData",
                    new Class<?>[]{byte.class, int.class, int.class, byte[].class, byte[].class, short.class},
                    new Object[]{(byte) bank, wordPtr, wordCnt, buf, pwd, (short) pwd.length}
            );
            if (!ok) {
                throw new Exception("读取失败：" + lastError());
            }
            return buf;
        } finally {
            clearMask();
        }
    }

    public synchronized void writeMemory(String targetEpc, int bank, int wordPtr, byte[] data, String accessPwd) throws Exception {
        ensureConnected();
        if ((data.length & 1) != 0) {
            throw new Exception("写入数据必须是整字（偶数字节）");
        }
        applyMask(targetEpc);
        try {
            byte[] pwd = passwordBytes(accessPwd);
            boolean ok = (Boolean) call(
                    "WriteTagData",
                    new Class<?>[]{byte.class, int.class, byte[].class, int.class, byte[].class, short.class},
                    new Object[]{(byte) bank, wordPtr, data, data.length / 2, pwd, (short) pwd.length}
            );
            if (!ok) {
                throw new Exception("写入失败：" + lastError());
            }
        } finally {
            clearMask();
        }
    }

    public synchronized void writeEpc(String targetEpc, String newEpc, String accessPwd) throws Exception {
        ensureConnected();
        byte[] epcBytes = hexToBytes(newEpc);
        if (epcBytes.length < 4 || epcBytes.length > 62 || (epcBytes.length & 1) != 0) {
            throw new Exception("EPC 需为 4–62 个字节，且长度为偶数");
        }
        applyMask(targetEpc);
        try {
            byte[] pwd = passwordBytes(accessPwd);
            boolean ok = (Boolean) call(
                    "WriteTagEpcData",
                    new Class<?>[]{byte[].class, int.class, byte[].class, short.class},
                    new Object[]{epcBytes, epcBytes.length, pwd, (short) pwd.length}
            );
            if (!ok) {
                throw new Exception("写 EPC 失败：" + lastError());
            }
        } finally {
            clearMask();
        }
    }

    public boolean verifyWrittenEpc(String expectedEpc, String accessPwd) throws Exception {
        String epc = DatabaseHelper.normalizeHex(expectedEpc);
        byte[] expectedBytes = hexToBytes(epc);
        if (expectedBytes.length == 0 || (expectedBytes.length & 1) != 0) {
            throw new Exception("待验证EPC长度无效");
        }
        try {
            Thread.sleep(100L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Exception("复读验证被中断");
        }
        for (int i = 0; i < 4; i++) {
            try {
                byte[] read = readMemory(epc, 1, 2, expectedBytes.length / 2, accessPwd);
                if (Arrays.equals(expectedBytes, read)) return true;
            } catch (Exception ignored) {
            }
            try {
                List<TagReading> tags = inventoryBurst(300);
                for (TagReading t : tags) {
                    if (epc.equals(t.epc)) return true;
                }
            } catch (Exception ignored) {
            }
            if (i < 3) {
                try {
                    Thread.sleep((i + 1) * 150L);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new Exception("复读验证被中断");
                }
            }
        }
        return false;
    }

    /**
     * Safe default write for new bottles:
     * ONLY writes to an unformatted / factory-random ("乱码") tag, automatically skipping all
     * already-formatted MoleculeStudio tags (valid 128-bit MS128 or legacy 96-bit CRC16 tags)
     * so existing bottles on the bench can NEVER be accidentally overwritten.
     */
    public StrongestWriteResult writeNewBlankTag128(String newEpc, String accessPwd) throws Exception {
        return writeStrongestEpcInternal(newEpc, accessPwd, true);
    }

    /**
     * Explicit overwrite (used in TagTools when user intentionally wants to rewrite a tag).
     */
    public StrongestWriteResult writeStrongestEpc(String newEpc, String accessPwd) throws Exception {
        return writeStrongestEpcInternal(newEpc, accessPwd, false);
    }

    private StrongestWriteResult writeStrongestEpcInternal(String newEpc, String accessPwd, boolean blankOnly) throws Exception {
        String epc = DatabaseHelper.normalizeHex(newEpc);
        byte[] epcBytes = hexToBytes(epc);
        if (epcBytes.length < 4 || epcBytes.length > 62 || (epcBytes.length & 1) != 0) {
            throw new Exception("EPC 需为 4–62 个字节，且长度为偶数");
        }
        try {
            ensureConnected();
            setPower(settings.getWritePower());
            List<TagReading> beforeList = inventoryBurst(220);
            if (beforeList.isEmpty()) {
                beforeList = inventoryBurst(350);
            }
            if (beforeList.isEmpty()) {
                throw new Exception("写入功率下没有读到任何标签，请将新贴纸贴近天线");
            }
            TagReading target = null;
            int skippedFormatted = 0;
            if (blankOnly) {
                for (TagReading t : beforeList) {
                    if (t.epc.equalsIgnoreCase(epc)) {
                        // Already written to the exact target EPC (e.g. previous write succeeded on chip); treat as success!
                        return new StrongestWriteResult(t, t, beforeList.size(), beforeList.size());
                    }
                }
                for (TagReading t : beforeList) {
                    if (CodingCatalog.isFormattedLabTag(t.epc)) {
                        skippedFormatted++;
                    } else {
                        target = t;
                        break;
                    }
                }
                if (target == null) {
                    throw new Exception("未发现空白乱码新标签（附近检测到 " + skippedFormatted + " 张已写入的旧瓶标签，已自动保护跳过，不会覆盖旧瓶！）");
                }
            } else {
                target = beforeList.get(0);
            }

            // Prepare PC word + EPC bytes (e.g. 8 words = 128-bit -> PC 0x4000)
            int wordLen = epcBytes.length / 2;
            int pcWord = (wordLen & 0x1F) << 11;
            byte[] pcAndEpc = new byte[2 + epcBytes.length];
            pcAndEpc[0] = (byte) ((pcWord >>> 8) & 0xFF);
            pcAndEpc[1] = (byte) (pcWord & 0xFF);
            System.arraycopy(epcBytes, 0, pcAndEpc, 2, epcBytes.length);

            // If changing tag EPC length (e.g. factory 96-bit -> 128-bit), write PC+EPC directly first!
            boolean needPcResize = (target.epc.length() != epc.length());
            if (needPcResize) {
                try {
                    writeMemory(target.epc, 1, 1, pcAndEpc, accessPwd);
                } catch (Exception ignored) {
                    try {
                        writeEpc(target.epc, epc, accessPwd);
                    } catch (Exception ignored2) {
                    }
                }
            } else {
                try {
                    writeEpc(target.epc, epc, accessPwd);
                } catch (Exception ignored) {
                }
            }

            sleepForPostWriteScan();
            List<TagReading> afterList = inventoryBurst(260);
            TagReading matchedAfter = findEpcInList(afterList, epc);
            if (matchedAfter == null) {
                // Single fallback using the alternate write method
                try {
                    if (needPcResize) {
                        writeEpc(target.epc, epc, accessPwd);
                    } else {
                        writeMemory(target.epc, 1, 1, pcAndEpc, accessPwd);
                    }
                } catch (Exception ignored) {
                }
                sleepForPostWriteScan();
                afterList = inventoryBurst(350);
                matchedAfter = findEpcInList(afterList, epc);
            }
            if (afterList.isEmpty()) {
                throw new Exception("写入后没有读到标签；请调整写入功率后重试");
            }
            if (matchedAfter == null) {
                TagReading top = afterList.get(0);
                throw new Exception("未复读到新写入的 128bit EPC（当前最强标签：" + top.epc + "，RSSI " + top.rssi + "）");
            }
            return new StrongestWriteResult(target, matchedAfter, beforeList.size(), afterList.size());
        } finally {
            try {
                setPower(settings.getReadPower());
            } catch (Exception ignored) {
            }
        }
    }

    private static TagReading findEpcInList(List<TagReading> list, String expectedEpc) {
        if (list == null) return null;
        for (TagReading t : list) {
            if (expectedEpc.equals(t.epc)) return t;
        }
        return null;
    }

    private static void sleepForPostWriteScan() throws Exception {
        try {
            Thread.sleep(40L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Exception("写入后的扫描被中断");
        }
    }

    public synchronized void applyMask(String epc) throws Exception {
        byte[] bytes = hexToBytes(epc);
        if (bytes.length == 0) {
            throw new Exception("必须先扫描并指定目标 EPC，防止误写其他标签");
        }
        boolean ok = (Boolean) call(
                "SetAccessEPCMask",
                new Class<?>[]{byte.class, byte.class, byte[].class},
                new Object[]{(byte) 1, (byte) bytes.length, bytes}
        );
        if (!ok) {
            throw new Exception("设置目标标签掩码失败：" + lastError());
        }
    }

    private synchronized void clearMask() {
        if (reader == null) return;
        try {
            call(
                    "SetAccessEPCMask",
                    new Class<?>[]{byte.class, byte.class, byte[].class},
                    new Object[]{(byte) 0, (byte) 0, new byte[0]}
            );
        } catch (Throwable ignored) {
        }
    }

    public synchronized String lastError() {
        if (reader == null) return "读写器未创建";
        try {
            return String.valueOf(call("GetLastError", new Class<?>[0], new Object[0]));
        } catch (Throwable t) {
            return t.getMessage();
        }
    }

    public synchronized void startLoop(final int burstMs, final ScanListener listener) {
        stopLoop();
        looping = true;
        loopThread = new Thread(new Runnable() {
            @Override
            public void run() {
                while (looping) {
                    try {
                        List<TagReading> tags = inventoryBurst(burstMs);
                        listener.onTags(tags);
                    } catch (Exception e) {
                        looping = false;
                        listener.onError(e.getMessage());
                    }
                }
            }
        }, "rfid-inventory");
        loopThread.start();
    }

    public synchronized void stopLoop() {
        looping = false;
        loopThread = null;
    }

    private Object call(String name, Class<?>[] types, Object[] args) throws Exception {
        Method m = readerClass.getMethod(name, types);
        return m.invoke(reader, args);
    }

    private static byte[] passwordBytes(String pwd) throws Exception {
        String p = DatabaseHelper.normalizeHex(pwd);
        if (p.length() == 0) p = "00000000";
        if (p.length() != 8) {
            throw new Exception("访问密码必须是 8 位十六进制");
        }
        return hexToBytes(p);
    }

    public static byte[] hexToBytes(String hex) throws Exception {
        String h = DatabaseHelper.normalizeHex(hex);
        if ((h.length() & 1) != 0) {
            throw new Exception("十六进制字符数必须为偶数");
        }
        int len = h.length() / 2;
        byte[] out = new byte[len];
        for (int i = 0; i < len; i++) {
            int hi = Character.digit(h.charAt(i * 2), 16);
            int lo = Character.digit(h.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) {
                throw new Exception("包含非十六进制字符");
            }
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }

    public static String bytesToHex(byte[] bytes) {
        if (bytes == null) return "";
        char[] hex = "0123456789ABCDEF".toCharArray();
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int v = bytes[i] & 0xFF;
            out[i * 2] = hex[v >>> 4];
            out[i * 2 + 1] = hex[v & 0x0F];
        }
        return new String(out);
    }
}
