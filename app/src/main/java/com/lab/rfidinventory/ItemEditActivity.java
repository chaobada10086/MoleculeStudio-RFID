package com.lab.rfidinventory;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;

import java.util.List;

public final class ItemEditActivity extends BaseActivity {
    private ItemRecord record;
    private EditText etCas;
    private EditText etNameZh;
    private EditText etNameEn;
    private EditText etBrand;
    private EditText etSpec;
    private EditText etPurity;
    private EditText etQuantity;
    private EditText etLocation;
    private Spinner spStatus;
    private EditText etEpc;
    private EditText etNotes;
    private Button btnSave;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String uuid = getIntent().getStringExtra("uuid");
        record = db.findByUuid(uuid);
        if (record == null) {
            Ui.toast(this, "未找到该试剂记录");
            finish();
            return;
        }

        LinearLayout root = Ui.page(this, "编辑试剂");
        LinearLayout card = Ui.card(this);

        Ui.add(this, card, Ui.label(this, "CAS 号"));
        etCas = Ui.input(this, "CAS 号");
        etCas.setText(record.cas);
        Ui.add(this, card, etCas);

        Ui.add(this, card, Ui.label(this, "中文名称"));
        etNameZh = Ui.input(this, "中文名称");
        etNameZh.setText(record.nameZh);
        Ui.add(this, card, etNameZh);

        Ui.add(this, card, Ui.label(this, "英文名称"));
        etNameEn = Ui.input(this, "英文名称");
        etNameEn.setText(record.nameEn);
        Ui.add(this, card, etNameEn);

        LinearLayout r1 = Ui.row(this);
        etBrand = Ui.input(this, "品牌");
        etBrand.setText(record.brand);
        etPurity = Ui.input(this, "纯度");
        etPurity.setText(record.purity);
        Ui.addRowChild(this, r1, etBrand, 1f, 6);
        Ui.addRowChild(this, r1, etPurity, 1f, 0);
        Ui.add(this, card, r1);

        LinearLayout r2 = Ui.row(this);
        etSpec = Ui.input(this, "规格如 25g");
        etSpec.setText(record.spec);
        etQuantity = Ui.input(this, "数量");
        etQuantity.setText(record.quantity);
        Ui.addRowChild(this, r2, etSpec, 1.3f, 6);
        Ui.addRowChild(this, r2, etQuantity, 0.7f, 0);
        Ui.add(this, card, r2);

        Ui.add(this, card, Ui.label(this, "存放位置"));
        etLocation = Ui.input(this, "存放位置");
        etLocation.setText(record.location);
        Ui.add(this, card, etLocation);

        Ui.add(this, card, Ui.label(this, "库存状态"));
        spStatus = new Spinner(this);
        spStatus.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, CodingCatalog.STATUSES));
        for (int i = 0; i < CodingCatalog.STATUSES.length; i++) {
            if (CodingCatalog.STATUSES[i].equals(record.status)) {
                spStatus.setSelection(i);
                break;
            }
        }
        Ui.add(this, card, spStatus);

        Ui.add(this, card, Ui.label(this, "UHF EPC 编号"));
        LinearLayout epcRow = Ui.row(this);
        etEpc = Ui.input(this, "24 位十六进制 EPC");
        etEpc.setText(record.epcHex);
        Button btnScan = Ui.secondaryButton(this, "扫描绑定");
        btnScan.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                scanTagForEdit();
            }
        });
        Ui.addRowChild(this, epcRow, etEpc, 1.6f, 6);
        Ui.addRowChild(this, epcRow, btnScan, 0.8f, 0);
        Ui.add(this, card, epcRow);

        Ui.add(this, card, Ui.label(this, "备注"));
        etNotes = Ui.input(this, "备注");
        etNotes.setText(record.notes);
        card.addView(etNotes);

        Ui.add(this, root, card);

        btnSave = Ui.successButton(this, "保存并同步到 MoleculeStudio");
        btnSave.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveChanges();
            }
        });
        Ui.add(this, root, btnSave);

        Button btnEmpty = Ui.warnButton(this, "一键标记为「已空瓶」");
        btnEmpty.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                spStatus.setSelection(1);
                saveChanges();
            }
        });
        Ui.add(this, root, btnEmpty);

        Button btnDelete = Ui.dangerButton(this, "删除该试剂记录");
        btnDelete.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmDelete();
            }
        });
        Ui.add(this, root, btnDelete);

        setContentView(Ui.wrapScroll(this, root));
    }

    private void scanTagForEdit() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    rfid.ensureConnected();
                    rfid.setPower(settings.getReadPower());
                    final List<TagReading> tags = rfid.inventoryBurst(450);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (tags.isEmpty()) {
                                Ui.toast(ItemEditActivity.this, "未扫到标签");
                            } else {
                                etEpc.setText(tags.get(0).epc);
                                Ui.toast(ItemEditActivity.this, "已读取最近标签：" + tags.get(0).epc);
                            }
                        }
                    });
                } catch (final Exception e) {
                    Ui.toast(ItemEditActivity.this, "扫描失败：" + e.getMessage());
                }
            }
        }).start();
    }

    private void saveChanges() {
        record.cas = CodingCatalog.formatCas(etCas.getText().toString());
        record.nameZh = etNameZh.getText().toString().trim();
        record.nameEn = etNameEn.getText().toString().trim();
        record.brand = etBrand.getText().toString().trim();
        record.purity = etPurity.getText().toString().trim();
        record.spec = etSpec.getText().toString().trim();
        record.quantity = etQuantity.getText().toString().trim();
        record.location = etLocation.getText().toString().trim();
        record.status = String.valueOf(spStatus.getSelectedItem());
        record.epcHex = DatabaseHelper.normalizeHex(etEpc.getText().toString());
        record.notes = etNotes.getText().toString().trim();

        btnSave.setEnabled(false);
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean synced = false;
                String err = "";
                ItemRecord out = record;
                if (settings.getServerUrl().length() > 0) {
                    try {
                        out = msClient.upsertReagent(record);
                        out.pendingSync = false;
                        synced = true;
                    } catch (Exception e) {
                        err = e.getMessage();
                        out.pendingSync = true;
                    }
                } else {
                    out.pendingSync = true;
                }
                db.upsertLocal(out);
                final boolean ok = synced;
                final String ferr = err;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        btnSave.setEnabled(true);
                        Ui.toast(ItemEditActivity.this, ok ? "已同步更新到 MoleculeStudio" : ("已保存到本地待同步：" + ferr));
                        finish();
                    }
                });
            }
        }).start();
    }

    private void confirmDelete() {
        new AlertDialog.Builder(this)
                .setTitle("确认删除")
                .setMessage("确定要从试剂库中删除「" + record.displayName() + "」吗？")
                .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    if (settings.getServerUrl().length() > 0) {
                                        msClient.deleteReagent(record.uuid);
                                    }
                                    db.deleteLocal(record.uuid);
                                    runOnUiThread(new Runnable() {
                                        @Override
                                        public void run() {
                                            Ui.toast(ItemEditActivity.this, "已删除");
                                            finish();
                                        }
                                    });
                                } catch (final Exception e) {
                                    Ui.toast(ItemEditActivity.this, "删除失败：" + e.getMessage());
                                }
                            }
                        }).start();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }
}
