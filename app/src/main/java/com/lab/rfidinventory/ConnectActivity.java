package com.lab.rfidinventory;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Discovers, authenticates (4-digit PIN or owner approval), and selects a MoleculeStudio reagent library.
 */
public final class ConnectActivity extends BaseActivity {
    private EditText etUrl;
    private EditText etPin;
    private EditText etMemberName;
    private TextView tvStatus;
    private Spinner spLibraries;
    private Button btnDiscover;
    private Button btnConnect;
    private Button btnRequestJoin;
    private Button btnSavePull;
    private final List<MoleculeStudioClient.LibraryInfo> libraries = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = Ui.page(this, "连接 MoleculeStudio");

        LinearLayout card1 = Ui.card(this);
        Ui.add(this, card1, Ui.heading(this, "步骤 1：查找或输入主机地址"));
        btnDiscover = Ui.button(this, "局域网自动发现 MoleculeStudio");
        btnDiscover.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                discoverHosts();
            }
        });
        Ui.add(this, card1, btnDiscover);

        Ui.add(this, card1, Ui.label(this, "MoleculeStudio 地址（例如 http://192.168.1.20:18680）"));
        etUrl = Ui.input(this, "http://192.168.1.20:18680");
        etUrl.setText(settings.getServerUrl());
        Ui.add(this, card1, etUrl);

        Ui.add(this, card1, Ui.label(this, "4 位局域网访问密码（PIN，在电脑端「局域网共享」查看）"));
        etPin = Ui.input(this, "例如 1234（若未设密码可留空）");
        etPin.setInputType(InputType.TYPE_CLASS_NUMBER);
        etPin.setText(settings.getPin());
        Ui.add(this, card1, etPin);

        Ui.add(this, card1, Ui.label(this, "本机名称（显示在电脑端成员列表中）"));
        etMemberName = Ui.input(this, "UHF手持机");
        etMemberName.setText(settings.getMemberName());
        Ui.add(this, card1, etMemberName);

        LinearLayout btnRow = Ui.row(this);
        btnConnect = Ui.successButton(this, "连接并验证");
        btnConnect.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                connectAndVerify();
            }
        });
        btnRequestJoin = Ui.secondaryButton(this, "申请主机同意");
        btnRequestJoin.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sendJoinRequest();
            }
        });
        Ui.addRowChild(this, btnRow, btnConnect, 1f, 6);
        Ui.addRowChild(this, btnRow, btnRequestJoin, 1f, 0);
        Ui.add(this, card1, btnRow);

        tvStatus = Ui.label(this, "尚未测试连接");
        card1.addView(tvStatus);
        Ui.add(this, root, card1);

        LinearLayout card2 = Ui.card(this);
        Ui.add(this, card2, Ui.heading(this, "步骤 2：选择试剂库并拉取缓存"));
        spLibraries = new Spinner(this);
        Ui.add(this, card2, spLibraries);

        btnSavePull = Ui.button(this, "使用所选试剂库并立即同步");
        btnSavePull.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveLibraryAndSync();
            }
        });
        card2.addView(btnSavePull);
        Ui.add(this, root, card2);

        TextView permTip = Ui.label(this,
                "权限说明：首次用 4 位密码加入后，MoleculeStudio 默认分配「只读」权限。" +
                        "如需手持机直接入库和修正盘点位置，请在电脑端 MoleculeStudio「数据库 → 成员管理」中为本手持机开启「允许修改」。");
        Ui.add(this, root, permTip);

        setContentView(Ui.wrapScroll(this, root));
        updateLibrarySpinner();
    }

    private void saveInputsToSettings() {
        settings.setServerUrl(etUrl.getText().toString());
        settings.setPin(etPin.getText().toString());
        settings.setMemberName(etMemberName.getText().toString());
    }

    private void discoverHosts() {
        btnDiscover.setEnabled(false);
        btnDiscover.setText("正在扫描局域网 (UDP 18681)…");
        tvStatus.setText("正在广播发现 MoleculeStudio 主机…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<MoleculeStudioClient.DiscoveredHost> hosts = msClient.discoverLanHosts(1800);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        btnDiscover.setEnabled(true);
                        btnDiscover.setText("局域网自动发现 MoleculeStudio");
                        if (hosts.isEmpty()) {
                            tvStatus.setText("未发现主机。请确认电脑与手持机在同一 Wi-Fi，且电脑端 MoleculeStudio 已打开「数据库」并开启局域网共享。");
                            tvStatus.setTextColor(Ui.COLOR_WARN);
                            return;
                        }
                        if (hosts.size() == 1) {
                            MoleculeStudioClient.DiscoveredHost h = hosts.get(0);
                            etUrl.setText(h.url());
                            tvStatus.setText("已发现主机：" + h.toString() + "，请点击「连接并验证」");
                            tvStatus.setTextColor(Ui.COLOR_SUCCESS);
                            return;
                        }
                        String[] labels = new String[hosts.size()];
                        for (int i = 0; i < hosts.size(); i++) labels[i] = hosts.get(i).toString();
                        new AlertDialog.Builder(ConnectActivity.this)
                                .setTitle("选择 MoleculeStudio 主机")
                                .setItems(labels, new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface dialog, int which) {
                                        MoleculeStudioClient.DiscoveredHost h = hosts.get(which);
                                        etUrl.setText(h.url());
                                        tvStatus.setText("已选择：" + h.toString());
                                        tvStatus.setTextColor(Ui.COLOR_SUCCESS);
                                    }
                                })
                                .show();
                    }
                });
            }
        }, "ms-discover").start();
    }

    private void connectAndVerify() {
        saveInputsToSettings();
        if (settings.getServerUrl().length() == 0) {
            Ui.toast(this, "请先输入或自动发现主机地址");
            return;
        }
        btnConnect.setEnabled(false);
        tvStatus.setText("正在连接并验证…");
        tvStatus.setTextColor(Ui.COLOR_MUTED);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    msClient.checkHealth(settings.getServerUrl());
                    String pin = settings.getPin();
                    if (pin.length() == 4) {
                        msClient.joinWithPin(pin);
                    }
                    final MoleculeStudioClient.ClientStatus info = msClient.getClientInfo();
                    if (!info.authorized) {
                        throw new Exception("未授权：" + ("PENDING_APPROVAL".equals(info.error)
                                ? "已提交申请，等待电脑端同意"
                                : "请输入正确的 4 位访问密码，或点击「申请主机同意」"));
                    }
                    final List<MoleculeStudioClient.LibraryInfo> libs = msClient.fetchReagentLibraries();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            btnConnect.setEnabled(true);
                            libraries.clear();
                            libraries.addAll(libs);
                            updateLibrarySpinner();
                            if (info.canEdit) {
                                tvStatus.setText("连接成功！当前权限：可读写（支持直接入库与盘点修正）。共找到 " + libs.size() + " 个试剂库。");
                                tvStatus.setTextColor(Ui.COLOR_SUCCESS);
                            } else {
                                tvStatus.setText("连接成功（当前为只读权限）。可查询/盘点核对；如需直接入库，请在电脑端 MoleculeStudio 开启本机「允许修改」权限。");
                                tvStatus.setTextColor(Ui.COLOR_WARN);
                            }
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            btnConnect.setEnabled(true);
                            tvStatus.setText("连接失败：" + e.getMessage());
                            tvStatus.setTextColor(Ui.COLOR_DANGER);
                        }
                    });
                }
            }
        }, "ms-connect").start();
    }

    private void sendJoinRequest() {
        saveInputsToSettings();
        if (settings.getServerUrl().length() == 0) {
            Ui.toast(this, "请先输入主机地址");
            return;
        }
        btnRequestJoin.setEnabled(false);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    msClient.requestJoin();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            btnRequestJoin.setEnabled(true);
                            tvStatus.setText("已向主机发送加入申请！请在电脑端 MoleculeStudio「成员管理」中点击同意，并勾选「允许修改」，然后再次点击「连接并验证」。");
                            tvStatus.setTextColor(Ui.COLOR_PRIMARY);
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            btnRequestJoin.setEnabled(true);
                            tvStatus.setText("申请失败：" + e.getMessage());
                            tvStatus.setTextColor(Ui.COLOR_DANGER);
                        }
                    });
                }
            }
        }, "ms-join-req").start();
    }

    private void updateLibrarySpinner() {
        List<String> names = new ArrayList<>();
        int sel = 0;
        String activeId = settings.getActiveLibId();
        if (libraries.isEmpty()) {
            if (activeId.length() > 0) {
                names.add(settings.getActiveLibName() + " (" + activeId + ")");
            } else {
                names.add("（请先点击上方「连接并验证」）");
            }
        } else {
            for (int i = 0; i < libraries.size(); i++) {
                MoleculeStudioClient.LibraryInfo li = libraries.get(i);
                names.add(li.toString());
                if (li.id.equals(activeId)) sel = i;
            }
        }
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names);
        spLibraries.setAdapter(ad);
        spLibraries.setSelection(sel);
    }

    private void saveLibraryAndSync() {
        saveInputsToSettings();
        if (!libraries.isEmpty()) {
            int idx = spLibraries.getSelectedItemPosition();
            if (idx >= 0 && idx < libraries.size()) {
                MoleculeStudioClient.LibraryInfo chosen = libraries.get(idx);
                settings.setActiveLib(chosen.id, chosen.name);
            }
        }
        btnSavePull.setEnabled(false);
        btnSavePull.setText("正在同步库存…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final MoleculeStudioClient.SyncSummary sum = msClient.syncWithServer(db);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            btnSavePull.setEnabled(true);
                            btnSavePull.setText("使用所选试剂库并立即同步");
                            Ui.toast(ConnectActivity.this, "同步成功！已缓存 " + sum.pulledCount + " 瓶试剂");
                            finish();
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            btnSavePull.setEnabled(true);
                            btnSavePull.setText("使用所选试剂库并立即同步");
                            tvStatus.setText("同步失败：" + e.getMessage());
                            tvStatus.setTextColor(Ui.COLOR_DANGER);
                        }
                    });
                }
            }
        }, "ms-save-sync").start();
    }
}
