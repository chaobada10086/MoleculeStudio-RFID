package com.lab.rfidinventory;

import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Bundle;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.text.style.SubscriptSpan;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Big-button Step-by-Step Intake Wizard mirroring MoleculeStudio's mobile web UI (database_web.html).
 * - Automatically syncs intake_fields (order & enabled steps), presets, and multi-level location_tree
 *   from MoleculeStudio's get_ui_settings RPC.
 * - Zero-click CAS auto-recognition: as soon as digits pass CAS check-digit, automatically calls lookup_cas.
 * - One-tap big option buttons auto-advance to the next step.
 * - Integrates UHF tag binding/writing (and hardware gun trigger key) seamlessly into the wizard.
 */
public final class NewBottleActivity extends BaseActivity {

    private static final class FieldDef {
        final String key;
        final String label;
        final boolean combo;
        final boolean textarea;
        final String[] selectOptions;

        FieldDef(String key, String label, boolean combo, boolean textarea, String[] selectOptions) {
            this.key = key;
            this.label = label;
            this.combo = combo;
            this.textarea = textarea;
            this.selectOptions = selectOptions;
        }
    }

    private static final class LocNode {
        final String name;
        final List<LocNode> children = new ArrayList<>();

        LocNode(String name) {
            this.name = name;
        }
    }

    private static final Map<String, FieldDef> FIELD_DEFS = new LinkedHashMap<>();
    private static final Map<String, List<String>> DEFAULT_PRESETS = new HashMap<>();
    private static final Set<String> AUTO_GEN_KEYS = new HashSet<>(Arrays.asList("name_zh", "name_en", "smiles"));
    private static final String[] SPEC_UNITS = {"mg", "g", "kg", "mL", "L", "支", "瓶", "盒"};
    private static final String[] DEFAULT_INTAKE_ORDER = {
            "cas", "location", "spec", "purity", "brand", "supplier", "status", "notes"
    };

    static {
        addDef("cas", "CAS 号", false, false, null);
        addDef("location", "存放位置", true, false, null);
        addDef("spec", "包装规格", true, false, null);
        addDef("quantity", "库存数量", false, false, null);
        addDef("purity", "纯度", true, false, null);
        addDef("brand", "品牌", true, false, null);
        addDef("supplier", "供应商", true, false, null);
        addDef("status", "库存状态", false, false, new String[]{"在库", "已用完", "外借"});
        addDef("name_zh", "中文名称 (自动生成)", false, false, null);
        addDef("name_en", "英文名称 (自动生成)", false, false, null);
        addDef("smiles", "SMILES 结构 (自动生成)", false, false, null);
        addDef("category", "试剂分类", true, false, null);
        addDef("batch_no", "批次号", false, false, null);
        addDef("expiry_date", "过期时间", false, false, null);
        addDef("created_date", "入库时间", false, false, null);
        addDef("price", "价格", false, false, null);
        addDef("barcode", "条码", false, false, null);
        addDef("creator", "登记人", false, false, null);
        addDef("notes", "备注", false, true, null);
        addDef("uhf_tag", "128bit UHF 贴纸", false, false, null);

        DEFAULT_PRESETS.put("location", Arrays.asList("A柜-1层", "A柜-2层", "B柜-1层", "溶剂柜", "冰箱 4℃", "冰箱 -20℃", "手套箱", "干燥器"));
        DEFAULT_PRESETS.put("spec", Arrays.asList("1 g", "5 g", "25 g", "100 g", "500 g", "10 mL", "100 mL", "500 mL", "2.5 L"));
        DEFAULT_PRESETS.put("purity", Arrays.asList("99%", "98%", "97%", "95%", "AR (分析纯)", "GR (优级纯)", "HPLC", "超干 (SuperDry)"));
        DEFAULT_PRESETS.put("brand", Arrays.asList("毕得医药", "乐研", "安耐吉 (Energy)", "阿拉丁", "麦克林", "TCI", "Sigma-Aldrich", "Alfa Aesar", "国药"));
        DEFAULT_PRESETS.put("supplier", Arrays.asList("探索平台", "喀斯玛", "西陇科学", "伊诺凯", "百灵威"));
        DEFAULT_PRESETS.put("category", Arrays.asList("有机试剂", "无机盐", "催化剂/配体", "常用溶剂", "氘代试剂", "自制样品"));
    }

    private static void addDef(String key, String label, boolean combo, boolean textarea, String[] selectOpts) {
        FIELD_DEFS.put(key, new FieldDef(key, label, combo, textarea, selectOpts));
    }

    // Synced UI settings state
    private final List<FieldDef> steps = new ArrayList<>();
    private final Map<String, List<String>> presets = new HashMap<>();
    private final List<LocNode> locationTree = new ArrayList<>();

    // Wizard draft state
    private final Map<String, String> draft = new HashMap<>();
    private String casDigits = "";
    private String casFormula = "";
    private double casMw = 0.0;
    private String specNum = "";
    private final List<Integer> locPath = new ArrayList<>();
    private int stepIdx = 0; // 0..steps.length (steps.length = review step)
    private int casLookupSeq = 0;
    private boolean uhfBusy = false;
    private volatile String preAllocatedKey = "";
    private volatile String preAllocatedEpc = "";
    private volatile String preAllocatedNote = "";
    private ToneGenerator tone;

    // Live UI containers
    private TextView tvProg;
    private TextView tvSyncBadge;
    private ProgressBar progBar;
    private LinearLayout pillsContainer;
    private ScrollView bodyScroll;
    private LinearLayout bodyContainer;
    private LinearLayout footerContainer;

