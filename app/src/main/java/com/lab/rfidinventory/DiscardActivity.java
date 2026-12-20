package com.lab.rfidinventory;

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
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Scan a single UHF bottle tag and mark it as "空瓶已丢弃" (syncs to MoleculeStudio),
 * with one-tap "撤回丢弃" undo support to prevent accidental discards.
 */
public final class DiscardActivity extends BaseActivity {
    private static final String STATUS_DISCARDED = "空瓶已丢弃";

    private static final class DiscardRecord {
        final ItemRecord item;
        final String prevStatus;
        final String prevQuantity;

        DiscardRecord(ItemRecord item, String prevStatus, String prevQuantity) {
            this.item = item;
            this.prevStatus = prevStatus;
            this.prevQuantity = prevQuantity;
        }
    }

    private Button btnScan;
    private TextView tvStatus;
    private LinearLayout currentCard;
    private TextView tvCurName;
    private TextView tvCurCas;
    private TextView tvCurMeta;
    private Button btnAction;
    private TextView tvHistoryTitle;
    private ListView lvHistory;

    private ItemRecord currentItem;
    private boolean busy = false;
    private ToneGenerator tone;
    private final List<DiscardRecord> history = new ArrayList<>();
    private HistoryAdapter historyAdapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 80);
        } catch (Throwable ignored) {
        }

        LinearLayout root = Ui.page(this, "空瓶丢弃（可撤回）");

        LinearLayout topCard = Ui.card(this);
        btnScan = Ui.button(this, "扫描空瓶标签 (扣动扳机)");
        btnScan.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                scanOneTag();
            }
        });
        Ui.add(this, topCard, btnScan);

        tvStatus = Ui.label(this, "请将枪头靠近要丢弃的空瓶，扣动扳机扫描标签");
        tvStatus.setTextSize(14);
        topCard.addView(tvStatus);
        Ui.add(this, root, topCard);

        // Current scanned bottle card
        currentCard = Ui.card(this);
        GradientDrawable cbg = new GradientDrawable();
        cbg.setColor(Color.WHITE);
        cbg.setCornerRadius(Ui.dp(this, 10));
        cbg.setStroke(Ui.dp(this, 2), Ui.COLOR_BORDER);
        currentCard.setBackground(cbg);

        tvCurName = new TextView(this);
        tvCurName.setTextSize(18);
        tvCurName.setTypeface(Typeface.DEFAULT_BOLD);
        tvCurName.setTextColor(Ui.COLOR_TEXT);
        Ui.add(this, currentCard, tvCurName);

        tvCurCas = new TextView(this);
        tvCurCas.setTextSize(15);
        tvCurCas.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tvCurCas.setTextColor(Ui.COLOR_PRIMARY);
        Ui.add(this, currentCard, tvCurCas);

        tvCurMeta = new TextView(this);
        tvCurMeta.setTextSize(14);
        tvCurMeta.setTextColor(0xFF334155);
        Ui.add(this, currentCard, tvCurMeta);

        btnAction = Ui.dangerButton(this, "确认丢弃（标为空瓶已丢弃）");
        btnAction.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onPrimaryAction();
            }
        });
        currentCard.addView(btnAction);
        currentCard.setVisibility(View.GONE);
        Ui.add(this, root, currentCard);

        // Undoable discard history
        tvHistoryTitle = Ui.heading(this, "本次已丢弃记录（可点「撤回丢弃」恢复）");
        tvHistoryTitle.setTextSize(15);
        Ui.add(this, root, tvHistoryTitle);

        lvHistory = new ListView(this);
        lvHistory.setDivider(new ColorDrawable(Color.TRANSPARENT));
        lvHistory.setDividerHeight(Ui.dp(this, 8));
        historyAdapter = new HistoryAdapter();
        lvHistory.setAdapter(historyAdapter);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(lvHistory, lp);

        setContentView(root);
        updateHistoryHeader();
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
            scanOneTag();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void scanOneTag() {
        if (busy) return;
        busy = true;
        btnScan.setEnabled(false);
        tvStatus.setText("正在扫描最近的一个 UHF 标签…");
        tvStatus.setTextColor(Ui.COLOR_PRIMARY);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    rfid.ensureConnected();
                    try {
                        rfid.setPower(settings.getReadPower());
                    } catch (Exception ignored) {
                        // Fall back to current module power instead of aborting scan
                    }
                    List<TagReading> tags = rfid.inventoryBurst(450);
                    if (tags == null || tags.isEmpty()) {
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                busy = false;
                                btnScan.setEnabled(true);
                                tvStatus.setText("未扫到标签，请将枪头贴近瓶身重试");
                                tvStatus.setTextColor(Ui.COLOR_WARN);
                            }
                        });
                        return;
                    }
                    // Pick strongest signal tag
                    TagReading best = tags.get(0);
                    for (TagReading t : tags) {
                        if (t.rssi > best.rssi) best = t;
                    }
                    if (tone != null) {
                        try {
                            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 60);
                        } catch (Throwable ignored) {
                        }
                    }
                    final String epc = DatabaseHelper.normalizeHex(best.epc);
                    ItemRecord rec = db.findByEpc(epc);
                    if (rec == null && settings.getServerUrl().length() > 0) {
                        try {
                            List<ItemRecord> remoteList = msClient.searchReagents(epc, "", "", 10);
                            for (ItemRecord cand : remoteList) {
                                if (epc.equals(DatabaseHelper.normalizeHex(cand.epcHex))) {
                                    rec = cand;
                                    rec.pendingSync = false;
                                    db.upsertLocal(rec);
                                    break;
                                }
                            }
                        } catch (Exception ignored) {
                        }
                    }
                    final ItemRecord found = rec;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            busy = false;
                            btnScan.setEnabled(true);
                            if (found == null) {
                                currentItem = null;
                                currentCard.setVisibility(View.GONE);
                                tvStatus.setText("扫到未登记标签：" + epc + "（库中无记录）");
                                tvStatus.setTextColor(Ui.COLOR_DANGER);
                            } else {
                                currentItem = found;
                                renderCurrentItem();
                                tvStatus.setText("已识别试剂，请核对后操作");
                                tvStatus.setTextColor(Ui.COLOR_SUCCESS);
                            }
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            busy = false;
                            btnScan.setEnabled(true);
                            tvStatus.setText("扫描失败：" + e.getMessage());
                            tvStatus.setTextColor(Ui.COLOR_DANGER);
                        }
                    });
                }
            }
        }, "uhf-discard-scan").start();
    }

    private void renderCurrentItem() {
        if (currentItem == null) {
            currentCard.setVisibility(View.GONE);
            return;
        }
        currentCard.setVisibility(View.VISIBLE);
        tvCurName.setText(currentItem.displayName());
        String casLine = (currentItem.cas != null && currentItem.cas.trim().length() > 0)
                ? ("CAS " + currentItem.cas.trim()) : "无 CAS";
        if (currentItem.spec != null && currentItem.spec.trim().length() > 0) {
            casLine += "   |   " + currentItem.spec.trim();
        }
        tvCurCas.setText(casLine);

        String st = (currentItem.status == null || currentItem.status.trim().length() == 0) ? "在库" : currentItem.status.trim();
        StringBuilder meta = new StringBuilder();
        if (currentItem.brand != null && currentItem.brand.trim().length() > 0) meta.append(currentItem.brand.trim()).append(" · ");
        if (currentItem.location != null && currentItem.location.trim().length() > 0) meta.append(currentItem.location.trim()).append(" · ");
        meta.append("当前状态：").append(st);
        tvCurMeta.setText(meta.toString());

        boolean alreadyDiscarded = STATUS_DISCARDED.equals(st) || "已空瓶".equals(st) || "已用完".equals(st);
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setCornerRadius(Ui.dp(this, 8));
        if (alreadyDiscarded) {
            btnBg.setColor(Ui.COLOR_SUCCESS);
            btnAction.setBackground(btnBg);
            btnAction.setText("撤回丢弃（恢复为在库）");
        } else {
            btnBg.setColor(Ui.COLOR_DANGER);
            btnAction.setBackground(btnBg);
            btnAction.setText("确认丢弃（标为空瓶已丢弃）");
        }
    }

    private void onPrimaryAction() {
        if (currentItem == null || busy) return;
        String st = currentItem.status == null ? "" : currentItem.status.trim();
        boolean alreadyDiscarded = STATUS_DISCARDED.equals(st) || "已空瓶".equals(st) || "已用完".equals(st);
        if (alreadyDiscarded) {
            applyStatusChange(currentItem, "在库", "1", true, null);
        } else {
            String prevStatus = st.length() > 0 ? st : "在库";
            String prevQty = (currentItem.quantity != null && currentItem.quantity.trim().length() > 0)
                    ? currentItem.quantity.trim() : "1";
            applyStatusChange(currentItem, STATUS_DISCARDED, "0", false, new DiscardRecord(currentItem, prevStatus, prevQty));
        }
    }

    private void applyStatusChange(final ItemRecord rec, final String targetStatus, final String targetQty,
                                   final boolean isUndo, final DiscardRecord pushRecord) {
        busy = true;
        btnAction.setEnabled(false);
        tvStatus.setText(isUndo ? "正在撤回丢弃并同步电脑端…" : "正在标记为空瓶已丢弃并同步电脑端…");
        tvStatus.setTextColor(Ui.COLOR_PRIMARY);

        rec.status = targetStatus;
        rec.quantity = targetQty;
        rec.pendingSync = true;
        db.upsertLocal(rec);

        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean synced = false;
                String err = "";
                if (settings.getServerUrl().length() > 0) {
                    try {
                        ItemRecord saved = msClient.upsertReagent(rec);
                        saved.pendingSync = false;
                        db.upsertLocal(saved);
                        synced = true;
                    } catch (Exception e) {
                        err = e.getMessage();
                    }
                }
                final boolean ok = synced;
                final String errMsg = err;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        btnAction.setEnabled(true);
                        if (isUndo) {
                            // Remove from history list if present
                            for (int i = history.size() - 1; i >= 0; i--) {
                                if (history.get(i).item.uuid.equals(rec.uuid)) {
                                    history.remove(i);
                                }
                            }
                        } else if (pushRecord != null) {
                            history.add(0, pushRecord);
                        }
                        historyAdapter.notifyDataSetChanged();
                        updateHistoryHeader();
                        renderCurrentItem();

                        if (ok) {
                            tvStatus.setText(isUndo ? "✓ 已撤回丢弃并同步到 MoleculeStudio" : "✓ 已标为「空瓶已丢弃」并同步到 MoleculeStudio");
                            tvStatus.setTextColor(Ui.COLOR_SUCCESS);
                        } else {
                            tvStatus.setText((isUndo ? "已本地撤回" : "已本地标为空瓶已丢弃") + "（离线待同步" + (errMsg.length() > 0 ? "：" + errMsg : "") + "）");
                            tvStatus.setTextColor(Ui.COLOR_WARN);
                        }
                    }
                });
            }
        }, "uhf-discard-sync").start();
    }

    private void updateHistoryHeader() {
        tvHistoryTitle.setText("本次已丢弃记录：" + history.size() + " 瓶（可随时撤回）");
    }

    private final class HistoryAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return history.size();
        }

        @Override
        public Object getItem(int position) {
            return history.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            final DiscardRecord dr = history.get(position);
            LinearLayout card = new LinearLayout(DiscardActivity.this);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(android.view.Gravity.CENTER_VERTICAL);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xFFFEF2F2);
            bg.setCornerRadius(Ui.dp(DiscardActivity.this, 10));
            bg.setStroke(Ui.dp(DiscardActivity.this, 1), 0xFFFCA5A5);
            card.setBackground(bg);
            int p = Ui.dp(DiscardActivity.this, 10);
            card.setPadding(p, p, p, p);

            LinearLayout info = new LinearLayout(DiscardActivity.this);
            info.setOrientation(LinearLayout.VERTICAL);

            TextView t1 = new TextView(DiscardActivity.this);
            t1.setText(dr.item.displayName());
            t1.setTextSize(16);
            t1.setTypeface(Typeface.DEFAULT_BOLD);
            t1.setTextColor(Ui.COLOR_TEXT);
            info.addView(t1);

            TextView t2 = new TextView(DiscardActivity.this);
            String sub = (dr.item.cas != null && dr.item.cas.length() > 0 ? "CAS " + dr.item.cas : "")
                    + (dr.item.location != null && dr.item.location.length() > 0 ? " · " + dr.item.location : "");
            t2.setText(sub);
            t2.setTextSize(13.5f);
            t2.setTextColor(Ui.COLOR_MUTED);
            info.addView(t2);

            Button btnUndo = Ui.successButton(DiscardActivity.this, "撤回丢弃");
            btnUndo.setTextSize(14);
            btnUndo.setMinimumHeight(Ui.dp(DiscardActivity.this, 40));
            btnUndo.setPadding(Ui.dp(DiscardActivity.this, 10), Ui.dp(DiscardActivity.this, 6),
                    Ui.dp(DiscardActivity.this, 10), Ui.dp(DiscardActivity.this, 6));
            btnUndo.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    currentItem = dr.item;
                    applyStatusChange(dr.item, dr.prevStatus, dr.prevQuantity, true, null);
                }
            });

            Ui.addRowChild(DiscardActivity.this, card, info, 1f, 8);
            card.addView(btnUndo);
            return card;
        }
    }
}
