package com.lab.rfidinventory;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * UHF Stocktaking / Inventory Audit directly connected to MoleculeStudio uhf_audit & uhf_fix_locations.
 * Automatically switches UHF power to low inventoryPower (default 10 dBm) to prevent cross-shelf reads.
 */
public final class InventoryActivity extends BaseActivity {
    private Spinner spLocation;
    private TextView tvScanStatus;
    private Button btnToggleScan;
    private Button btnAudit;
    private Button btnFixMisplaced;
    private TextView tvProgressBig;
    private TextView tvOtherBoxAlert;
    private TextView tvSummary;
    private LinearLayout tabRow;
    private ListView listView;

    private final List<String> locationOptions = new ArrayList<>();
    private final Map<String, TagReading> scannedMap = new LinkedHashMap<>();
    private boolean scanning = false;
    private ToneGenerator tone;
    private MoleculeStudioClient.AuditResult lastAudit;
    private int activeTab = 1; // default to 缺失 so user immediately sees what's missing!
    private final Button[] tabButtons = new Button[4];
    private final List<AuditCardRow> displayCards = new ArrayList<>();
    private final List<Object> displayObjects = new ArrayList<>();
    private AuditCardAdapter listAdapter;

    private static final class AuditCardRow {
        final String badge;
        final int badgeBg;
        final int badgeFg;
        final int borderColor;
        final String title;
        final String casLine;
        final String metaLine;

        AuditCardRow(String badge, int badgeBg, int badgeFg, int borderColor, String title, String casLine, String metaLine) {
            this.badge = badge;
            this.badgeBg = badgeBg;
            this.badgeFg = badgeFg;
            this.borderColor = borderColor;
            this.title = title;
            this.casLine = casLine;
            this.metaLine = metaLine;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 80);
        } catch (Throwable ignored) {
        }

        LinearLayout root = Ui.page(this, "UHF 盘点（直连 MoleculeStudio）");
        root.setPadding(0, 0, 0, 0);

        // Unified scrollable header (topCard + tabRow) attached to ListView so the WHOLE screen scrolls smoothly!
        LinearLayout headerWrap = new LinearLayout(this);
        headerWrap.setOrientation(LinearLayout.VERTICAL);
        int hp = Ui.dp(this, 12);
        headerWrap.setPadding(hp, hp, hp, Ui.dp(this, 6));