    // Live CAS step views (updated in-place without rebuilding keypad)
    private TextView tvCasDisp;
    private TextView tvCasStatus;
    private LinearLayout casPreviewCard;
    private TextView tvCasPreview;
    private TextView tvCasFormulaMw;
    private TextView tvSpecDisp;
    private TextView tvUhfStatus;
    private EditText etStepText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle("快速入库向导");
        try {
            tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 80);
        } catch (Throwable ignored) {
        }

        initDraft(null, null, null);
        String prefillEpc = getIntent().getStringExtra("epc");
        if (prefillEpc != null && prefillEpc.trim().length() > 0) {
            draft.put("epc_hex", DatabaseHelper.normalizeHex(prefillEpc));
        }
        String prefillCas = getIntent().getStringExtra("cas");
        String prefillLoc = getIntent().getStringExtra("location");
        String prefillBrand = getIntent().getStringExtra("brand");
        String prefillSpec = getIntent().getStringExtra("spec");
        boolean jumpReview = getIntent().getBooleanExtra("jump_review", false);
        if (prefillLoc != null && prefillLoc.trim().length() > 0) draft.put("location", prefillLoc.trim());
        if (prefillBrand != null && prefillBrand.trim().length() > 0) draft.put("brand", prefillBrand.trim());
        if (prefillSpec != null && prefillSpec.trim().length() > 0) draft.put("spec", prefillSpec.trim());
        if (prefillCas != null && prefillCas.trim().length() > 0) {
            casDigits = prefillCas.replaceAll("[^0-9]", "");
            draft.put("cas", formatCasDigits(casDigits));
        }

        // Load cached MoleculeStudio ui_settings immediately (instant startup), then refresh from server
        parseUiSettingsJson(settings.getUiSettingsJson());
        if (jumpReview && draft.get("cas") != null && draft.get("cas").length() > 0) {
            stepIdx = steps.size(); // go directly to review/save step for 1-tap manual intake
        }
        buildShellLayout();
        renderStep();
        if (prefillCas != null && CodingCatalog.isValidCas(formatCasDigits(casDigits))) {
            triggerAutoCasLookup(formatCasDigits(casDigits));
        }
        syncUiSettingsInBackground();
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

    private void initDraft(String keepLoc, String keepBrand, String keepSupplier) {
        draft.clear();
        draft.put("quantity", "1");
        draft.put("status", "在库");
        draft.put("created_date", new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date()));
        draft.put("creator", settings.getMemberName());
        if (keepLoc != null && keepLoc.length() > 0) draft.put("location", keepLoc);
        if (keepBrand != null && keepBrand.length() > 0) draft.put("brand", keepBrand);
        if (keepSupplier != null && keepSupplier.length() > 0) draft.put("supplier", keepSupplier);
        casDigits = "";
        casFormula = "";
        casMw = 0.0;
        specNum = "";
        locPath.clear();
        stepIdx = 0;
        preAllocatedKey = "";
        preAllocatedEpc = "";
        preAllocatedNote = "";
    }

    private void buildShellLayout() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.COLOR_BG);

        // --- Top Header (Progress + Pills) ---
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(Color.WHITE);
        int hp = Ui.dp(this, 10);
        header.setPadding(hp, Ui.dp(this, 8), hp, Ui.dp(this, 8));

        LinearLayout progRow = Ui.row(this);
        tvProg = new TextView(this);
        tvProg.setTextSize(14);
        tvProg.setTypeface(Typeface.DEFAULT_BOLD);
        tvProg.setTextColor(Ui.COLOR_TEXT);
        tvSyncBadge = new TextView(this);
        tvSyncBadge.setTextSize(11);
        tvSyncBadge.setTextColor(Ui.COLOR_MUTED);
        tvSyncBadge.setGravity(Gravity.END);
        Ui.addRowChild(this, progRow, tvProg, 1f, 4);
        Ui.addRowChild(this, progRow, tvSyncBadge, 1f, 0);
        header.addView(progRow);

        progBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progBar.setMax(100);
        LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 6));
        pblp.topMargin = Ui.dp(this, 5);
        pblp.bottomMargin = Ui.dp(this, 6);
        header.addView(progBar, pblp);

        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        pillsContainer = new LinearLayout(this);
        pillsContainer.setOrientation(LinearLayout.HORIZONTAL);
        hsv.addView(pillsContainer);
        header.addView(hsv);

        root.addView(header);

        // Divider
        View div1 = new View(this);
        div1.setBackgroundColor(0xFFE2E8F0);
        root.addView(div1, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 1)));

        // --- Scrollable Step Body ---
        bodyScroll = new ScrollView(this);
        bodyScroll.setFillViewport(true);
        bodyContainer = new LinearLayout(this);
        bodyContainer.setOrientation(LinearLayout.VERTICAL);
        int bp = Ui.dp(this, 10);
        bodyContainer.setPadding(bp, bp, bp, bp);
        bodyScroll.addView(bodyContainer);
        root.addView(bodyScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Divider
        View div2 = new View(this);
        div2.setBackgroundColor(0xFFE2E8F0);
        root.addView(div2, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 1)));

        // --- Fixed Bottom Navigation Bar ---
        footerContainer = Ui.row(this);
        footerContainer.setBackgroundColor(Color.WHITE);
        footerContainer.setPadding(hp, Ui.dp(this, 8), hp, Ui.dp(this, 8));
        root.addView(footerContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
    }

    private void syncUiSettingsInBackground() {
        if (settings.getServerUrl().length() == 0) {
            tvSyncBadge.setText("离线预设");
            return;
        }
        tvSyncBadge.setText("同步配置中…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final JSONObject ui = msClient.fetchUiSettings();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            String curKey = (stepIdx < steps.size()) ? steps.get(stepIdx).key : "__review__";
                            parseUiSettingsJson(ui.toString());
                            // Keep user on the same logical step after config sync
                            if ("__review__".equals(curKey)) {
                                stepIdx = steps.size();
                            } else {
                                int newIdx = 0;
                                for (int i = 0; i < steps.size(); i++) {
                                    if (steps.get(i).key.equals(curKey)) {
                                        newIdx = i;
                                        break;
                                    }
                                }
                                stepIdx = newIdx;
                            }
                            tvSyncBadge.setText("已与电脑/手机端配置同步");
                            tvSyncBadge.setTextColor(Ui.COLOR_SUCCESS);
                            // Don't disrupt typing on CAS step unless we're on another step
                            if (!"cas".equals(curKey)) {
                                renderStep();
                            } else {
                                renderPills();
                            }
                        }
                    });
                } catch (Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            tvSyncBadge.setText("使用已缓存配置");
                            tvSyncBadge.setTextColor(Ui.COLOR_MUTED);
                        }
                    });
                }
            }
        }, "ms-ui-settings").start();
    }

    private void parseUiSettingsJson(String jsonStr) {
        steps.clear();
        presets.clear();
        for (Map.Entry<String, List<String>> e : DEFAULT_PRESETS.entrySet()) {
            presets.put(e.getKey(), new ArrayList<>(e.getValue()));
        }
        locationTree.clear();

        JSONObject root = null;
        if (jsonStr != null && jsonStr.trim().length() > 0) {
            try {
                root = new JSONObject(jsonStr);
            } catch (Exception ignored) {
            }
        }

        // 1. Intake fields order (always skip 'quantity' because UHF intake is 1 bottle = 1 tag)
        JSONArray fieldsArr = root != null ? root.optJSONArray("intake_fields") : null;
        if (fieldsArr != null && fieldsArr.length() > 0) {
            for (int i = 0; i < fieldsArr.length(); i++) {
                String k = fieldsArr.optString(i, "").trim();
                if ("quantity".equals(k)) continue;
                FieldDef def = FIELD_DEFS.get(k);
                if (def != null) steps.add(def);
            }
        }
        if (steps.isEmpty()) {
            for (String k : DEFAULT_INTAKE_ORDER) {
                FieldDef def = FIELD_DEFS.get(k);
                if (def != null) steps.add(def);
            }
        }
        // Always include UHF tag binding step right before review (unless already present)
        boolean hasUhf = false;
        for (FieldDef f : steps) {
            if ("uhf_tag".equals(f.key)) {
                hasUhf = true;
                break;
            }
        }
        if (!hasUhf) {
            steps.add(FIELD_DEFS.get("uhf_tag"));
        }

        // 2. Presets
        JSONObject pObj = root != null ? root.optJSONObject("presets") : null;
        if (pObj != null) {
            for (String key : DEFAULT_PRESETS.keySet()) {
                JSONArray arr = pObj.optJSONArray(key);
                if (arr != null && arr.length() > 0) {
                    List<String> list = new ArrayList<>();
                    for (int i = 0; i < arr.length(); i++) {
                        String v = arr.optString(i, "").trim();
                        if (v.length() > 0) list.add(v);
                    }
                    if (!list.isEmpty()) presets.put(key, list);
                }
            }
        }

        // 3. Multi-level location_tree
        JSONArray treeArr = root != null ? root.optJSONArray("location_tree") : null;
        if (treeArr != null && treeArr.length() > 0) {
            parseLocNodes(treeArr, locationTree);
        } else {
            buildDefaultLocationTree();
        }
    }

    private void parseLocNodes(JSONArray arr, List<LocNode> out) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String name = o.optString("name", "").trim();
            if (name.length() == 0) continue;
            LocNode node = new LocNode(name);
            parseLocNodes(o.optJSONArray("children"), node.children);
            out.add(node);
        }
    }

    private void buildDefaultLocationTree() {
        LocNode a = new LocNode("A柜");
        a.children.add(new LocNode("1层"));
        a.children.add(new LocNode("2层"));
        LocNode c8 = new LocNode("C8盒");
        c8.children.add(new LocNode("1号位"));
        c8.children.add(new LocNode("2号位"));
        c8.children.add(new LocNode("3号位"));
        a.children.add(c8);
        locationTree.add(a);

        LocNode b = new LocNode("B柜");
        b.children.add(new LocNode("1层"));
        b.children.add(new LocNode("2层"));
        locationTree.add(b);

        locationTree.add(new LocNode("溶剂柜"));
        locationTree.add(new LocNode("冰箱 4℃"));
        locationTree.add(new LocNode("冰箱 -20℃"));
        locationTree.add(new LocNode("手套箱"));
        locationTree.add(new LocNode("干燥器"));
    }

    private boolean isAutoFilled(FieldDef f) {
        if (f == null || !AUTO_GEN_KEYS.contains(f.key)) return false;
        String val = draft.get(f.key);
        return val != null && val.trim().length() > 0;
    }

    private void goNext() {
        commitCurrentTextInputIfAny();
        int idx = stepIdx + 1;
        while (idx < steps.size() && isAutoFilled(steps.get(idx))) {
            idx++;
        }
        stepIdx = Math.min(idx, steps.size());
        renderStep();
    }

    private void goPrev() {
        commitCurrentTextInputIfAny();
        int idx = stepIdx - 1;
        while (idx > 0 && isAutoFilled(steps.get(idx))) {
            idx--;
        }
        stepIdx = Math.max(0, idx);
        renderStep();
    }

    private void commitCurrentTextInputIfAny() {
        if (etStepText != null && stepIdx >= 0 && stepIdx < steps.size()) {
            String key = steps.get(stepIdx).key;
            String v = etStepText.getText() == null ? "" : etStepText.getText().toString().trim();
            if ("uhf_tag".equals(key)) {
                draft.put("epc_hex", DatabaseHelper.normalizeHex(v));
            } else if (!"location".equals(key) && !"spec".equals(key) && !"cas".equals(key)) {
                // Only overwrite for free-text / quantity / custom fields when user actually typed something
                if (v.length() > 0 || !steps.get(stepIdx).combo) {
                    draft.put(key, v);
                }
            }
        }
    }

    private List<String> gatherComboOptions(String fieldKey) {
        Set<String> set = new LinkedHashSet<>();
        List<String> p = presets.get(fieldKey);
        if (p != null) set.addAll(p);
        List<String> fromDb = db.listDistinctValues(fieldKey);
        set.addAll(fromDb);
        List<String> out = new ArrayList<>(set);
        if (out.size() > 36) return out.subList(0, 36);
        return out;
    }

    private void renderPills() {
        pillsContainer.removeAllViews();
        for (int i = 0; i < steps.size(); i++) {
            final int idx = i;
            FieldDef f = steps.get(i);
            String val = "uhf_tag".equals(f.key) ? safeStr(draft.get("epc_hex")) : safeStr(draft.get(f.key));
            boolean autoDone = isAutoFilled(f);
            boolean isCur = (i == stepIdx);
            boolean hasVal = val.length() > 0;

            String shortVal = val;
            if ("uhf_tag".equals(f.key) && val.length() > 8) {
                shortVal = val.substring(val.length() - 6);
            } else if (shortVal.length() > 10) {
                shortVal = shortVal.substring(0, 10) + "…";
            }

            TextView pill = new TextView(this);
            pill.setText((autoDone || hasVal ? "✓ " : "") + shortLabel(f.label) + (shortVal.length() > 0 ? "：" + shortVal : ""));
            pill.setTextSize(12);
            pill.setSingleLine(true);

            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(Ui.dp(this, 14));
            if (isCur) {
                bg.setColor(Ui.COLOR_PRIMARY);
                bg.setStroke(Ui.dp(this, 1), Ui.COLOR_PRIMARY);
                pill.setTextColor(Color.WHITE);
                pill.setTypeface(Typeface.DEFAULT_BOLD);
            } else if (autoDone || hasVal) {
                bg.setColor(0xFFECFDF5);
                bg.setStroke(Ui.dp(this, 1), 0xFF10B981);
                pill.setTextColor(0xFF047857);
            } else {
                bg.setColor(0xFFF1F5F9);
                bg.setStroke(Ui.dp(this, 1), 0xFFCBD5E1);
                pill.setTextColor(Ui.COLOR_MUTED);
            }
            pill.setBackground(bg);
            pill.setPadding(Ui.dp(this, 10), Ui.dp(this, 5), Ui.dp(this, 10), Ui.dp(this, 5));
            pill.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    commitCurrentTextInputIfAny();
                    stepIdx = idx;
                    renderStep();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Ui.dp(this, 6);
            pillsContainer.addView(pill, lp);
        }
    }

    private static String shortLabel(String label) {
        int idx = label.indexOf(" (");
        return idx > 0 ? label.substring(0, idx) : label;
    }

    private void renderStep() {
        int total = steps.size();
        boolean isReview = stepIdx >= total;
        int pct = Math.round(((float) Math.min(stepIdx + 1, total + 1) / (float) (total + 1)) * 100f);
        progBar.setProgress(pct);
        tvProg.setText(isReview ? "最后一步 · 确认入库信息" : ("步骤 " + (stepIdx + 1) + " / " + total));

        renderPills();

        bodyContainer.removeAllViews();
        footerContainer.removeAllViews();
        tvCasDisp = null;
        tvCasStatus = null;
        casPreviewCard = null;
        tvCasPreview = null;
        tvCasFormulaMw = null;
        tvSpecDisp = null;
        tvUhfStatus = null;
        etStepText = null;

        if (isReview) {
            renderReviewStep();
        } else {
            FieldDef f = steps.get(stepIdx);
            if (!"cas".equals(f.key)) {
                TextView title = Ui.heading(this, f.label);
                title.setTextSize(19);
                Ui.add(this, bodyContainer, title);
            }

            if ("cas".equals(f.key)) {
                renderCasStep();
            } else if ("location".equals(f.key)) {
                renderLocationStep();
            } else if ("spec".equals(f.key)) {
                renderSpecStep();
            } else if ("quantity".equals(f.key)) {
                renderQuantityStep();
            } else if ("uhf_tag".equals(f.key)) {
                renderUhfTagStep();
            } else if (f.selectOptions != null || f.combo) {
                renderOptionsStep(f);
            } else {
                renderTextStep(f);
            }

            // Footer: Prev/Cancel | Skip | Next
            Button btnPrev = Ui.secondaryButton(this, stepIdx > 0 ? "← 上一步" : "取消");
            btnPrev.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (stepIdx > 0) goPrev();
                    else finish();
                }
            });
            Button btnSkip = Ui.secondaryButton(this, "跳过");
            btnSkip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    goNext();
                }
            });
            Button btnNext = Ui.button(this, stepIdx == total - 1 ? "去确认 →" : "下一步 →");
            btnNext.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (stepIdx >= 0 && stepIdx < steps.size() && "location".equals(steps.get(stepIdx).key)) {
                        String curLoc = safeStr(draft.get("location"));
                        String lastLoc = settings.getLastLocation();
                        if (curLoc.length() == 0 && locPath.isEmpty() && lastLoc.length() > 0) {
                            draft.put("location", lastLoc);
                        }
                    }
                    goNext();
                }
            });
            Ui.addRowChild(this, footerContainer, btnPrev, 1f, 6);
            Ui.addRowChild(this, footerContainer, btnSkip, 0.8f, 6);
            Ui.addRowChild(this, footerContainer, btnNext, 1.3f, 0);
        }

        bodyScroll.post(new Runnable() {
            @Override
            public void run() {
                bodyScroll.scrollTo(0, 0);
            }
        });
    }

    // =========================================================================
    // Step 1: CAS (Zero-Click Auto Recognition!)
    // =========================================================================

    private void renderCasStep() {
        // Display box (ultra-compact fixed height so entire CAS page fits 1 screen with ZERO scrolling)
        LinearLayout dispCard = Ui.card(this);
        dispCard.setPadding(Ui.dp(this, 10), Ui.dp(this, 5), Ui.dp(this, 10), Ui.dp(this, 5));
        tvCasDisp = new TextView(this);
        tvCasDisp.setTextSize(20);
        tvCasDisp.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tvCasDisp.setGravity(Gravity.CENTER_VERTICAL);
        tvCasDisp.setSingleLine(true);
        dispCard.addView(tvCasDisp);

        tvCasStatus = new TextView(this);
        tvCasStatus.setTextSize(11);
        tvCasStatus.setTypeface(Typeface.DEFAULT_BOLD);
        tvCasStatus.setSingleLine(true);
        dispCard.addView(tvCasStatus);
        LinearLayout.LayoutParams dclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dclp.bottomMargin = Ui.dp(this, 5);
        bodyContainer.addView(dispCard, dclp);

        // Fixed-height auto-recognized preview card (ALWAYS VISIBLE, NEVER changes height -> keypad NEVER moves!)
        casPreviewCard = new LinearLayout(this);
        casPreviewCard.setOrientation(LinearLayout.VERTICAL);
        casPreviewCard.setGravity(Gravity.CENTER_VERTICAL);
        casPreviewCard.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 4));
        GradientDrawable prevBg = new GradientDrawable();
        prevBg.setColor(0xFFECFDF5);
        prevBg.setCornerRadius(Ui.dp(this, 8));
        prevBg.setStroke(Ui.dp(this, 1), 0xFFA7F3D0);
        casPreviewCard.setBackground(prevBg);

        tvCasPreview = new TextView(this);
        tvCasPreview.setTextSize(13.5f);
        tvCasPreview.setTextColor(0xFF047857);
        tvCasPreview.setMaxLines(2);
        tvCasPreview.setEllipsize(android.text.TextUtils.TruncateAt.END);
        casPreviewCard.addView(tvCasPreview);

        tvCasFormulaMw = new TextView(this);
        tvCasFormulaMw.setTextSize(17);
        tvCasFormulaMw.setTypeface(Typeface.DEFAULT_BOLD);
        tvCasFormulaMw.setTextColor(Ui.COLOR_PRIMARY);
        tvCasFormulaMw.setSingleLine(true);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = Ui.dp(this, 2);
        casPreviewCard.addView(tvCasFormulaMw, flp);

        LinearLayout.LayoutParams prevCardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 70));
        prevCardLp.bottomMargin = Ui.dp(this, 5);
        bodyContainer.addView(casPreviewCard, prevCardLp);

        // 3x4 Compact Numeric Keypad (fixed screen position, zero scrolling!)
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(3);
        String[] keys = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "清空", "0", "退格"};
        for (final String k : keys) {
            Button btn = new Button(this);
            btn.setText(k);
            btn.setTextSize(k.length() > 1 ? 14 : 19);
            btn.setAllCaps(false);
            btn.setTypeface(Typeface.DEFAULT_BOLD);
            btn.setPadding(0, 0, 0, 0);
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
                    onCasKey(k);
                }
            });
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = 0;
            lp.height = Ui.dp(this, 39);
            lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            int m = Ui.dp(this, 2);
            lp.setMargins(m, m, m, m);
            grid.addView(btn, lp);
        }
        bodyContainer.addView(grid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        updateCasDisplayUi();
    }

    private void onCasKey(String k) {
        if ("清空".equals(k)) {
            casDigits = "";
            draft.put("cas", "");
            draft.put("name_zh", "");
            draft.put("name_en", "");
            draft.put("smiles", "");
            casFormula = "";
            casMw = 0.0;
        } else if ("退格".equals(k)) {
            if (casDigits.length() > 0) {
                casDigits = casDigits.substring(0, casDigits.length() - 1);
            }
        } else if (casDigits.length() < 10) {
            casDigits += k;
        }
        String fmt = formatCasDigits(casDigits);
        draft.put("cas", fmt);
        updateCasDisplayUi();
        renderPills();

        // Zero-click auto-recognition! Trigger lookup immediately when check-digit passes!
        if (CodingCatalog.isValidCas(fmt)) {
            triggerAutoCasLookup(fmt);
        }
    }

    private void updateCasDisplayUi() {
        if (tvCasDisp == null || tvCasStatus == null || tvCasPreview == null) return;
        String fmt = formatCasDigits(casDigits);
        if (fmt.length() == 0) {
            tvCasDisp.setText("只点数字，自动加横线");
            tvCasDisp.setTextColor(0xFF94A3B8);
            tvCasStatus.setText("输入有效 CAS 号后自动识别名称与结构");
            tvCasStatus.setTextColor(Ui.COLOR_MUTED);
        } else {
            tvCasDisp.setText(fmt);
            tvCasDisp.setTextColor(Ui.COLOR_TEXT);
            if (casDigits.length() < 5) {
                tvCasStatus.setText("CAS 需 5~10 位数字");
                tvCasStatus.setTextColor(Ui.COLOR_MUTED);
            } else if (CodingCatalog.isValidCas(fmt)) {
                tvCasStatus.setText("✓ CAS 校验位通过");
                tvCasStatus.setTextColor(Ui.COLOR_SUCCESS);
            } else {
                tvCasStatus.setText("✗ 校验位不通过，请核对数字");
                tvCasStatus.setTextColor(Ui.COLOR_DANGER);
            }
        }

        String zh = safeStr(draft.get("name_zh"));
        String en = safeStr(draft.get("name_en"));
        boolean hasNames = zh.length() > 0 || en.length() > 0;
        boolean hasChem = casFormula.length() > 0 || casMw > 0;
        if (hasNames || hasChem) {
            if (hasNames) {
                StringBuilder sb = new StringBuilder();
                if (zh.length() > 0) sb.append("✓ ").append(zh);
                if (en.length() > 0) {
                    if (sb.length() > 0) sb.append("\n");
                    else sb.append("✓ ");
                    sb.append(en);
                }
                tvCasPreview.setText(sb.toString());
                tvCasPreview.setTextColor(0xFF047857);
                tvCasPreview.setVisibility(View.VISIBLE);
            } else {
                tvCasPreview.setVisibility(View.GONE);
            }

            if (hasChem && tvCasFormulaMw != null) {
                SpannableStringBuilder fsb = new SpannableStringBuilder();
                if (casFormula.length() > 0) {
                    fsb.append(formatFormulaSubscript(casFormula));
                }
                if (casMw > 0) {
                    if (fsb.length() > 0) fsb.append("    ");
                    fsb.append(String.format(Locale.US, "MW %.1f", casMw));
                }
                tvCasFormulaMw.setText(fsb);
                tvCasFormulaMw.setVisibility(View.VISIBLE);
            } else if (tvCasFormulaMw != null) {
                tvCasFormulaMw.setVisibility(View.GONE);
            }

            if (casPreviewCard != null) casPreviewCard.setVisibility(View.VISIBLE);
        } else {
            // Keep preview card VISIBLE with fixed height so the keypad NEVER moves!
            tvCasPreview.setText("等待识别（输入完整 CAS 后自动显示名称、分子式与分子量）");
            tvCasPreview.setTextColor(0xFF94A3B8);
            tvCasPreview.setVisibility(View.VISIBLE);
            if (tvCasFormulaMw != null) tvCasFormulaMw.setVisibility(View.GONE);
            if (casPreviewCard != null) casPreviewCard.setVisibility(View.VISIBLE);
        }
    }

    private static CharSequence formatFormulaSubscript(String formula) {
        SpannableStringBuilder ssb = new SpannableStringBuilder(formula);
        for (int i = 0; i < formula.length(); i++) {
            char ch = formula.charAt(i);
            if (ch >= '0' && ch <= '9') {
                // Only subscript digits that follow an element letter or closing parenthesis/bracket
                boolean prevIsElem = (i > 0) && (Character.isLetter(formula.charAt(i - 1))
                        || formula.charAt(i - 1) == ')' || formula.charAt(i - 1) == ']'
                        || (formula.charAt(i - 1) >= '0' && formula.charAt(i - 1) <= '9'));
                if (prevIsElem) {
                    ssb.setSpan(new SubscriptSpan(), i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    ssb.setSpan(new RelativeSizeSpan(0.72f), i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
        }
        return ssb;
    }

    private void triggerAutoCasLookup(final String casStr) {
        final int seq = ++casLookupSeq;
        if (settings.getServerUrl().length() == 0) return;
        if (casPreviewCard != null && tvCasPreview != null) {
            tvCasPreview.setText("正在自动识别名称与结构…");
            tvCasPreview.setVisibility(View.VISIBLE);
            if (tvCasFormulaMw != null) tvCasFormulaMw.setVisibility(View.GONE);
            casPreviewCard.setVisibility(View.VISIBLE);
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final MoleculeStudioClient.CasInfo info = msClient.lookupCas(casStr);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (seq != casLookupSeq) return; // ignore stale response
                            if (info.nameZh.length() > 0) draft.put("name_zh", info.nameZh);
                            if (info.nameEn.length() > 0) draft.put("name_en", info.nameEn);
                            if (info.smiles.length() > 0) draft.put("smiles", info.smiles);
                            casFormula = info.formula;
                            casMw = info.mw;
                            updateCasDisplayUi();
                            renderPills();
                            if (info.nameZh.length() == 0 && info.nameEn.length() == 0 && info.formula.length() == 0 && casPreviewCard != null && tvCasPreview != null) {
                                tvCasPreview.setText("已校验 CAS，离线库暂无该名称（可继续录入）");
                                tvCasPreview.setVisibility(View.VISIBLE);
                                if (tvCasFormulaMw != null) tvCasFormulaMw.setVisibility(View.GONE);
                                casPreviewCard.setVisibility(View.VISIBLE);
                            }
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (seq != casLookupSeq) return;
                            String msg = e.getMessage() == null ? "网络异常" : e.getMessage();
                            if (msg.contains("JOIN_REQUIRED") || msg.contains("401")) {
                                msg = "未登录主机，请返回首页点「1. 连接主机」重新连接";
                            }
                            if (tvCasPreview != null) {
                                tvCasPreview.setText("⚠ 识别失败：" + msg);
                                tvCasPreview.setTextColor(Ui.COLOR_DANGER);
                                tvCasPreview.setVisibility(View.VISIBLE);
                            }
                            if (tvCasFormulaMw != null) tvCasFormulaMw.setVisibility(View.GONE);
                        }
                    });
                }
            }
        }, "ms-auto-cas").start();
    }

    private static String formatCasDigits(String digits) {
        if (digits == null) return "";
        String d = digits.replaceAll("[^0-9]", "");
        if (d.length() > 10) d = d.substring(0, 10);
        if (d.length() <= 3) return d;
        return d.substring(0, d.length() - 3) + "-" + d.substring(d.length() - 3, d.length() - 1) + "-" + d.substring(d.length() - 1);
    }

    // =========================================================================
    // Step 2: Location (Multi-Level Tree + Quick Pick)
    // =========================================================================

    private void renderLocationStep() {
        List<LocNode> curNodes = locationTree;
        final List<String> curNames = new ArrayList<>();
        for (int idx : locPath) {
            if (idx >= 0 && idx < curNodes.size()) {
                LocNode n = curNodes.get(idx);
                curNames.add(n.name);
                curNodes = n.children;
            } else {
                break;
            }
        }

        // Path breadcrumb bar + quick "上次位置" shortcut button on the right
        LinearLayout bar = Ui.card(this);
        LinearLayout topRow = Ui.row(this);
        String livePath = curNames.isEmpty() ? safeStr(draft.get("location")) : joinSlash(curNames);
        final String lastLoc = settings.getLastLocation();
        String crumbTxt;
        if (livePath.length() > 0) {
            crumbTxt = "当前路径：" + livePath;
        } else if (lastLoc.length() > 0) {
            crumbTxt = "直接点「下一步」默认沿用上次：" + lastLoc;
        } else {
            crumbTxt = "点击下方大按钮逐级选择位置…";
        }
        TextView tvCrumb = Ui.valueText(this, crumbTxt);
        tvCrumb.setTypeface(Typeface.DEFAULT_BOLD);
        Ui.addRowChild(this, topRow, tvCrumb, 1.3f, 6);

        if (lastLoc.length() > 0) {
            Button btnLast = Ui.successButton(this, "上次：" + lastLoc);
            btnLast.setTextSize(13);
            btnLast.setMinimumHeight(Ui.dp(this, 38));
            btnLast.setSingleLine(true);
            btnLast.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    draft.put("location", lastLoc);
                    locPath.clear();
                    goNext();
                }
            });
            Ui.addRowChild(this, topRow, btnLast, 1.0f, 0);
        }
        Ui.add(this, bar, topRow);

        if (!curNames.isEmpty()) {
            LinearLayout pathBtns = Ui.row(this);
            Button btnUp = Ui.secondaryButton(this, "← 上一级");
            btnUp.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!locPath.isEmpty()) locPath.remove(locPath.size() - 1);
                    renderStep();
                }
            });
            Button btnHere = Ui.successButton(this, "✓ 就选这里");
            btnHere.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    draft.put("location", joinSlash(curNames));
                    locPath.clear();
                    goNext();
                }
            });
            Ui.addRowChild(this, pathBtns, btnUp, 1f, 6);
            Ui.addRowChild(this, pathBtns, btnHere, 1.2f, 0);
            bar.addView(pathBtns);
        }
        Ui.add(this, bodyContainer, bar);

        // Big 2-column grid of location nodes
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(2);
        final List<LocNode> nodesRef = curNodes;
        for (int i = 0; i < nodesRef.size(); i++) {
            final int idx = i;
            final LocNode nd = nodesRef.get(i);
            final boolean hasSub = !nd.children.isEmpty();
            Button b = bigOptionButton(nd.name + (hasSub ? " ▸" : ""), nd.name.equals(draft.get("location")));
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    locPath.add(idx);
                    List<String> nextNames = new ArrayList<>(curNames);
                    nextNames.add(nd.name);
                    draft.put("location", joinSlash(nextNames));
                    if (hasSub) {
                        renderStep();
                    } else {
                        locPath.clear();
                        goNext();
                    }
                }
            });
            addGridButton(grid, b, 54);
        }
        Ui.add(this, bodyContainer, grid);

        // Custom location input
        addCustomInputRow("或输入自定义位置（支持 / 分隔）…", livePath, "location", false);
    }

    private static String joinSlash(List<String> parts) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) sb.append("/");
            sb.append(parts.get(i));
        }
        return sb.toString();
    }

    // =========================================================================
    // Step 3: Spec (Quick Specs + Custom Numpad + Units)
    // =========================================================================

    private void renderSpecStep() {
        LinearLayout dispCard = Ui.card(this);
        tvSpecDisp = Ui.heading(this, "");
        tvSpecDisp.setTextSize(18);
        updateSpecDisplayUi();
        dispCard.addView(tvSpecDisp);
        Ui.add(this, bodyContainer, dispCard);

        // Quick preset buttons (2 columns)
        List<String> quickSpecs = gatherComboOptions("spec");
        int count = Math.min(quickSpecs.size(), 10);
        GridLayout qGrid = new GridLayout(this);
        qGrid.setColumnCount(2);
        for (int i = 0; i < count; i++) {
            final String opt = quickSpecs.get(i);
            Button b = bigOptionButton(opt, opt.equals(draft.get("spec")));
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    specNum = "";
                    draft.put("spec", opt);
                    goNext();
                }
            });
            addGridButton(qGrid, b, 50);
        }
        Ui.add(this, bodyContainer, qGrid);

        Ui.add(this, bodyContainer, Ui.label(this, "或自定义规格：先点数字，再点下方单位（自动进入下一步）"));

        // Numeric keypad (3 columns)
        GridLayout numGrid = new GridLayout(this);
        numGrid.setColumnCount(3);
        String[] nkeys = {"1", "2", "3", "4", "5", "6", "7", "8", "9", ".", "0", "退格"};
        for (final String k : nkeys) {
            Button btn = bigOptionButton(k, false);
            btn.setTextSize(18);
            btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if ("退格".equals(k)) {
                        if (specNum.length() > 0) specNum = specNum.substring(0, specNum.length() - 1);
                    } else if (".".equals(k)) {
                        if (!specNum.contains(".")) specNum += (specNum.length() == 0 ? "0." : ".");
                    } else if (specNum.length() < 8) {
                        specNum += k;
                    }
                    updateSpecDisplayUi();
                }
            });
            addGridButton(numGrid, btn, 46);
        }
        Ui.add(this, bodyContainer, numGrid);

        // Unit buttons (4 columns)
        GridLayout uGrid = new GridLayout(this);
        uGrid.setColumnCount(4);
        for (final String u : SPEC_UNITS) {
            Button btn = Ui.button(this, u);
            btn.setTextSize(15);
            btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    String val = specNum.length() > 0 ? (specNum + " " + u) : u;
                    specNum = "";
                    draft.put("spec", val);
                    goNext();
                }
            });
            addGridButton(uGrid, btn, 46);
        }
        Ui.add(this, bodyContainer, uGrid);
    }

    private void updateSpecDisplayUi() {
        if (tvSpecDisp == null) return;
        if (specNum.length() > 0) {
            tvSpecDisp.setText(specNum + " （请点下方单位）");
            tvSpecDisp.setTextColor(Ui.COLOR_PRIMARY);
        } else {
            String cur = safeStr(draft.get("spec"));
            tvSpecDisp.setText(cur.length() > 0 ? ("已选：" + cur) : "点快捷规格，或输数字+单位");
            tvSpecDisp.setTextColor(cur.length() > 0 ? Ui.COLOR_SUCCESS : 0xFF94A3B8);
        }
    }

    // =========================================================================
    // Step 4: Quantity (Big Buttons 1..10)
    // =========================================================================

    private void renderQuantityStep() {
        String[] nums = {"1", "2", "3", "4", "5", "6", "8", "10"};
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(2);
        String cur = safeStr(draft.get("quantity"));
        for (final String n : nums) {
            Button b = bigOptionButton(n + " 瓶", n.equals(cur));
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    draft.put("quantity", n);
                    goNext();
                }
            });
            addGridButton(grid, b, 54);
        }
        Ui.add(this, bodyContainer, grid);
        addCustomInputRow("自定义数量", cur, "quantity", true);
    }

    // =========================================================================
    // Generic Big-Button Options Step (purity, brand, supplier, category, status)
    // =========================================================================

    private void renderOptionsStep(final FieldDef f) {
        List<String> opts = f.selectOptions != null
                ? Arrays.asList(f.selectOptions)
                : gatherComboOptions(f.key);
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(2);
        String cur = safeStr(draft.get(f.key));
        for (final String o : opts) {
            Button b = bigOptionButton(o, o.equals(cur));
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    draft.put(f.key, o);
                    goNext();
                }
            });
            addGridButton(grid, b, 54);
        }
        Ui.add(this, bodyContainer, grid);

        if (f.selectOptions == null) {
            addCustomInputRow("没有想要的？直接输入自定义" + shortLabel(f.label) + "…", cur, f.key, false);
        }
    }

    // =========================================================================
    // Generic Free-Text Step (notes, batch_no, name_zh, etc.)
    // =========================================================================

    private void renderTextStep(FieldDef f) {
        etStepText = Ui.input(this, "输入" + shortLabel(f.label) + "…");
        if (f.textarea) {
            etStepText.setSingleLine(false);
            etStepText.setMinLines(3);
            etStepText.setGravity(Gravity.TOP | Gravity.START);
        }
        etStepText.setText(safeStr(draft.get(f.key)));
        Ui.add(this, bodyContainer, etStepText);
    }

    // =========================================================================
    // UHF Tag Step (128bit UHF 贴纸: Safe Blank-Tag-Only Write + Trigger Key)
    // =========================================================================

    private void renderUhfTagStep() {
        LinearLayout card = Ui.card(this);
        String curEpc = safeStr(draft.get("epc_hex"));
        tvUhfStatus = Ui.valueText(this, curEpc.length() > 0
                ? ("已写入/绑定 128bit EPC：\n" + CodingCatalog.describeEpc(curEpc, settings.getCodebooksJson()) + "\n" + curEpc)
                : "将贴好空白 128bit UHF 贴纸的新瓶贴近天线，点下方绿色大按钮（或扣扳机）自动分配品牌/位置编码并写入。系统默认只写空白乱码新标签，自动跳过旧瓶防误写。");
        tvUhfStatus.setTextColor(curEpc.length() > 0 ? Ui.COLOR_SUCCESS : Ui.COLOR_MUTED);
        Ui.add(this, card, tvUhfStatus);

        Button btnWrite = Ui.successButton(this, "写入 128bit UHF 贴纸（仅写空白新标签）");
        btnWrite.setMinimumHeight(Ui.dp(this, 58));
        btnWrite.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                allocateAndWrite128BlankTag();
            }
        });
        Ui.add(this, card, btnWrite);

        Button btnScan = Ui.secondaryButton(this, "仅读取现有标签 EPC（不改写）");
        btnScan.setMinimumHeight(Ui.dp(this, 48));
        btnScan.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                scanStrongestTag(true);
            }
        });
        Ui.add(this, card, btnScan);

        etStepText = Ui.input(this, "32 位十六进制 128bit EPC（留空则入库时自动分配）");
        etStepText.setText(curEpc);
        card.addView(etStepText);
        Ui.add(this, bodyContainer, card);

        // Pre-allocate 128-bit EPC and pre-warm UHF reader in background so writing is instant!
        preWarmUhfAndAllocateEpc();
    }

    private String currentAllocKey() {
        return safeStr(draft.get("cas")) + "|" + safeStr(draft.get("brand")) + "|"
                + safeStr(draft.get("location")) + "|" + safeStr(draft.get("spec"));
    }

    private void preWarmUhfAndAllocateEpc() {
        final String key = currentAllocKey();
        if (!key.equals(preAllocatedKey) || preAllocatedEpc.length() != 32) {
            // Generate 128-bit EPC 100% locally in <1ms (zero network wait!), synced back to PC on save!
            String cas = safeStr(draft.get("cas"));
            String brand = safeStr(draft.get("brand"));
            String location = safeStr(draft.get("location"));
            String spec = safeStr(draft.get("spec"));
            preAllocatedEpc = CodingCatalog.generateLocalMs128Epc(cas, brand, location, spec, settings, db);
            preAllocatedKey = key;
            CodingCatalog.Ms128Info parsed = CodingCatalog.parseMs128Epc(preAllocatedEpc);
            preAllocatedNote = parsed != null
                    ? String.format(Locale.US, "品牌#%03d 位置#%03d 序号#%02d", parsed.brandCode, parsed.locationCode, parsed.bottleSeq)
                    : "本地 128bit";
        }
        if (tvUhfStatus != null && safeStr(draft.get("epc_hex")).length() == 0 && !uhfBusy) {
            tvUhfStatus.setText("✓ 本地 128bit 编码已秒生成（" + preAllocatedNote + "），扣扳机或点绿色按钮立即写空白新标签！");
            tvUhfStatus.setTextColor(Ui.COLOR_PRIMARY);
        }
        // Only pre-warm hardware UHF connection in background (no network needed)
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (rfid.isSdkPresent() && !rfid.isConnected()) {
                        rfid.ensureConnected();
                    }
                } catch (Exception ignored) {
                }
            }
        }, "uhf-prewarm").start();
    }

    // =========================================================================
    // Final Review & Save Step
    // =========================================================================

    private void renderReviewStep() {
        TextView title = Ui.heading(this, "核对并保存试剂");
        title.setTextSize(19);
        Ui.add(this, bodyContainer, title);

        String zh = safeStr(draft.get("name_zh"));
        String en = safeStr(draft.get("name_en"));
        if (zh.length() > 0 || en.length() > 0) {
            LinearLayout nameCard = Ui.card(this);
            TextView tvN = Ui.heading(this, (zh.length() > 0 ? zh : en));
            tvN.setTextColor(Ui.COLOR_SUCCESS);
            nameCard.addView(tvN);
            if (zh.length() > 0 && en.length() > 0) {
                nameCard.addView(Ui.label(this, en + (casFormula.length() > 0 ? (" · " + casFormula) : "")));
            }
            Ui.add(this, bodyContainer, nameCard);
        }

        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(2);
        for (int i = 0; i < steps.size(); i++) {
            final int jumpIdx = i;
            FieldDef f = steps.get(i);
            String val = "uhf_tag".equals(f.key) ? safeStr(draft.get("epc_hex")) : safeStr(draft.get(f.key));
            if ("uhf_tag".equals(f.key) && val.length() > 0) {
                val = CodingCatalog.describeEpc(val, settings.getCodebooksJson());
            }
            LinearLayout cell = Ui.card(this);
            cell.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
            TextView kTv = new TextView(this);
            kTv.setText(shortLabel(f.label));
            kTv.setTextSize(11);
            kTv.setTextColor(Ui.COLOR_MUTED);
            TextView vTv = new TextView(this);
            vTv.setText(val.length() > 0 ? val : "—");
            vTv.setTextSize(14);
            vTv.setTypeface(Typeface.DEFAULT_BOLD);
            vTv.setTextColor(Ui.COLOR_TEXT);
            cell.addView(kTv);
            cell.addView(vTv);
            cell.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    stepIdx = jumpIdx;
                    renderStep();
                }
            });
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = 0;
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            int m = Ui.dp(this, 4);
            lp.setMargins(m, m, m, m);
            grid.addView(cell, lp);
        }
        Ui.add(this, bodyContainer, grid);
        Ui.add(this, bodyContainer, Ui.label(this, "点击上方任意一项可快速返回修改"));

        Button btnPrev = Ui.secondaryButton(this, "← 上一步");
        btnPrev.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                goPrev();
            }
        });
        Button btnSaveNext = Ui.button(this, "保存并继续");
        btnSaveNext.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                submitBottle(true);
            }
        });
        Button btnSaveDone = Ui.successButton(this, "✓ 立即入库");
        btnSaveDone.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                submitBottle(false);
            }
        });
        Ui.addRowChild(this, footerContainer, btnPrev, 0.9f, 5);
        Ui.addRowChild(this, footerContainer, btnSaveNext, 1.1f, 5);
        Ui.addRowChild(this, footerContainer, btnSaveDone, 1.2f, 0);
    }

    // =========================================================================
    // UI Helpers
    // =========================================================================

    private Button bigOptionButton(String text, boolean selected) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(16);
        b.setAllCaps(false);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(Ui.dp(this, 10));
        if (selected) {
            bg.setColor(0xFFDBEAFE);
            bg.setStroke(Ui.dp(this, 2), Ui.COLOR_PRIMARY);
            b.setTextColor(Ui.COLOR_PRIMARY);
        } else {
            bg.setColor(Color.WHITE);
            bg.setStroke(Ui.dp(this, 1), 0xFFCBD5E1);
            b.setTextColor(Ui.COLOR_TEXT);
        }
        b.setBackground(bg);
        b.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
        return b;
    }

    private void addGridButton(GridLayout grid, View btn, int heightDp) {
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = 0;
        lp.height = Ui.dp(this, heightDp);
        lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
        int m = Ui.dp(this, 4);
        lp.setMargins(m, m, m, m);
        grid.addView(btn, lp);
    }

    private void addCustomInputRow(String hint, String initVal, final String fieldKey, boolean numeric) {
        LinearLayout row = Ui.row(this);
        final EditText et = Ui.input(this, hint);
        if (numeric) et.setInputType(InputType.TYPE_CLASS_NUMBER);
        et.setText(initVal);
        etStepText = et;
        Button ok = Ui.button(this, "确定");
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String val = et.getText() == null ? "" : et.getText().toString().trim();
                draft.put(fieldKey, val);
                locPath.clear();
                goNext();
            }
        });
        Ui.addRowChild(this, row, et, 1.8f, 6);
        Ui.addRowChild(this, row, ok, 0.7f, 0);
        Ui.add(this, bodyContainer, row);
    }

    // =========================================================================
    // Hardware Trigger & UHF Operations
    // =========================================================================

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (isTriggerKey(keyCode) && event.getRepeatCount() == 0) {
            boolean onUhfStep = (stepIdx < steps.size() && "uhf_tag".equals(steps.get(stepIdx).key));
            if (onUhfStep) {
                allocateAndWrite128BlankTag();
            } else {
                scanStrongestTag(false);
            }
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void scanStrongestTag(final boolean autoAdvance) {
        if (uhfBusy) return;
        uhfBusy = true;
        if (tvUhfStatus != null) {
            tvUhfStatus.setText("正在扫描最近 UHF 标签…");
            tvUhfStatus.setTextColor(Ui.COLOR_PRIMARY);
        }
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
                            uhfBusy = false;
                            if (tags.isEmpty()) {
                                String msg = "未读到标签，请将试剂瓶贴近手持机顶部天线重试";
                                if (tvUhfStatus != null) {
                                    tvUhfStatus.setText(msg);
                                    tvUhfStatus.setTextColor(Ui.COLOR_WARN);
                                } else {
                                    Ui.toast(NewBottleActivity.this, msg);
                                }
                                return;
                            }
                            if (tone != null) {
                                try {
                                    tone.startTone(ToneGenerator.TONE_PROP_BEEP, 60);
                                } catch (Throwable ignored) {
                                }
                            }
                            TagReading top = tags.get(0);
                            draft.put("epc_hex", top.epc);
                            if (etStepText != null && stepIdx < steps.size() && "uhf_tag".equals(steps.get(stepIdx).key)) {
                                etStepText.setText(top.epc);
                            }
                            ItemRecord existing = db.findByEpc(top.epc);
                            renderPills();
                            if (existing != null) {
                                String warn = "注意：该 EPC 已绑定「" + existing.displayName() + "」！(RSSI " + top.rssi + ")";
                                if (tvUhfStatus != null) {
                                    tvUhfStatus.setText(warn);
                                    tvUhfStatus.setTextColor(Ui.COLOR_DANGER);
                                } else {
                                    Ui.toast(NewBottleActivity.this, warn);
                                }
                            } else {
                                String ok = "已绑定标签：" + CodingCatalog.describeEpc(top.epc) + " (RSSI " + top.rssi + ")";
                                if (tvUhfStatus != null) {
                                    tvUhfStatus.setText(ok);
                                    tvUhfStatus.setTextColor(Ui.COLOR_SUCCESS);
                                } else {
                                    Ui.toast(NewBottleActivity.this, ok);
                                }
                                if (autoAdvance) {
                                    goNext();
                                }
                            }
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            uhfBusy = false;
                            if (tvUhfStatus != null) {
                                tvUhfStatus.setText("扫描失败：" + e.getMessage());
                                tvUhfStatus.setTextColor(Ui.COLOR_DANGER);
                            } else {
                                Ui.toast(NewBottleActivity.this, "扫描失败：" + e.getMessage());
                            }
                        }
                    });
                }
            }
        }, "uhf-wiz-scan").start();
    }

    private void allocateAndWrite128BlankTag() {
        if (uhfBusy) return;
        uhfBusy = true;
        final String cas = safeStr(draft.get("cas"));
        final String brand = safeStr(draft.get("brand"));
        final String location = safeStr(draft.get("location"));
        final String spec = safeStr(draft.get("spec"));
        final String key = currentAllocKey();
        if (!key.equals(preAllocatedKey) || preAllocatedEpc.length() != 32) {
            preAllocatedEpc = CodingCatalog.generateLocalMs128Epc(cas, brand, location, spec, settings, db);
            preAllocatedKey = key;
            CodingCatalog.Ms128Info parsed = CodingCatalog.parseMs128Epc(preAllocatedEpc);
            preAllocatedNote = parsed != null
                    ? String.format(Locale.US, "品牌#%03d 位置#%03d 序号#%02d", parsed.brandCode, parsed.locationCode, parsed.bottleSeq)
                    : "本地 128bit";
        }
        final String epcToWrite = preAllocatedEpc;
        final String noteStr = preAllocatedNote;
        if (tvUhfStatus != null) {
            tvUhfStatus.setText("正在直接写入空白新标签（" + noteStr + "）…");
            tvUhfStatus.setTextColor(Ui.COLOR_PRIMARY);
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final RfidManager.StrongestWriteResult res = rfid.writeNewBlankTag128(epcToWrite, "00000000");
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            uhfBusy = false;
                            if (tone != null) {
                                try {
                                    tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 80);
                                } catch (Throwable ignored) {
                                }
                            }
                            draft.put("epc_hex", epcToWrite);
                            if (etStepText != null) etStepText.setText(epcToWrite);
                            if (tvUhfStatus != null) {
                                tvUhfStatus.setText("✓ 128bit 写入并验证成功（" + noteStr + "，RSSI " + res.after.rssi + "）\n"
                                        + CodingCatalog.describeEpc(epcToWrite, settings.getCodebooksJson()));
                                tvUhfStatus.setTextColor(Ui.COLOR_SUCCESS);
                            }
                            renderPills();
                            goNext();
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            uhfBusy = false;
                            if (tvUhfStatus != null) {
                                tvUhfStatus.setText("写入中止：" + e.getMessage());
                                tvUhfStatus.setTextColor(Ui.COLOR_DANGER);
                            }
                        }
                    });
                }
            }
        }, "uhf-wiz-write-128").start();
    }

    // =========================================================================
    // Submit to MoleculeStudio
    // =========================================================================

    private void submitBottle(final boolean keepGoing) {
        final ItemRecord item = new ItemRecord();
        item.cas = safeStr(draft.get("cas"));
        item.nameZh = safeStr(draft.get("name_zh"));
        item.nameEn = safeStr(draft.get("name_en"));
        item.smiles = safeStr(draft.get("smiles"));
        item.formula = casFormula;
        item.brand = safeStr(draft.get("brand"));
        item.supplier = safeStr(draft.get("supplier"));
        item.category = safeStr(draft.get("category"));
        item.purity = safeStr(draft.get("purity"));
        item.spec = safeStr(draft.get("spec"));
        item.quantity = safeStr(draft.get("quantity"));
        if (item.quantity.length() == 0) item.quantity = "1";
        item.location = safeStr(draft.get("location"));
        item.status = safeStr(draft.get("status"));
        if (item.status.length() == 0) item.status = "在库";
        item.epcHex = DatabaseHelper.normalizeHex(safeStr(draft.get("epc_hex")));
        item.batchNo = safeStr(draft.get("batch_no"));
        item.expiryDate = safeStr(draft.get("expiry_date"));
        item.price = safeStr(draft.get("price"));
        item.barcode = safeStr(draft.get("barcode"));
        item.creator = safeStr(draft.get("creator"));
        if (item.creator.length() == 0) item.creator = settings.getMemberName();
        item.createdDate = safeStr(draft.get("created_date"));
        item.notes = safeStr(draft.get("notes"));

        if (item.cas.length() == 0 && item.nameZh.length() == 0 && item.nameEn.length() == 0) {
            Ui.toast(this, "请至少填写 CAS 号或试剂名称");
            stepIdx = 0;
            renderStep();
            return;
        }
        if (item.location.length() > 0) settings.setLastLocation(item.location);

        for (int i = 0; i < footerContainer.getChildCount(); i++) {
            footerContainer.getChildAt(i).setEnabled(false);
        }

        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean syncedOnline = false;
                String errMsg = "";
                ItemRecord finalItem = item;
                if (settings.getServerUrl().length() > 0) {
                    try {
                        finalItem = msClient.upsertReagent(item);
                        finalItem.pendingSync = false;
                        syncedOnline = true;
                    } catch (Exception e) {
                        errMsg = e.getMessage();
                        finalItem.pendingSync = true;
                    }
                } else {
                    finalItem.pendingSync = true;
                    errMsg = "未配置主机";
                }
                db.upsertLocal(finalItem);

                final boolean okOnline = syncedOnline;
                final String finalErr = errMsg;
                final ItemRecord savedRef = finalItem;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (okOnline) {
                            Ui.toast(NewBottleActivity.this, "✓ 已入库 MoleculeStudio：" + savedRef.displayName());
                        } else {
                            Ui.toast(NewBottleActivity.this, "已暂存本地队列（" + finalErr + "）");
                        }
                        if (keepGoing) {
                            initDraft(item.location, item.brand, item.supplier);
                            renderStep();
                        } else {
                            finish();
                        }
                    }
                });
            }
        }, "ms-wiz-submit").start();
    }

    private static String safeStr(String s) {
        return s == null ? "" : s.trim();
    }
}
