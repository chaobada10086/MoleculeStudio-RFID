package com.lab.rfidinventory;

import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class SettingsActivity extends BaseActivity {
    private EditText etModule;
    private EditText etReadPower;
    private EditText etLocatePower;
    private EditText etWritePower;
    private EditText etInvPower;
    private TextView tvTest;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = Ui.page(this, "UHF 功率与设备设置");

        LinearLayout chipCard = Ui.card(this);
        Ui.add(this, chipCard, Ui.heading(this, "128bit UHF 贴纸模式"));
        chipCard.addView(Ui.label(this, "编码格式：128bit (32位十六进制) = MS标志(16b) + CAS(40b) + 品牌码(12b) + 单位(4b) + 位置码(16b) + 规格×10(16b) + 序号(8b) + CRC16(16b)。\n默认仅写入空白乱码新标签，自动跳过已写入的旧瓶。"));
        Ui.add(this, root, chipCard);

        LinearLayout card = Ui.card(this);
        Ui.add(this, card, Ui.heading(this, "UHF 射频功率配置（5–30 dBm）"));

        etModule = numInput("模块类型（手持机内置 UHF 固定为 1）", settings.getModuleType());
        etReadPower = numInput("常规读卡功率（默认 26）", settings.getReadPower());
        etLocatePower = numInput("寻物定位功率（默认 30）", settings.getLocatePower());
        etWritePower = numInput("写标签功率（默认 26，写单张贴近建议 15–26）", settings.getWritePower());
        etInvPower = numInput("按盒盘点功率（默认 10，防误读相邻盒子）", settings.getInventoryPower());

        Ui.add(this, card, Ui.label(this, "模块类型（内置 UHF = 1）"));
        Ui.add(this, card, etModule);
        Ui.add(this, card, Ui.label(this, "常规读卡功率 (dBm)"));
        Ui.add(this, card, etReadPower);
        Ui.add(this, card, Ui.label(this, "寻物定位功率 (dBm)"));
        Ui.add(this, card, etLocatePower);
        Ui.add(this, card, Ui.label(this, "写标签功率 (dBm)"));
        Ui.add(this, card, etWritePower);
        Ui.add(this, card, Ui.label(this, "按盒盘点功率 (dBm)"));
        Ui.add(this, card, etInvPower);

        Button btnSave = Ui.successButton(this, "保存 UHF 设置");
        btnSave.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                save();
            }
        });
        Ui.add(this, card, btnSave);

        Button btnTest = Ui.button(this, "测试连接内置 UHF 模块");
        btnTest.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                testUhf();
            }
        });
        Ui.add(this, card, btnTest);

        tvTest = Ui.label(this, "设备 ID：" + settings.getMemberId());
        card.addView(tvTest);
        Ui.add(this, root, card);

        setContentView(Ui.wrapScroll(this, root));
    }

    private EditText numInput(String hint, int val) {
        EditText et = Ui.input(this, hint);
        et.setInputType(InputType.TYPE_CLASS_NUMBER);
        et.setText(String.valueOf(val));
        return et;
    }

    private int parseIntOr(EditText et, int fallback) {
        try {
            return Integer.parseInt(et.getText().toString().trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private void save() {
        int m = parseIntOr(etModule, 1);
        int rp = parseIntOr(etReadPower, 26);
        int lp = parseIntOr(etLocatePower, 30);
        int wp = parseIntOr(etWritePower, 26);
        int ip = parseIntOr(etInvPower, 10);
        settings.saveUhfSettings(m, rp, lp, wp, ip);
        rfid.disconnect();
        Ui.toast(this, "UHF 参数已保存");
    }

    private void testUhf() {
        save();
        tvTest.setText("正在连接内置 UHF 读写器…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    rfid.ensureConnected();
                    rfid.setPower(settings.getReadPower());
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            tvTest.setText("内置 UHF 读写器连接成功！（已设置功率 " + settings.getReadPower() + " dBm）");
                            tvTest.setTextColor(Ui.COLOR_SUCCESS);
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            tvTest.setText("连接失败：" + e.getMessage());
                            tvTest.setTextColor(Ui.COLOR_DANGER);
                        }
                    });
                }
            }
        }).start();
    }
}
