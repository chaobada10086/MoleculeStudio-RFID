package com.lab.rfidinventory;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class MainActivity extends BaseActivity {
    private Spinner spActiveLib;
    private final List<MoleculeStudioClient.LibraryInfo> reagentLibs = new ArrayList<>();
    private final List<String> libNames = new ArrayList<>();
    private ArrayAdapter<String> libAdapter;
    private boolean suppressLibSelect = false;
    private TextView tvConn;
    private TextView tvStats;
    private TextView tvUhf;
    private Button btnSync;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = Ui.page(this, "MoleculeStudio 试剂库 UHF");

        LinearLayout statusCard = Ui.card(this);

        // Top active library switcher row
        LinearLayout libRow = Ui.row(this);
        TextView tvLibLbl = new TextView(this);
        tvLibLbl.setText("当前操作库：");
        tvLibLbl.setTextSize(15);
        tvLibLbl.setTypeface(Typeface.DEFAULT_BOLD);
        tvLibLbl.setTextColor(Ui.COLOR_PRIMARY);
        spActiveLib = new Spinner(this);
        libAdapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, libNames);
        spActiveLib.setAdapter(libAdapter);
        spActiveLib.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (suppressLibSelect) return;
                if (position < 0 || position >= reagentLibs.size()) return;
                MoleculeStudioClient.LibraryInfo picked = reagentLibs.get(position);
                if (!picked.id.equals(settings.getActiveLibId())) {
                    settings.setActiveLib(picked.id, picked.name);
                    Ui.toast(MainActivity.this, "已切换试剂库：" + picked.name + "，正在同步…");
                    refreshStatus();
                    syncNow();
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        Ui.addRowChild(this, libRow, tvLibLbl, 0f, 6);
        Ui.addRowChild(this, libRow, spActiveLib, 1f, 0);
        Ui.add(this, statusCard, libRow);

        tvConn = Ui.valueText(this, "检查连接状态…");
        tvStats = Ui.label(this, "");
        tvUhf = Ui.label(this, "");
        Ui.add(this, statusCard, tvConn);
        Ui.add(this, statusCard, tvStats);
        statusCard.addView(tvUhf);
        Ui.add(this, root, statusCard);

        Button btnConnect = Ui.button(this, "1. 连接 MoleculeStudio 主机");
        btnConnect.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, ConnectActivity.class));
            }
        });
        Ui.add(this, root, btnConnect);

        Button btnIntake = Ui.successButton(this, "2. 新瓶入库与绑定 UHF 标签");
        btnIntake.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, NewBottleActivity.class));
            }
        });
        Ui.add(this, root, btnIntake);

        Button btnInventory = Ui.warnButton(this, "3. UHF 盘点与位置核对");
        btnInventory.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, InventoryActivity.class));
            }
        });
        Ui.add(this, root, btnInventory);

        Button btnSearch = Ui.button(this, "4. 查找试剂 / 寻物定位");
        btnSearch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, ItemListActivity.class));
            }
        });
        Ui.add(this, root, btnSearch);

        Button btnDiscard = Ui.dangerButton(this, "5. 丢弃（扫码标为空瓶已丢弃 / 撤回）");
        btnDiscard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, DiscardActivity.class));
            }
        });
        Ui.add(this, root, btnDiscard);

        LinearLayout row = Ui.row(this);
        Button btnTagTools = Ui.secondaryButton(this, "UHF 标签读写");
        btnTagTools.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, TagToolsActivity.class));
            }
        });
        Button btnSettings = Ui.secondaryButton(this, "UHF 功率设置");
        btnSettings.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, SettingsActivity.class));
            }
        });
        Ui.addRowChild(this, row, btnTagTools, 1f, 6);
        Ui.addRowChild(this, row, btnSettings, 1f, 0);
        Ui.add(this, root, row);

        btnSync = Ui.secondaryButton(this, "立即同步 MoleculeStudio 库存");
        btnSync.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                syncNow();
            }
        });
        Ui.add(this, root, btnSync);

        TextView tip = Ui.label(this,
                "提示：在电脑端打开 MoleculeStudio 的「数据库」即可自动开启局域网服务（默认端口 18680）。" +
                        "手持机支持局域网自动发现，入库与盘点均直连同步；断网时自动暂存本地队列。\n版本 3.0.0 · Android 6.0+ 兼容");
        Ui.add(this, root, tip);

        setContentView(Ui.wrapScroll(this, root));
        refreshStatus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
        loadLibrariesInBackground();
    }

    private void loadLibrariesInBackground() {
        if (settings.getServerUrl().length() == 0) {
            suppressLibSelect = true;
            reagentLibs.clear();
            libNames.clear();
            libNames.add("未连接主机");
            libAdapter.notifyDataSetChanged();
            suppressLibSelect = false;
            return;
        }
        String curName = settings.getActiveLibName();
        if (libNames.isEmpty()) {
            suppressLibSelect = true;
            libNames.add(curName.length() > 0 ? curName : "加载试剂库列表…");
            libAdapter.notifyDataSetChanged();
            suppressLibSelect = false;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final List<MoleculeStudioClient.LibraryInfo> libs = msClient.fetchReagentLibraries();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (libs == null || libs.isEmpty()) return;
                            suppressLibSelect = true;
                            reagentLibs.clear();
                            libNames.clear();
                            String curId = settings.getActiveLibId();
                            int selIdx = 0;
                            for (int i = 0; i < libs.size(); i++) {
                                MoleculeStudioClient.LibraryInfo li = libs.get(i);
                                reagentLibs.add(li);
                                libNames.add(li.name);
                                if (li.id.equals(curId)) selIdx = i;
                            }
                            libAdapter.notifyDataSetChanged();
                            spActiveLib.setSelection(selIdx, false);
                            suppressLibSelect = false;
                        }
                    });
                } catch (Exception ignored) {
                }
            }
        }, "ms-fetch-libs").start();
    }

    private void refreshStatus() {
        String url = settings.getServerUrl();
        String libName = settings.getActiveLibName();
        if (url.length() == 0) {
            tvConn.setText("未连接 MoleculeStudio（请点击上方「连接主机」）");
            tvConn.setTextColor(Ui.COLOR_DANGER);
        } else {
            String libText = libName.length() > 0 ? (" · 试剂库：" + libName) : "";
            tvConn.setText("已配置：" + url + libText);
            tvConn.setTextColor(Ui.COLOR_PRIMARY);
        }

        int total = db.countAll();
        int pending = db.countPendingSync();
        long last = settings.getLastSyncAt();
        String lastStr = last == 0L ? "尚未同步" : new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date(last));
        String stats = "本地缓存：" + total + " 瓶 | 上次同步：" + lastStr;
        if (pending > 0) {
            stats += " | 待上传：" + pending + " 条";
            tvStats.setTextColor(Ui.COLOR_WARN);
        } else {
            tvStats.setTextColor(Ui.COLOR_MUTED);
        }
        tvStats.setText(stats);

        boolean sdk = rfid.isSdkPresent();
        tvUhf.setText(sdk
                ? ("原厂 UHF SDK 已就绪 · 128bit UHF 贴纸（读 " + settings.getReadPower() + " / 盘 " + settings.getInventoryPower() + " / 写 " + settings.getWritePower() + " dBm）")
                : "未检测到原厂 UHF SDK（仅可在普通手机上测试联网功能）");
        tvUhf.setTextColor(sdk ? Ui.COLOR_SUCCESS : Ui.COLOR_MUTED);
    }

    private void syncNow() {
        if (settings.getServerUrl().length() == 0) {
            Ui.toast(this, "请先连接 MoleculeStudio 主机");
            startActivity(new Intent(this, ConnectActivity.class));
            return;
        }
        btnSync.setEnabled(false);
        btnSync.setText("正在同步 MoleculeStudio…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final MoleculeStudioClient.SyncSummary sum = msClient.syncWithServer(db);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            btnSync.setEnabled(true);
                            btnSync.setText("立即同步 MoleculeStudio 库存");
                            refreshStatus();
                            String msg = "同步完成：拉取 " + sum.pulledCount + " 瓶";
                            if (sum.pushedCount > 0) msg += "，上传 " + sum.pushedCount + " 条";
                            if (sum.failedPushCount > 0) msg += "，失败 " + sum.failedPushCount + " 条(" + sum.lastPushError + ")";
                            Ui.toast(MainActivity.this, msg);
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            btnSync.setEnabled(true);
                            btnSync.setText("立即同步 MoleculeStudio 库存");
                            Ui.toast(MainActivity.this, "同步失败：" + e.getMessage());
                        }
                    });
                }
            }
        }, "ms-sync").start();
    }
}
