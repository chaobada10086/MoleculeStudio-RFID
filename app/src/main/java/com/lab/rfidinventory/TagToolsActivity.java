package com.lab.rfidinventory;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * Quick UHF tag reader (Card UI matching DiscardActivity) and EPC writer tool.
 */
public final class TagToolsActivity extends BaseActivity {
    private Button btnRead;
    private TextView tvReadStatus;
    private LinearLayout cardsContainer;
    private EditText etWriteEpc;
    private TextView tvWriteStatus;
    private ToneGenerator tone;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 80);
        } catch (Throwable ignored) {
        }

        LinearLayout root = Ui.page(this, "UHF 标签读写工具");

        // Top scan control card
        LinearLayout topCard = Ui.card(this);
        btnRead = Ui.button(this, "单次扫描附近标签 (扣动扳机)");
        btnRead.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                scanNearby();
            }
        });
        Ui.add(this, topCard, btnRead);

        tvReadStatus = Ui.label(this, "将枪头靠近标签，扣动扳机或点上方按钮扫描");
        tvReadStatus.setTextSize(14);
        topCard.addView(tvReadStatus);
        Ui.add(this, root, topCard);

        // Dynamic cards container (same high-contrast Card UI as DiscardActivity)
        cardsContainer = new LinearLayout(this);
        cardsContainer.setOrientation(LinearLayout.VERTICAL);
        Ui.add(this, root, cardsContainer);

        // Write 128bit UHF tag card
        LinearLayout writeCard = Ui.card(this);
        Ui.add(this, writeCard, Ui.heading(this, "写入 128bit UHF 贴纸"));
        etWriteEpc = Ui.input(this, "32 位十六进制 128bit EPC（点上方卡片可填入）");
        Ui.add(this, writeCard, etWriteEpc);

        LinearLayout row = Ui.row(this);
        Button btnWriteBlank = Ui.successButton(this, "仅写空白新标签");
        btnWriteBlank.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                writeEpcNow(true);
            }
        });
        Button btnWriteForce = Ui.warnButton(this, "强制覆写最强标签");
        btnWriteForce.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                writeEpcNow(false);
            }
        });
        Ui.addRowChild(this, row, btnWriteBlank, 1f, 6);
        Ui.addRowChild(this, row, btnWriteForce, 1f, 0);
        Ui.add(this, writeCard, row);

        tvWriteStatus = Ui.label(this, "默认建议点「仅写空白新标签」，将自动跳过已编码旧瓶（写入功率 " + settings.getWritePower() + " dBm）。");
        writeCard.addView(tvWriteStatus);
        Ui.add(this, root, writeCard);

        setContentView(Ui.wrapScroll(this, root));
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (tone != null) {
            try {
                tone.release();
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (isTriggerKey(keyCode) && event.getRepeatCount() == 0) {
            scanNearby();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void scanNearby() {
        btnRead.setEnabled(false);
        tvReadStatus.setText("正在扫描附近 UHF 标签…");
        tvReadStatus.setTextColor(Ui.COLOR_PRIMARY);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    rfid.ensureConnected();
                    try {
                        rfid.setPower(settings.getReadPower());
                    } catch (Exception ignored) {
                    }
                    final List<TagReading> tags = rfid.inventoryBurst(500);
                    if (tags != null && !tags.isEmpty() && tone != null) {
                        try {
                            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 55);
                        } catch (Throwable ignored) {
                        }
                    }
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            btnRead.setEnabled(true);
                            cardsContainer.removeAllViews();
                            if (tags == null || tags.isEmpty()) {
                                tvReadStatus.setText("未读到任何标签，请将枪头贴近瓶身重试");
                                tvReadStatus.setTextColor(Ui.COLOR_WARN);
                                return;
                            }
                            tvReadStatus.setText("共读到 " + tags.size() + " 张标签（按信号强弱排序，点击卡片可填入 EPC）");
                            tvReadStatus.setTextColor(Ui.COLOR_SUCCESS);
                            int limit = Math.min(tags.size(), 15);
                            for (int i = 0; i < limit; i++) {
                                TagReading t = tags.get(i);
                                ItemRecord rec = db.findByEpc(t.epc);
                                cardsContainer.addView(buildTagCard(i + 1, t, rec));
                            }
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            btnRead.setEnabled(true);
                            tvReadStatus.setText("读取失败：" + e.getMessage());
                            tvReadStatus.setTextColor(Ui.COLOR_DANGER);
                        }
                    });
                }
            }
        }, "uhf-tagtools-scan").start();
    }

    private View buildTagCard(int rank, final TagReading t, ItemRecord rec) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(Ui.dp(this, 10));

        String st = rec != null && rec.status != null && rec.status.trim().length() > 0 ? rec.status.trim() : "";
        boolean isDiscarded = "空瓶已丢弃".equals(st) || "已空瓶".equals(st) || "已用完".equals(st);
        int borderCol = (rec == null) ? 0xFFD8B4FE : (isDiscarded ? 0xFFFCA5A5 : 0xFF86EFAC);
        bg.setStroke(Ui.dp(this, 2), borderCol);
        card.setBackground(bg);
        int p = Ui.dp(this, 12);
        card.setPadding(p, Ui.dp(this, 10), p, Ui.dp(this, 10));

        // Top badge row: #rank · RSSI + status badge
        LinearLayout badgeRow = Ui.row(this);
        TextView tvRank = new TextView(this);
        tvRank.setText("#" + rank + "  ·  RSSI " + t.rssi);
        tvRank.setTextSize(13);
        tvRank.setTypeface(Typeface.DEFAULT_BOLD);
        tvRank.setTextColor(Ui.COLOR_MUTED);
        Ui.addRowChild(this, badgeRow, tvRank, 1f, 6);

        TextView tvBadge = new TextView(this);
        if (rec == null) {
            tvBadge.setText("未登记标签");
            tvBadge.setTextColor(0xFF6D28D9);
            setPillBg(tvBadge, 0xFFF3E8FF);
        } else if (isDiscarded) {
            tvBadge.setText(st);
            tvBadge.setTextColor(Ui.COLOR_DANGER);
            setPillBg(tvBadge, 0xFFFEE2E2);
        } else {
            tvBadge.setText(st.length() > 0 ? st : "在库");
            tvBadge.setTextColor(Ui.COLOR_SUCCESS);
            setPillBg(tvBadge, 0xFFDCFCE7);
        }
        tvBadge.setTextSize(13);
        tvBadge.setTypeface(Typeface.DEFAULT_BOLD);
        tvBadge.setPadding(Ui.dp(this, 8), Ui.dp(this, 2), Ui.dp(this, 8), Ui.dp(this, 2));
        badgeRow.addView(tvBadge);
        Ui.add(this, card, badgeRow);

        String decoded = CodingCatalog.describeEpc(t.epc, settings.getCodebooksJson());

        // Line 1: Large bold name
        TextView tvName = new TextView(this);
        tvName.setText(rec != null ? rec.displayName() : decoded);
        tvName.setTextSize(18);
        tvName.setTypeface(Typeface.DEFAULT_BOLD);
        tvName.setTextColor(Ui.COLOR_TEXT);
        Ui.add(this, card, tvName);

        // Line 2: Prominent blue CAS + Spec
        if (rec != null) {
            String casLine = (rec.cas != null && rec.cas.trim().length() > 0) ? ("CAS " + rec.cas.trim()) : "无 CAS";
            if (rec.spec != null && rec.spec.trim().length() > 0) {
                casLine += "   |   " + rec.spec.trim();
            }
            TextView tvCas = new TextView(this);
            tvCas.setText(casLine);
            tvCas.setTextSize(15);
            tvCas.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            tvCas.setTextColor(Ui.COLOR_PRIMARY);
            Ui.add(this, card, tvCas);

            StringBuilder meta = new StringBuilder();
            if (rec.brand != null && rec.brand.trim().length() > 0) meta.append(rec.brand.trim());
            if (rec.location != null && rec.location.trim().length() > 0) {
                if (meta.length() > 0) meta.append(" · ");
                meta.append(rec.location.trim());
            }
            if (meta.length() > 0) {
                TextView tvMeta = new TextView(this);
                tvMeta.setText(meta.toString());
                tvMeta.setTextSize(14);
                tvMeta.setTextColor(0xFF334155);
                Ui.add(this, card, tvMeta);
            }
        }

        // Line 3: Compact EPC + decoded info
        TextView tvEpc = new TextView(this);
        tvEpc.setText("EPC: " + t.epc + (rec != null ? ("\n解析: " + decoded) : ""));
        tvEpc.setTextSize(12);
        tvEpc.setTypeface(Typeface.MONOSPACE);
        tvEpc.setTextColor(0xFF64748B);
        card.addView(tvEpc);

        // If unregistered tag, show a one-tap "手动补录入库" button pre-filling parsed CAS/brand/location/spec/EPC!
        if (rec == null) {
            Button btnManualIntake = Ui.successButton(this, "手动补录入库（按此标签信息入库）");
            btnManualIntake.setTextSize(14);
            btnManualIntake.setMinimumHeight(Ui.dp(this, 42));
            btnManualIntake.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent i = new Intent(TagToolsActivity.this, NewBottleActivity.class);
                    i.putExtra("epc", t.epc);
                    CodingCatalog.Ms128Info info = CodingCatalog.parseMs128Epc(t.epc);
                    if (info != null) {
                        String cb = settings.getCodebooksJson();
                        if (info.cas.length() > 0) i.putExtra("cas", info.cas);
                        String bName = CodingCatalog.lookupCodebookName(cb, "brands", info.brandCode);
                        if (bName.length() > 0) i.putExtra("brand", bName);
                        String lName = CodingCatalog.lookupCodebookName(cb, "locations", info.locationCode);
                        if (lName.length() > 0) i.putExtra("location", lName);
                        if (info.spec.length() > 0) i.putExtra("spec", info.spec);
                        i.putExtra("jump_review", info.cas.length() > 0);
                    }
                    startActivity(i);
                }
            });
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.topMargin = Ui.dp(this, 8);
            card.addView(btnManualIntake, blp);
        }

        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                etWriteEpc.setText(t.epc);
                etWriteEpc.setSelection(t.epc.length());
                Ui.toast(TagToolsActivity.this, "已将 EPC 填入下方写入框");
            }
        });

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.dp(this, 8);
        card.setLayoutParams(lp);
        return card;
    }

    private void setPillBg(TextView tv, int color) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(Ui.dp(this, 6));
        tv.setBackground(bg);
    }

    private void writeEpcNow(final boolean blankOnly) {
        final String newEpc = DatabaseHelper.normalizeHex(etWriteEpc.getText().toString());
        if (newEpc.length() < 8) {
            Ui.toast(this, "请输入有效的十六进制 EPC");
            return;
        }
        tvWriteStatus.setText("正在写入并复读验证…");
        tvWriteStatus.setTextColor(Ui.COLOR_PRIMARY);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final RfidManager.StrongestWriteResult res = blankOnly
                            ? rfid.writeNewBlankTag128(newEpc, "00000000")
                            : rfid.writeStrongestEpc(newEpc, "00000000");
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            tvWriteStatus.setText("写入成功！\n原 EPC: " + res.before.epc + "\n新 EPC: " + res.after.epc + " (RSSI " + res.after.rssi + ")");
                            tvWriteStatus.setTextColor(Ui.COLOR_SUCCESS);
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            tvWriteStatus.setText("写入失败：" + e.getMessage());
                            tvWriteStatus.setTextColor(Ui.COLOR_DANGER);
                        }
                    });
                }
            }
        }, "uhf-tagtools-write").start();
    }
}