        LinearLayout topCard = Ui.card(this);
        Ui.add(this, topCard, Ui.label(this, "盘点目标位置（建议单独取出盒子并保持低功率 " + settings.getInventoryPower() + " dBm）"));
        locationOptions.add("全库盘点（不限位置）");
        locationOptions.addAll(db.listKnownLocations());
        spLocation = new Spinner(this);
        spLocation.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, locationOptions));
        String lastLoc = settings.getLastLocation();
        if (lastLoc.length() > 0) {
            int idx = locationOptions.indexOf(lastLoc);
            if (idx > 0) spLocation.setSelection(idx);
        }
        spLocation.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                lastAudit = null;
                btnFixMisplaced.setVisibility(View.GONE);
                updateLiveProgressBanner();
                refreshList();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        Ui.add(this, topCard, spLocation);

        // Big live progress counter (e.g. "本盒进度：35 / 50（缺 15 瓶）")
        tvProgressBig = new TextView(this);
        tvProgressBig.setTextSize(21);
        tvProgressBig.setTypeface(Typeface.DEFAULT_BOLD);
        tvProgressBig.setTextColor(Ui.COLOR_PRIMARY);
        GradientDrawable progBg = new GradientDrawable();
        progBg.setColor(0xFFEFF6FF);
        progBg.setCornerRadius(Ui.dp(this, 8));
        progBg.setStroke(Ui.dp(this, 1), 0xFFBFDBFE);
        tvProgressBig.setBackground(progBg);
        tvProgressBig.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
        Ui.add(this, topCard, tvProgressBig);

        // Big RED alert banner when scanning bottles from OTHER boxes
        tvOtherBoxAlert = new TextView(this);
        tvOtherBoxAlert.setTextSize(17);
        tvOtherBoxAlert.setTypeface(Typeface.DEFAULT_BOLD);
        tvOtherBoxAlert.setTextColor(Ui.COLOR_DANGER);
        GradientDrawable alertBg = new GradientDrawable();
        alertBg.setColor(0xFFFEE2E2);
        alertBg.setCornerRadius(Ui.dp(this, 8));
        alertBg.setStroke(Ui.dp(this, 2), 0xFFDC2626);
        tvOtherBoxAlert.setBackground(alertBg);
        tvOtherBoxAlert.setPadding(Ui.dp(this, 10), Ui.dp(this, 9), Ui.dp(this, 10), Ui.dp(this, 9));
        tvOtherBoxAlert.setVisibility(View.GONE);
        Ui.add(this, topCard, tvOtherBoxAlert);

        LinearLayout ctrlRow = Ui.row(this);
        btnToggleScan = Ui.button(this, "开始扫描 (扳机)");
        btnToggleScan.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleScan();
            }
        });
        Button btnClear = Ui.secondaryButton(this, "清空");
        btnClear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stopScan();
                scannedMap.clear();
                lastAudit = null;
                btnFixMisplaced.setVisibility(View.GONE);
                tvScanStatus.setText("已清空，等待扫描");
                updateLiveProgressBanner();
                refreshList();
            }
        });
        Ui.addRowChild(this, ctrlRow, btnToggleScan, 1.5f, 6);
        Ui.addRowChild(this, ctrlRow, btnClear, 0.7f, 0);
        Ui.add(this, topCard, ctrlRow);

        btnAudit = Ui.successButton(this, "提交 MoleculeStudio 盘点核对");
        btnAudit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runAudit();
            }
        });
        Ui.add(this, topCard, btnAudit);

        btnFixMisplaced = Ui.warnButton(this, "一键修正错放位置到当前位置");
        btnFixMisplaced.setVisibility(View.GONE);
        btnFixMisplaced.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                fixMisplacedLocations();
            }
        });
        Ui.add(this, topCard, btnFixMisplaced);

        tvScanStatus = Ui.label(this, "扣动扳机或点「开始扫描」连续读取本盒标签");
        tvSummary = Ui.valueText(this, "扫到 0 个标签");
        topCard.addView(tvScanStatus);
        topCard.addView(tvSummary);
        Ui.add(this, headerWrap, topCard);

        // Filter tabs for audit result
        tabRow = Ui.row(this);
        addTabBtn("在位/已扫", 0);
        addTabBtn("缺失", 1);
        addTabBtn("错放", 2);
        addTabBtn("未登记", 3);
        Ui.add(this, headerWrap, tabRow);

        listView = new ListView(this);
        listView.setDivider(new ColorDrawable(Color.TRANSPARENT));
        listView.setDividerHeight(Ui.dp(this, 8));
        listView.setClipToPadding(false);
        listView.setPadding(0, 0, 0, Ui.dp(this, 12));
        listView.addHeaderView(headerWrap, null, false);
        listAdapter = new AuditCardAdapter();
        listView.setAdapter(listAdapter);
        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                int idx = position - listView.getHeaderViewsCount();
                onResultItemClick(idx);
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        root.addView(listView, lp);

        setContentView(root);
        updateLiveProgressBanner();
        refreshList();
    }

    private void updateLiveProgressBanner() {
        if (tvProgressBig == null || tvOtherBoxAlert == null) return;
        String targetLoc = selectedTargetLocation();
        int matchedCnt;
        int expectedTotal;
        int otherBoxCnt;
        Set<String> otherBoxNames = new LinkedHashSet<>();

        if (lastAudit != null) {
            matchedCnt = lastAudit.matched.size();
            expectedTotal = lastAudit.matched.size() + lastAudit.missing.size();
            otherBoxCnt = lastAudit.misplaced.size();
            for (ItemRecord r : lastAudit.misplaced) {
                if (r.location != null && r.location.trim().length() > 0) otherBoxNames.add(r.location.trim());
            }
        } else {
            List<ItemRecord> expected = db.listExpectedAtLocation(targetLoc);
            expectedTotal = expected.size();
            Set<String> expectedEpcs = new LinkedHashSet<>();
            for (ItemRecord r : expected) expectedEpcs.add(DatabaseHelper.normalizeHex(r.epcHex));
            String locLow = targetLoc.trim().toLowerCase(Locale.US);

            matchedCnt = 0;
            otherBoxCnt = 0;
            synchronized (scannedMap) {
                for (String epc : scannedMap.keySet()) {
                    if (expectedEpcs.contains(epc)) {
                        matchedCnt++;
                    } else if (locLow.length() > 0) {
                        ItemRecord rec = db.findByEpc(epc);
                        if (rec != null) {
                            String rLoc = rec.location == null ? "" : rec.location.trim();
                            if (rLoc.length() > 0 && !locationMatches(rLoc, targetLoc)) {
                                otherBoxCnt++;
                                otherBoxNames.add(rLoc);
                            }
                        }
                    }
                }
            }
        }

        int missingCnt = Math.max(0, expectedTotal - matchedCnt);
        String label = targetLoc.length() > 0 ? "本盒盘点" : "全库盘点";
        if (expectedTotal > 0 && missingCnt == 0) {
            tvProgressBig.setText(String.format(Locale.CHINA, "%s：%d / %d  ✓ 已齐", label, matchedCnt, expectedTotal));
            tvProgressBig.setTextColor(Ui.COLOR_SUCCESS);
        } else {
            tvProgressBig.setText(String.format(Locale.CHINA, "%s：%d / %d（缺 %d 瓶）", label, matchedCnt, expectedTotal, missingCnt));
            tvProgressBig.setTextColor(Ui.COLOR_PRIMARY);
        }

        if (otherBoxCnt > 0) {
            StringBuilder src = new StringBuilder();
            int n = 0;
            for (String nm : otherBoxNames) {
                if (n > 0) src.append("、");
                src.append(nm);
                if (++n >= 3) break;
            }
            String extra = src.length() > 0 ? ("\n来自：" + src.toString()) : "";
            tvOtherBoxAlert.setText("⚠ 扫到其他盒子：" + otherBoxCnt + " 瓶！（错放或串读）" + extra);
            tvOtherBoxAlert.setVisibility(View.VISIBLE);
        } else {
            tvOtherBoxAlert.setVisibility(View.GONE);
        }
    }

    private void addTabBtn(String label, final int tabIndex) {
        Button b = Ui.secondaryButton(this, label);
        b.setTextSize(13);
        b.setMinimumHeight(Ui.dp(this, 38));
        b.setPadding(Ui.dp(this, 4), Ui.dp(this, 6), Ui.dp(this, 4), Ui.dp(this, 6));
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                activeTab = tabIndex;
                refreshList();
            }
        });
        tabButtons[tabIndex] = b;
        Ui.addRowChild(this, tabRow, b, 1f, tabIndex < 3 ? 4 : 0);
    }

    private void updateTabStyles(int cMatched, int cMissing, int cMisplaced, int cUnknown) {
        String[] labels = {
                "在位(" + cMatched + ")",
                "缺失(" + cMissing + ")",
                "错放(" + cMisplaced + ")",
                "未登记(" + cUnknown + ")"
        };
        int[] activeColors = {Ui.COLOR_SUCCESS, Ui.COLOR_DANGER, Ui.COLOR_WARN, 0xFF6D28D9};
        for (int i = 0; i < 4; i++) {
            Button b = tabButtons[i];
            if (b == null) continue;
            b.setText(labels[i]);
            boolean sel = (i == activeTab);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(sel ? activeColors[i] : 0xFFE2E8F0);
            bg.setCornerRadius(Ui.dp(this, 8));
            b.setBackground(bg);
            b.setTextColor(sel ? Color.WHITE : Ui.COLOR_TEXT);
        }
    }

    private static boolean locationMatches(String itemLoc, String targetLoc) {
        String t = targetLoc == null ? "" : targetLoc.trim().toLowerCase(Locale.US);
        if (t.length() == 0) return true;
        String r = itemLoc == null ? "" : itemLoc.trim().toLowerCase(Locale.US);
        return r.equals(t) || r.startsWith(t + "/");
    }

    private String selectedTargetLocation() {
        int idx = spLocation.getSelectedItemPosition();
        if (idx <= 0 || idx >= locationOptions.size()) return "";
        return locationOptions.get(idx);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (isTriggerKey(keyCode) && event.getRepeatCount() == 0) {
            toggleScan();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopScan();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopScan();
        if (tone != null) {
            try {
                tone.release();
            } catch (Throwable ignored) {
            }
        }
    }

    private void toggleScan() {
        if (scanning) {
            stopScan();
        } else {
            startScan();
        }
    }

    private void startScan() {
        scanning = true;
        btnToggleScan.setText("停止扫描");
        tvScanStatus.setText("正在以 " + settings.getInventoryPower() + " dBm 连续盘点扫描…");
        tvScanStatus.setTextColor(Ui.COLOR_PRIMARY);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    rfid.ensureConnected();
                    rfid.setPower(settings.getInventoryPower());
                    rfid.startLoop(250, new RfidManager.ScanListener() {
                        @Override
                        public void onTags(final List<TagReading> tags) {
                            if (tags == null || tags.isEmpty()) return;
                            boolean anyNew = false;
                            synchronized (scannedMap) {
                                for (TagReading t : tags) {
                                    TagReading prev = scannedMap.get(t.epc);
                                    if (prev == null) {
                                        scannedMap.put(t.epc, t);
                                        anyNew = true;
                                    } else {
                                        scannedMap.put(t.epc, new TagReading(t.epc, Math.max(prev.rssi, t.rssi), prev.readCount + t.readCount));
                                    }
                                }
                            }
                            if (anyNew && tone != null) {
                                try {
                                    tone.startTone(ToneGenerator.TONE_PROP_BEEP, 45);
                                } catch (Throwable ignored) {
                                }
                            }
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    tvSummary.setText("共扫到 " + scannedMap.size() + " 个不重复标签（点击「提交核对」实时比对电脑端）");
                                    updateLiveProgressBanner();
                                    if (lastAudit == null) refreshList();
                                }
                            });
                        }

                        @Override
                        public void onError(final String message) {
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    stopScan();
                                    tvScanStatus.setText("扫描错误：" + message);
                                    tvScanStatus.setTextColor(Ui.COLOR_DANGER);
                                }
                            });
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            stopScan();
                            tvScanStatus.setText("启动扫描失败：" + e.getMessage());
                            tvScanStatus.setTextColor(Ui.COLOR_DANGER);
                        }
                    });
                }
            }
        }, "uhf-inv-start").start();
    }

    private void stopScan() {
        if (!scanning) return;
        scanning = false;
        rfid.stopLoop();
        btnToggleScan.setText("开始扫描 (扳机)");
        tvScanStatus.setText("已停止扫描，共扫到 " + scannedMap.size() + " 个标签");
        tvScanStatus.setTextColor(Ui.COLOR_MUTED);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (rfid.isConnected()) rfid.setPower(settings.getReadPower());
                } catch (Exception ignored) {
                }
            }
        }).start();
    }

    private void runAudit() {
        stopScan();
        final String targetLoc = selectedTargetLocation();
        if (targetLoc.length() > 0) settings.setLastLocation(targetLoc);
        final List<String> epcs;
        synchronized (scannedMap) {
            epcs = new ArrayList<>(scannedMap.keySet());
        }
        btnAudit.setEnabled(false);
        tvScanStatus.setText("正在向 MoleculeStudio 提交盘点核对…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                MoleculeStudioClient.AuditResult res;
                String note = "";
                try {
                    if (settings.getServerUrl().length() > 0) {
                        res = msClient.uhfAudit(epcs, targetLoc);
                        note = "（已实时核对 MoleculeStudio 服务端）";
                    } else {
                        res = localAuditFallback(epcs, targetLoc);
                        note = "（未配置主机，使用本地缓存核对）";
                    }
                } catch (Exception e) {
                    res = localAuditFallback(epcs, targetLoc);
                    note = "（离线降级本地核对：" + e.getMessage() + "）";
                }
                final MoleculeStudioClient.AuditResult finalRes = res;
                final String finalNote = note;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        btnAudit.setEnabled(true);
                        lastAudit = finalRes;
                        tvScanStatus.setText("盘点完成 " + finalNote);
                        tvScanStatus.setTextColor(finalRes.fromServer ? Ui.COLOR_SUCCESS : Ui.COLOR_WARN);
                        tvSummary.setText(String.format(Locale.CHINA,
                                "在位 %d | 缺失 %d | 错放 %d | 未登记 %d",
                                finalRes.matched.size(), finalRes.missing.size(),
                                finalRes.misplaced.size(), finalRes.unknownEpcs.size()));
                        updateLiveProgressBanner();
                        btnFixMisplaced.setVisibility(
                                (!finalRes.misplaced.isEmpty() && targetLoc.length() > 0) ? View.VISIBLE : View.GONE
                        );
                        if (!finalRes.missing.isEmpty()) activeTab = 1;
                        else if (!finalRes.misplaced.isEmpty()) activeTab = 2;
                        else if (!finalRes.unknownEpcs.isEmpty()) activeTab = 3;
                        else activeTab = 0;
                        refreshList();
                    }
                });
            }
        }, "ms-uhf-audit").start();
    }

    private MoleculeStudioClient.AuditResult localAuditFallback(List<String> epcs, String targetLoc) {
        MoleculeStudioClient.AuditResult res = new MoleculeStudioClient.AuditResult();
        res.fromServer = false;
        res.targetLocation = targetLoc;
        res.scannedCount = epcs.size();
        String locLow = targetLoc == null ? "" : targetLoc.trim().toLowerCase(Locale.US);
        List<ItemRecord> expected = db.listExpectedAtLocation(targetLoc);
        Map<String, ItemRecord> expMap = new LinkedHashMap<>();
        for (ItemRecord r : expected) expMap.put(DatabaseHelper.normalizeHex(r.epcHex), r);

        for (String code : epcs) {
            ItemRecord rec = db.findByEpc(code);
            if (rec == null) {
                res.unknownEpcs.add(code);
                continue;
            }
            String rLoc = rec.location == null ? "" : rec.location.trim();
            if (locLow.length() > 0 && !locationMatches(rLoc, targetLoc)) {
                res.misplaced.add(rec);
            } else {
                res.matched.add(rec);
                expMap.remove(DatabaseHelper.normalizeHex(rec.epcHex));
            }
        }
        res.missing.addAll(expMap.values());
        return res;
    }

    private void fixMisplacedLocations() {
        if (lastAudit == null || lastAudit.misplaced.isEmpty()) return;
        final String targetLoc = selectedTargetLocation();
        if (targetLoc.length() == 0) {
            Ui.toast(this, "请先选择具体的目标位置");
            return;
        }
        final List<String> uuids = new ArrayList<>();
        for (ItemRecord r : lastAudit.misplaced) {
            if (r.uuid != null && r.uuid.length() > 0) uuids.add(r.uuid);
        }
        btnFixMisplaced.setEnabled(false);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final int updated = msClient.uhfFixLocations(uuids, targetLoc);
                    for (ItemRecord r : lastAudit.misplaced) {
                        r.location = targetLoc;
                        r.pendingSync = false;
                        db.upsertLocal(r);
                    }
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            btnFixMisplaced.setEnabled(true);
                            btnFixMisplaced.setVisibility(View.GONE);
                            Ui.toast(InventoryActivity.this, "已在 MoleculeStudio 修正 " + updated + " 瓶的位置为「" + targetLoc + "」");
                            runAudit();
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            btnFixMisplaced.setEnabled(true);
                            Ui.toast(InventoryActivity.this, "修正失败：" + e.getMessage());
                        }
                    });
                }
            }
        }, "ms-fix-loc").start();
    }

    private void refreshList() {
        displayCards.clear();
        displayObjects.clear();

        MoleculeStudioClient.AuditResult viewRes = lastAudit;
        if (viewRes == null) {
            List<String> epcs;
            synchronized (scannedMap) {
                epcs = new ArrayList<>(scannedMap.keySet());
            }
            viewRes = localAuditFallback(epcs, selectedTargetLocation());
        }

        updateTabStyles(
                viewRes.matched.size(),
                viewRes.missing.size(),
                viewRes.misplaced.size(),
                viewRes.unknownEpcs.size()
        );

        if (activeTab == 0) {
            for (ItemRecord r : viewRes.matched) {
                TagReading tr;
                synchronized (scannedMap) {
                    tr = scannedMap.get(DatabaseHelper.normalizeHex(r.epcHex));
                }
                String rssi = tr != null ? (" · RSSI " + tr.rssi) : "";
                displayCards.add(makeRecordCard("在位", 0xFFDCFCE7, Ui.COLOR_SUCCESS, 0xFF86EFAC, r, rssi));
                displayObjects.add(r);
            }
        } else if (activeTab == 1) {
            for (ItemRecord r : viewRes.missing) {
                displayCards.add(makeRecordCard("缺失 · 点此寻物", 0xFFFEE2E2, Ui.COLOR_DANGER, 0xFFFCA5A5, r, ""));
                displayObjects.add(r);
            }
        } else if (activeTab == 2) {
            for (ItemRecord r : viewRes.misplaced) {
                String origLoc = (r.location != null && r.location.trim().length() > 0) ? ("原位:" + r.location.trim()) : "错放";
                displayCards.add(makeRecordCard(origLoc, 0xFFFEF3C7, Ui.COLOR_WARN, 0xFFFCD34D, r, ""));
                displayObjects.add(r);
            }
        } else {
            for (String epc : viewRes.unknownEpcs) {
                displayCards.add(new AuditCardRow(
                        "未登记 · 点此入库", 0xFFF3E8FF, 0xFF6D28D9, 0xFFD8B4FE,
                        CodingCatalog.describeEpc(epc),
                        "EPC " + epc,
                        "点击立即录入 MoleculeStudio 试剂库"
                ));
                displayObjects.add(epc);
            }
        }
        listAdapter.notifyDataSetChanged();
    }

    private AuditCardRow makeRecordCard(String badge, int badgeBg, int badgeFg, int borderColor, ItemRecord r, String extra) {
        String casLine = (r.cas != null && r.cas.trim().length() > 0) ? ("CAS " + r.cas.trim()) : "无 CAS";
        if (r.spec != null && r.spec.trim().length() > 0) {
            casLine += "   |   " + r.spec.trim();
        }
        StringBuilder meta = new StringBuilder();
        if (r.brand != null && r.brand.trim().length() > 0) meta.append(r.brand.trim());
        if (r.location != null && r.location.trim().length() > 0) {
            if (meta.length() > 0) meta.append(" · ");
            meta.append(r.location.trim());
        }
        if (extra != null && extra.length() > 0) meta.append(extra);
        return new AuditCardRow(badge, badgeBg, badgeFg, borderColor, r.displayName(), casLine, meta.toString());
    }

    private final class AuditCardAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return displayCards.size();
        }

        @Override
        public Object getItem(int position) {
            return displayCards.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            AuditCardRow row = displayCards.get(position);
            LinearLayout outer = new LinearLayout(InventoryActivity.this);
            outer.setOrientation(LinearLayout.VERTICAL);
            int side = Ui.dp(InventoryActivity.this, 12);
            outer.setPadding(side, 0, side, 0);

            LinearLayout card = new LinearLayout(InventoryActivity.this);
            card.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.WHITE);
            bg.setCornerRadius(Ui.dp(InventoryActivity.this, 10));
            bg.setStroke(Ui.dp(InventoryActivity.this, 1), row.borderColor);
            card.setBackground(bg);
            int p = Ui.dp(InventoryActivity.this, 11);
            card.setPadding(p, Ui.dp(InventoryActivity.this, 9), p, Ui.dp(InventoryActivity.this, 9));

            // Top row: status badge
            TextView tvBadge = new TextView(InventoryActivity.this);
            tvBadge.setText(row.badge);
            tvBadge.setTextSize(13);
            tvBadge.setTypeface(Typeface.DEFAULT_BOLD);
            tvBadge.setTextColor(row.badgeFg);
            GradientDrawable bbg = new GradientDrawable();
            bbg.setColor(row.badgeBg);
            bbg.setCornerRadius(Ui.dp(InventoryActivity.this, 6));
            tvBadge.setBackground(bbg);
            tvBadge.setPadding(Ui.dp(InventoryActivity.this, 8), Ui.dp(InventoryActivity.this, 2),
                    Ui.dp(InventoryActivity.this, 8), Ui.dp(InventoryActivity.this, 2));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.bottomMargin = Ui.dp(InventoryActivity.this, 5);
            card.addView(tvBadge, blp);

            // Title: Large bold reagent name
            TextView tvTitle = new TextView(InventoryActivity.this);
            tvTitle.setText(row.title);
            tvTitle.setTextSize(17);
            tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
            tvTitle.setTextColor(Ui.COLOR_TEXT);
            tvTitle.setLineSpacing(Ui.dp(InventoryActivity.this, 2), 1.0f);
            card.addView(tvTitle);

            // CAS + Spec line
            if (row.casLine != null && row.casLine.length() > 0) {
                TextView tvCas = new TextView(InventoryActivity.this);
                tvCas.setText(row.casLine);
                tvCas.setTextSize(15);
                tvCas.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
                tvCas.setTextColor(Ui.COLOR_PRIMARY);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.topMargin = Ui.dp(InventoryActivity.this, 4);
                card.addView(tvCas, clp);
            }

            // Meta line (Brand · Location · RSSI)
            if (row.metaLine != null && row.metaLine.length() > 0) {
                TextView tvMeta = new TextView(InventoryActivity.this);
                tvMeta.setText(row.metaLine);
                tvMeta.setTextSize(14);
                tvMeta.setTextColor(0xFF334155);
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                mlp.topMargin = Ui.dp(InventoryActivity.this, 3);
                card.addView(tvMeta, mlp);
            }
            outer.addView(card, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return outer;
        }
    }

    private void onResultItemClick(int pos) {
        if (pos < 0 || pos >= displayObjects.size()) return;
        Object obj = displayObjects.get(pos);
        if (obj instanceof String) {
            final String epc = (String) obj;
            new AlertDialog.Builder(this)
                    .setTitle("未登记标签")
                    .setMessage("EPC: " + epc + "\n\n是否立即将该标签录入 MoleculeStudio 试剂库？")
                    .setPositiveButton("去入库", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            Intent i = new Intent(InventoryActivity.this, NewBottleActivity.class);
                            i.putExtra("epc", epc);
                            startActivity(i);
                        }
                    })
                    .setNegativeButton("取消", null)
                    .show();
        } else if (obj instanceof ItemRecord) {
            final ItemRecord rec = (ItemRecord) obj;
            String[] actions = {"寻物定位 (UHF 声音引导)", "编辑试剂信息"};
            new AlertDialog.Builder(this)
                    .setTitle(rec.displayName())
                    .setItems(actions, new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            if (which == 0) {
                                Intent i = new Intent(InventoryActivity.this, LocateActivity.class);
                                i.putExtra("epc", rec.epcHex);
                                i.putExtra("title", rec.displayName());
                                i.putExtra("location", rec.location);
                                startActivity(i);
                            } else {
                                Intent i = new Intent(InventoryActivity.this, ItemEditActivity.class);
                                i.putExtra("uuid", rec.uuid);
                                startActivity(i);
                            }
                        }
                    })
                    .show();
        }
    }
}
