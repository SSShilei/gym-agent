package com.shilei.gym.ui;

import android.text.*;
import android.view.*;
import android.widget.*;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.shilei.gym.R;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.training.Training;
import java.math.BigDecimal;
import java.util.*;
import java.util.function.Consumer;

import static com.shilei.gym.ui.TrainingPage.*;

/** Scrolling sheets never mutate a published State. Editors hand validated values to the page. */
final class Editor {
    private final TrainingPage page;
    final BottomSheetDialog sheet;
    final LinearLayout box;
    final LinearLayout footer;
    private Editor(TrainingPage page,PlanSheet panel) {
        this.page=page;
        sheet=panel.sheet;
        box=panel.box;
        footer=panel.footer;
    }
    Editor(TrainingPage page, String title) { this(page,title,false); }
    Editor(TrainingPage page, String title,boolean fixed) {
        this.page = page;
        sheet = page.track(new BottomSheetDialog(page.requireContext()));
        ScrollView scroll = new ScrollView(sheet.getContext());
        box = new LinearLayout(scroll.getContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(page.dp(20), page.dp(16), page.dp(20), page.dp(24));
        scroll.addView(box, -1, -2);
        if (fixed) {
            LinearLayout root=new LinearLayout(scroll.getContext());
            root.setOrientation(LinearLayout.VERTICAL);
            LinearLayout header=page.line(root);
            header.setPadding(page.dp(16),page.dp(4),page.dp(8),0);
            page.label(header,title,20,true);
            page.button(header,"关闭",false,sheet::dismiss)
                    .setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
            root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
            footer=new LinearLayout(scroll.getContext());
            footer.setOrientation(LinearLayout.VERTICAL);
            footer.setPadding(page.dp(16),0,page.dp(16),page.dp(12));
            root.addView(footer,-1,-2);
            sheet.setContentView(root,new ViewGroup.LayoutParams(-1,-1));
            sheet.getBehavior().setSkipCollapsed(true);
            if (sheet.getWindow()!=null)
                sheet.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        } else {
            footer=box;
            sheet.setContentView(scroll);
            page.label(box, title, 21, true);
        }
        sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
    }
    void show() { sheet.show(); }
    EditText field(String label, String value, int type) {
        TextInputLayout layout = new TextInputLayout(box.getContext());
        layout.setHint(label);
        TextInputEditText input = new TextInputEditText(layout.getContext());
        input.setInputType(type);
        input.setSaveEnabled(false);
        input.setText(value);
        input.setSelectAllOnFocus(true);
        layout.addView(input, -1, -2);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1,-2);
        params.topMargin = page.dp(8);
        box.addView(layout,params);
        return input;
    }
    EditText count(String label, int n) { return field(label, String.valueOf(n), InputType.TYPE_CLASS_NUMBER); }
    EditText weight(String label, Integer g) {
        return field(label, kg(g), InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
    }
    MaterialCheckBox check(String label, boolean checked) {
        MaterialCheckBox checkbox = new MaterialCheckBox(box.getContext());
        checkbox.setText(label);
        checkbox.setChecked(checked);
        box.addView(checkbox, -1, -2);
        return checkbox;
    }
    Spinner choice(LinearLayout parent, List<String> options) {
        Spinner menu = new Spinner(box.getContext());
        menu.setAdapter(new ArrayAdapter<>(box.getContext(), android.R.layout.simple_spinner_dropdown_item, options));
        menu.setMinimumHeight(page.dp(48));
        page.add(parent, menu);
        return menu;
    }
    void save(String label, Runnable apply) {
        page.button(footer, label, true, () -> {
            try { apply.run(); sheet.dismiss(); }
            catch (IllegalArgumentException ex) { page.toast(ex.getMessage()); }
        });
        show();
    }
    static String value(EditText input) { return input.getText().toString().trim(); }
    static int number(EditText input, int min, int max) {
        try {
            int n = Integer.parseInt(value(input));
            if (n >= min && n <= max) return n;
        } catch (NumberFormatException ignored) { }
        throw new IllegalArgumentException("请输入 " + min + " 到 " + max + " 之间的整数");
    }
    static Integer grams(EditText input) {
        return input == null || value(input).isEmpty() ? null : parseWeight(value(input));
    }
    static int parseWeight(String value) {
        try {
            int g = new BigDecimal(value).movePointRight(3).intValueExact();
            if (g >= 0 && g <= 5000000) return g;
        } catch (NumberFormatException | ArithmeticException ignored) { }
        throw new IllegalArgumentException("重量须为 0 至 5000 千克，最多三位小数");
    }

    record Values(SetRow row, boolean recalculate) {}
    static void set(TrainingPage page, Entry entry, SetRow initial, boolean adding,
                    boolean actual, Consumer<Values> action) {
        String title = actual ? "更正实绩" : adding ? "增加一组" : "修改目标";
        Editor ui = new Editor(page, title + " · " + entry.name);
        page.label(ui.box, (initial.warmup ? "热身组" : "工作组") + "    ·    " + load(entry.load), 15, false);
        EditText weight = entry.load == Load.BODY ? null : ui.weight(load(entry.load) + " kg（可空）",
                actual ? initial.actualGrams : initial.grams);
        EditText reps = ui.count(entry.timed ? "时长（秒）" : "次数",
                actual ? initial.actualCount : initial.count);
        EditText rest = actual ? null : ui.count("休息（秒）", initial.restSeconds);
        CheckBox recalc = actual || initial.warmup || adding || weight == null ? null :
                ui.check("一并重算未手改的自动热身组", false);
        ui.save(actual ? "保存更正" : "确认目标", () -> action.accept(new Values(Training.target(grams(weight),
                number(reps,1,entry.timed ? 86400 : 10000), rest == null ? 0 : number(rest,0,3600),
                initial.warmup), recalc != null && recalc.isChecked())));
    }

    static void configure(TrainingPage page, Exercise e, String action, Consumer<Entry> apply) {
        configure(page,e,action,null,apply);
    }

    static void configure(TrainingPage page, Exercise e, String action,Entry target,Consumer<Entry> apply) {
        Editor ui = new Editor(page, new PlanSheet(page,e.name));
        page.label(ui.box, e.muscle + "    ·    " + e.equipment + "    ·    " + load(e.load), 14, false);
        page.demonstration(ui.box,e.id,false);
        page.label(ui.box, e.instructions, 16, false);
        SetRow first=target==null ? null : target.sets.stream().filter(r -> !r.warmup).findFirst().orElse(null);
        EditText sets = ui.count("工作组数", target==null ? 3 : (int)target.sets.stream().filter(r -> !r.warmup).count());
        EditText weight = e.load == Load.BODY ? null : ui.weight(load(e.load) + " kg（可空）", first==null ? null : first.grams);
        EditText reps = ui.count(e.timed ? "每组秒数" : "每组次数", first==null ? (e.timed ? 30 : 10) : first.count);
        EditText rest = ui.count("休息（秒）", first==null?90:first.restSeconds);
        MaterialCheckBox warm = weight == null || e.load == Load.ASSISTED ? null :
                ui.check("按器械档位生成热身组",target==null || !Boolean.FALSE.equals(target.warmupEnabled));
        ui.save(action, () -> {
            Entry entry = Training.entry(page.data, e.id, number(sets,1,100), grams(weight),
                    number(reps,1,e.timed ? 86400 : 10000), number(rest,0,3600));
            if (warm != null) {
                entry.warmupEnabled = warm.isChecked();
                if (entry.warmupEnabled) Training.warmup(page.data, entry);
            }
            apply.accept(entry);
        });
    }

    static void picker(TrainingPage page, String title, Consumer<Exercise> choose, Consumer<Exercise> quick) {
        picker(page,title,choose,quick,null);
    }

    static void picker(TrainingPage page, String title, Consumer<Exercise> choose, Consumer<Exercise> quick,Entry replacing) {
        PlanSheet panel=new PlanSheet(page,title,true);
        Editor ui=new Editor(page,panel);
        var context=page.requireContext();
        var controls=panel.pinned;
        // On very short displays leave space for at least one result above the keyboard.
        if(context.getResources().getConfiguration().screenHeightDp<480) controls=ui.box;
        else controls.setPadding(page.dp(13),0,page.dp(13),page.dp(4));
        var searchBar=page.line(controls);
        searchBar.setBackground(WeekStrip.round(context,14,context.getColor(R.color.fog)));
        EditText query=new androidx.appcompat.widget.AppCompatEditText(context);
        query.setBackground(null);
        query.setPadding(page.dp(14),page.dp(9),page.dp(6),page.dp(9));
        query.setMinHeight(page.dp(48));
        query.setTextSize(15);
        query.setHint(R.string.exercise_query);
        query.setTextColor(context.getColor(R.color.ink));
        query.setHintTextColor(context.getColor(R.color.muted));
        query.setSingleLine(true);
        query.setInputType(InputType.TYPE_CLASS_TEXT);
        query.setSaveEnabled(false);
        query.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        page.add(searchBar,query);
        var clear=PlanSheet.chip(page,searchBar,"",0,R.drawable.plan22_close,() -> query.setText(""));
        clear.setLayoutParams(new LinearLayout.LayoutParams(page.dp(48),-2));
        clear.setContentDescription("清空搜索");
        clear.setIconPadding(0);
        clear.setVisibility(View.GONE);
        Set<String> muscles = new LinkedHashSet<>(), gear = new LinkedHashSet<>();
        muscles.add("全部部位");
        gear.add("全部器械");
        for (Exercise e : Training.search(page.data,"","","")) {
            muscles.add(e.muscle);
            gear.add(e.equipment);
        }
        LinearLayout filters = page.line(controls);
        Spinner region = ui.choice(filters, new ArrayList<>(muscles));
        Spinner equipment = ui.choice(filters, new ArrayList<>(gear));
        if (quick != null) page.label(ui.box, "点名称查看说明与配置。快捷添加为 3 组，每组 10 次或 30 秒。", 13, false);
        LinearLayout items = new LinearLayout(ui.box.getContext());
        items.setOrientation(LinearLayout.VERTICAL);
        ui.box.addView(items, -1, -2);
        Runnable search = () -> {
            if (page.data == null) return;
            clear.setVisibility(query.length()==0 ? View.GONE : View.VISIBLE);
            panel.scroll.scrollTo(0,0);
            items.removeAllViews();
            List<Exercise> found=Training.search(page.data, value(query),
                    region.getSelectedItemPosition() == 0 ? "" : region.getSelectedItem().toString(),
                    equipment.getSelectedItemPosition() == 0 ? "" : equipment.getSelectedItem().toString());
            if (replacing!=null) {
                List<String> rank=com.shilei.gym.training.Equipment.alternatives(page.data,replacing,Collections.emptySet())
                        .stream().map(x -> x.id).collect(java.util.stream.Collectors.toList());
                found.removeIf(x -> !rank.contains(x.id));
                found.sort(Comparator.comparingInt(x -> rank.indexOf(x.id)));
            }
            for(Exercise e:found) {
                LinearLayout line = page.line(items);
                var card=WeekStrip.round(context,16,context.getColor(R.color.card_surface));
                card.setStroke(page.dp(1),context.getColor(R.color.edge));
                line.setBackground(card);
                line.setPadding(page.dp(13),0,page.dp(10),0);
                ((LinearLayout.LayoutParams)line.getLayoutParams()).bottomMargin=page.dp(9);
                var titleText=new SpannableString(e.name+"\n"+e.equipment+" · "+e.muscle);
                int end=e.name.length();
                titleText.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),0,end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                titleText.setSpan(new android.text.style.ForegroundColorSpan(context.getColor(R.color.ink)),0,end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                titleText.setSpan(new android.text.style.RelativeSizeSpan(1.15f),0,end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                TextView name = page.label(line,"",13,false);
                name.setText(titleText);
                name.setMinHeight(page.dp(67));
                name.setLineSpacing(page.dp(4),1);
                name.setGravity(Gravity.CENTER_VERTICAL);
                name.setOnClickListener(v -> { ui.sheet.dismiss(); choose.accept(e); });
                name.setFocusable(true);
                if (quick==null) {
                    var arrow=androidx.appcompat.content.res.AppCompatResources.getDrawable(context,R.drawable.v22_chevron);
                    arrow.setBounds(0,0,page.dp(18),page.dp(18));
                    name.setCompoundDrawablesRelative(null,null,arrow,null);
                    name.setCompoundDrawablePadding(page.dp(8));
                    line.setOnClickListener(v -> name.performClick());
                    line.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                }
                if (quick != null) {
                    View add = page.button(line, "＋ 添加", false, () -> quick.accept(e));
                    add.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
                }
            }
            if (items.getChildCount() == 0) page.label(items, "没有匹配项，可在设置中管理器械和动作。", 15,false);
        };
        AdapterView.OnItemSelectedListener listener = new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> v,View x,int p,long id) { search.run(); }
            public void onNothingSelected(AdapterView<?> v) { }
        };
        region.setOnItemSelectedListener(listener);
        equipment.setOnItemSelectedListener(listener);
        query.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence t,int start,int count,int after) { }
            public void onTextChanged(CharSequence t,int start,int before,int count) { search.run(); }
            public void afterTextChanged(Editable t) { }
        });
        search.run();
        ui.show();
    }
}
