package com.lab.rfidinventory;

import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.List;

/**
 * Geiger-counter style UHF bottle locator using live RSSI strength and audio beeps.
 */
public final class LocateActivity extends BaseActivity {
    private String targetEpc = "";
    private TextView tvRssi;
    private ProgressBar progressBar;
    private Button btnToggle;
    private boolean locating = false;
    private ToneGenerator tone;
    private long lastBeepAt = 0L;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        targetEpc = DatabaseHelper.normalizeHex(getIntent().getStringExtra("epc"));
        String title = getIntent().getStringExtra("title");
        String location = getIntent().getStringExtra("location");

        try {
            tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 90);
        } catch (Throwable ignored) {
        }

        LinearLayout root = Ui.page(this, "UHF 寻物定位");
        LinearLayout card = Ui.card(this);
        Ui.add(this, card, Ui.heading(this, title != null && title.length() > 0 ? title : "目标试剂"));
        Ui.add(this, card, Ui.label(this, "登记位置：" + (location != null && location.length() > 0 ? location : "未填")));
        Ui.add(this, card, Ui.label(this, "目标 EPC：" + targetEpc));

        tvRssi = Ui.heading(this, "等待开始寻物（功率 " + settings.getLocatePower() + " dBm）");
        tvRssi.setTextSize(22);
        tvRssi.setTextColor(Ui.COLOR_PRIMARY);
        Ui.add(this, card, tvRssi);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgress(0);
        Ui.add(this, card, progressBar);

        btnToggle = Ui.successButton(this, "开始寻物 (扣扳机)");
        btnToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (locating) stopLocate();
                else startLocate();
            }
        });
        card.addView(btnToggle);
        Ui.add(this, root, card);

        setContentView(Ui.wrapScroll(this, root));
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (isTriggerKey(keyCode) && event.getRepeatCount() == 0) {
            if (locating) stopLocate();
            else startLocate();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopLocate();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopLocate();
        if (tone != null) {
            try {
                tone.release();
            } catch (Throwable ignored) {
            }
        }
    }

    private void startLocate() {
        if (targetEpc.length() == 0) {
            Ui.toast(this, "缺少目标 EPC");
            return;
        }
        locating = true;
        btnToggle.setText("停止寻物");
        tvRssi.setText("正在搜索信号…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    rfid.ensureConnected();
                    rfid.setPower(settings.getLocatePower());
                    rfid.startLoop(180, new RfidManager.ScanListener() {
                        @Override
                        public void onTags(List<TagReading> tags) {
                            TagReading hit = null;
                            if (tags != null) {
                                for (TagReading t : tags) {
                                    if (targetEpc.equals(t.epc)) {
                                        hit = t;
                                        break;
                                    }
                                }
                            }
                            final TagReading found = hit;
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    if (found == null) {
                                        progressBar.setProgress(Math.max(0, progressBar.getProgress() - 12));
                                        tvRssi.setText("未检测到目标…（移动天线扫描）");
                                        return;
                                    }
                                    // Map RSSI (-85..-25 dBm) to 0..100%
                                    int pct = Math.max(5, Math.min(100, (found.rssi + 85) * 100 / 60));
                                    progressBar.setProgress(pct);
                                    tvRssi.setText("信号强度：" + pct + "%  (RSSI " + found.rssi + " dBm)");
                                    long now = System.currentTimeMillis();
                                    long interval = Math.max(90L, 650L - pct * 5L);
                                    if (tone != null && now - lastBeepAt >= interval) {
                                        lastBeepAt = now;
                                        try {
                                            tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 55);
                                        } catch (Throwable ignored) {
                                        }
                                    }
                                }
                            });
                        }

                        @Override
                        public void onError(final String message) {
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    stopLocate();
                                    tvRssi.setText("错误：" + message);
                                }
                            });
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            stopLocate();
                            tvRssi.setText("启动失败：" + e.getMessage());
                        }
                    });
                }
            }
        }).start();
    }

    private void stopLocate() {
        if (!locating) return;
        locating = false;
        rfid.stopLoop();
        btnToggle.setText("开始寻物 (扣扳机)");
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
}
