package com.lab.rfidinventory;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

public final class ItemListActivity extends BaseActivity {
    private EditText etQuery;
    private String casDigits = "";
    private TextView tvCount;
    private GridLayout keypadGrid;
    private Button btnTogglePad;
    private ListView listView;
    private final List<ItemRecord> items = new ArrayList<>();
    private CardAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = Ui.page(this, "查找与管理试剂 (CAS)");

        LinearLayout searchRow = Ui.row(this);
        etQuery = Ui.noSoftInput(this, "仅输入 CAS 数字…");
        etQuery.setTextSize(17);
        etQuery.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        etQuery.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setKeypadVisible(true);
            }
        });

        Button btnLocal = Ui.button(this, "查询");
        btnLocal.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setKeypadVisible(false);
                loadLocal();
            }
        });
        Button btnOnline = Ui.secondaryButton(this, "在线查");
        btnOnline.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setKeypadVisible(false);
                loadOnline();
            }
        });
        Ui.addRowChild(this, searchRow, etQuery, 1.7f, 4);
        Ui.addRowChild(this, searchRow, btnLocal, 0.7f, 4);
        Ui.addRowChild(this, searchRow, btnOnline, 0.75f, 0);
        Ui.add(this, root, searchRow);

        // Status + keypad toggle row
        LinearLayout infoRow = Ui.row(this);
        tvCount = Ui.label(this, "");
        tvCount.setTextSize(14);
        btnTogglePad = Ui.secondaryButton(this, "收起键盘");
        btnTogglePad.setTextSize(13);
        btnTogglePad.setMinimumHeight(Ui.dp(this, 32));
        btnTogglePad.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 4));
        btnTogglePad.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setKeypadVisible(keypadGrid.getVisibility() != View.VISIBLE);
            }
        });
        Ui.addRowChild(this, infoRow, tvCount, 1f, 6);
        Ui.addRowChild(this, infoRow, btnTogglePad, 0f, 0);
        Ui.add(this, root, infoRow);

        // Pure numeric CAS keypad (digits only; hyphens auto-inserted)
        keypadGrid = buildCasNumericKeypad();
        Ui.add(this, root, keypadGrid);

        // Card-based ListView with high readability
        listView = new ListView(this);
        listView.setDivider(new ColorDrawable(Color.TRANSPARENT));
        listView.setDividerHeight(Ui.dp(this, 8));
        listView.setClipToPadding(false);
        listView.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 10));
        adapter = new CardAdapter();
        listView.setAdapter(adapter);
        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position < 0 || position >= items.size()) return;
                showItemActions(items.get(position));
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(listView, lp);

        setContentView(root);
        setKeypadVisible(true);
    }

    private GridLayout buildCasNumericKeypad() {
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(3);
        String[] keys = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "清空", "0", "退格"};
        for (final String k : keys) {
            Button btn = new Button(this);
            btn.setText(k);
            btn.setTextSize(k.length() > 1 ? 15 : 20);
            btn.setAllCaps(false);
            btn.setTypeface(Typeface.DEFAULT_BOLD);
            boolean isFn = k.length() > 1;
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(isFn ? 0xFFFEE2E2 : Color.WHITE);
            bg.setCornerRadius(Ui.dp(this, 8));
            bg.setStroke(Ui.dp(this, 1), isFn ? 0xFFFCA5A5 : 0xFFCBD5E1);
            btn.setBackground(bg);
            btn.setTextColor(isFn ? Ui.COLOR_DANGER : Ui.COLOR_TEXT);
            btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    onCasDigitKey(k);
                }
            });
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = 0;
            lp.height = Ui.dp(this, 44);
            lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            int m = Ui.dp(this, 3);
            lp.setMargins(m, m, m, m);
            grid.addView(btn, lp);
        }
        return grid;
    }

    private void setKeypadVisible(boolean visible) {
        if (keypadGrid == null || btnTogglePad == null) return;
        keypadGrid.setVisibility(visible ? View.VISIBLE : View.GONE);
        btnTogglePad.setText(visible ? "收起键盘" : "数字键盘");
    }

    private void onCasDigitKey(String k) {
        if ("清空".equals(k)) {
            casDigits = "";
        } else if ("退格".equals(k)) {
            if (casDigits.length() > 0) {
                casDigits = casDigits.substring(0, casDigits.length() - 1);
            }
        } else if (casDigits.length() < 10) {
            casDigits += k;
        }
        String fmt = formatCasDigits(casDigits);
        etQuery.setText(fmt);
        etQuery.setSelection(fmt.length());
        loadLocal();
    }

    private static String formatCasDigits(String digits) {
        if (digits == null) return "";
        String d = digits.replaceAll("[^0-9]", "");
        if (d.length() > 10) d = d.substring(0, 10);
        if (d.length() <= 3) return d;
        return d.substring(0, d.length() - 3) + "-" + d.substring(d.length() - 3, d.length() - 1) + "-" + d.substring(d.length() - 1);
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadLocal();
    }

    private void loadLocal() {
        String q = etQuery.getText().toString().trim();
        List<ItemRecord> raw = db.search(q, "", 200);
        List<ItemRecord> filtered = new ArrayList<>();
        if (q.length() == 0) {
            filtered.addAll(raw);
        } else {
            String qDigits = q.replace("-", "");
            for (ItemRecord r : raw) {
                String rc = r.cas == null ? "" : r.cas.trim();
                if (rc.contains(q) || rc.replace("-", "").contains(qDigits)) {
                    filtered.add(r);
                }
            }
        }
        render(filtered, "本地缓存结果：" + filtered.size() + " 条");
    }

    private void loadOnline() {
        if (settings.getServerUrl().length() == 0) {
            Ui.toast(this, "未连接 MoleculeStudio，已显示本地缓存");
            loadLocal();
            return;
        }
        final String q = etQuery.getText().toString().trim();
        tvCount.setText("正在从 MoleculeStudio 按 CAS 查询…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final List<ItemRecord> list = msClient.searchReagents(q, "", "", 200);
                    final List<ItemRecord> filtered = new ArrayList<>();
                    String qDigits = q.replace("-", "");
                    for (ItemRecord r : list) {
                        r.pendingSync = false;
                        db.upsertLocal(r);
                        if (q.length() == 0) {
                            filtered.add(r);
                        } else {
                            String rc = r.cas == null ? "" : r.cas.trim();
                            if (rc.contains(q) || rc.replace("-", "").contains(qDigits)) {
                                filtered.add(r);
                            }
                        }
                    }
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            render(filtered, "MoleculeStudio 实时结果：" + filtered.size() + " 条");
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Ui.toast(ItemListActivity.this, "在线查询失败：" + e.getMessage());
                            loadLocal();
                        }
                    });
                }
            }
        }, "ms-search").start();
    }

    private void render(List<ItemRecord> list, String header) {
        items.clear();
        items.addAll(list);
        tvCount.setText(header);
        adapter.notifyDataSetChanged();
    }

    private final class CardAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public Object getItem(int position) {
            return items.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            ItemRecord r = items.get(position);
            LinearLayout card = new LinearLayout(ItemListActivity.this);
            card.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.WHITE);
            bg.setCornerRadius(Ui.dp(ItemListActivity.this, 10));
            bg.setStroke(Ui.dp(ItemListActivity.this, 1), 0xFFCBD5E1);
            card.setBackground(bg);
            int p = Ui.dp(ItemListActivity.this, 12);
            card.setPadding(p, Ui.dp(ItemListActivity.this, 10), p, Ui.dp(ItemListActivity.this, 10));

            // Title: High-contrast bold name
            TextView tvTitle = new TextView(ItemListActivity.this);
            tvTitle.setText(r.displayName());
            tvTitle.setTextSize(17);
            tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
            tvTitle.setTextColor(Ui.COLOR_TEXT);
            tvTitle.setLineSpacing(Ui.dp(ItemListActivity.this, 2), 1.0f);
            card.addView(tvTitle);

            // Row 2: Prominent CAS + Spec
            LinearLayout midRow = Ui.row(ItemListActivity.this);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mlp.topMargin = Ui.dp(ItemListActivity.this, 6);

            String casTxt = (r.cas != null && r.cas.trim().length() > 0) ? ("CAS " + r.cas.trim()) : "无 CAS";
            TextView tvCas = new TextView(ItemListActivity.this);
            tvCas.setText(casTxt);
            tvCas.setTextSize(15);
            tvCas.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            tvCas.setTextColor(Ui.COLOR_PRIMARY);
            Ui.addRowChild(ItemListActivity.this, midRow, tvCas, 1f, 6);

            if (r.spec != null && r.spec.trim().length() > 0) {
                TextView tvSpec = new TextView(ItemListActivity.this);
                tvSpec.setText(r.spec.trim());
                tvSpec.setTextSize(14);
                tvSpec.setTypeface(Typeface.DEFAULT_BOLD);
                tvSpec.setTextColor(0xFF0F766E);
                GradientDrawable sbg = new GradientDrawable();
                sbg.setColor(0xFFCCFBF1);
                sbg.setCornerRadius(Ui.dp(ItemListActivity.this, 6));
                tvSpec.setBackground(sbg);
                tvSpec.setPadding(Ui.dp(ItemListActivity.this, 8), Ui.dp(ItemListActivity.this, 2),
                        Ui.dp(ItemListActivity.this, 8), Ui.dp(ItemListActivity.this, 2));
                midRow.addView(tvSpec);
            }
            card.addView(midRow, mlp);

            // Row 3: Brand + Location
            StringBuilder meta = new StringBuilder();
            if (r.brand != null && r.brand.trim().length() > 0) {
                meta.append(r.brand.trim());
            }
            if (r.location != null && r.location.trim().length() > 0) {
                if (meta.length() > 0) meta.append("  |  ");
                meta.append("位置：").append(r.location.trim());
            }
            if (meta.length() > 0) {
                TextView tvMeta = new TextView(ItemListActivity.this);
                tvMeta.setText(meta.toString());
                tvMeta.setTextSize(14);
                tvMeta.setTextColor(0xFF334155);
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                blp.topMargin = Ui.dp(ItemListActivity.this, 5);
                card.addView(tvMeta, blp);
            }

            return card;
        }
    }

    private void showItemActions(final ItemRecord rec) {
        String[] actions = {"寻物定位 (UHF 声音引导)", "编辑试剂 / 修改位置 / 标为空瓶"};
        new AlertDialog.Builder(this)
                .setTitle(rec.displayName())
                .setItems(actions, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            if (rec.epcHex == null || rec.epcHex.length() == 0) {
                                Ui.toast(ItemListActivity.this, "该试剂尚未绑定 UHF EPC，请先编辑绑定标签");
                                return;
                            }
                            Intent i = new Intent(ItemListActivity.this, LocateActivity.class);
                            i.putExtra("epc", rec.epcHex);
                            i.putExtra("title", rec.displayName());
                            i.putExtra("location", rec.location);
                            startActivity(i);
                        } else {
                            Intent i = new Intent(ItemListActivity.this, ItemEditActivity.class);
                            i.putExtra("uuid", rec.uuid);
                            startActivity(i);
                        }
                    }
                })
                .show();
    }
}
