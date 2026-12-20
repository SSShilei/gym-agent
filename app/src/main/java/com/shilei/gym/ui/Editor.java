package com.shilei.gym.ui;

import android.text.InputType;
import android.view.*;
import android.widget.*;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.shilei.gym.R;
import com.shilei.gym.training.MassUnit;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.training.Training;
import java.math.BigDecimal;
import java.util.*;
import java.util.function.Consumer;

/** Scrolling sheets never mutate a published State. Editors hand validated values to the page. */
final class Editor {
    private final TrainingPage page;
    final BottomSheetDialog sheet;
    final LinearLayout box;
    final LinearLayout footer;
    Editor(TrainingPage page,PlanSheet panel) {
        this.page=page;
        sheet=panel.sheet;
        box=panel.box;
        footer=panel.footer;
    }
    Editor(TrainingPage page,String title) { this(page,new PlanSheet(page,title)); }
    void show() { sheet.show(); }

    EditText field(String label,String value,int type) {
        var context=box.getContext();
        var caption=page.label(box,label,13,false);
        caption.setPadding(0,page.dp(8),0,page.dp(5));
        EditText input=new androidx.appcompat.widget.AppCompatEditText(context);
        input.setId(View.generateViewId());
        caption.setLabelFor(input.getId());
        input.setSaveEnabled(false);
        input.setInputType(type);
        input.setSelectAllOnFocus(true);
        input.setText(value);
        input.setTextSize(16);
        input.setTextColor(context.getColor(R.color.ink));
        input.setBackground(ViewStyles.round(context,13,context.getColor(R.color.fog)));
        input.setMinHeight(page.dp(48));
        input.setPadding(page.dp(12),page.dp(8),page.dp(12),page.dp(8));
        box.addView(input,-1,-2);
        return input;
    }

    EditText count(String label,int n,int min,int max) {
        return SheetCounter.number(page,box,label,n,min,max,1);
    }

    EditText bodyWeight(MassUnit initial,Integer previous) {
        var counter=new SheetCounter(page,box,"体重 "+initial,null,initial,(input,direction) -> {
            var unit=Units.unit(input);
            BigDecimal current=value(input).isEmpty()?null:unit.decimal(value(input));
            if (current==null && previous!=null) current=unit.number(previous);
            if (current==null) throw new IllegalArgumentException("请先填写体重");
            var next=current.add(BigDecimal.valueOf(direction,1));
            if (next.signum()>0) input.setText(next.stripTrailingZeros().toPlainString());
        });
        Units.toggle(counter.input,counter.title,initial,"体重");
        return counter.input;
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
        Runnable commit=() -> {
            apply.run();
            sheet.dismiss();
        };
        PlanSheet.primary(page,footer,label,commit);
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
        return input == null || value(input).isEmpty() ? null : Units.unit(input).parse(value(input));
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
        searchBar.setBackground(ViewStyles.round(context,14,context.getColor(R.color.fog)));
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
        panel.scroll.setBackgroundColor(context.getColor(R.color.fog));
        if (quick!=null) {
            page.label(ui.box,"点动作设置目标，快捷添加默认 3 组 × 10 次或 30 秒。",13,false)
                    .setPadding(0,page.dp(6),0,page.dp(10));
        }
        LinearLayout items = new LinearLayout(ui.box.getContext());
        items.setOrientation(LinearLayout.VERTICAL);
        ui.box.addView(items, -1, -2);
        // Both spinners fire once at layout. Avoid rebuilding the full card list for the same filter.
        var last=new Object() { String text; int region,gear; };
        Runnable search = () -> {
            if (page.data == null) return;
            clear.setVisibility(query.length()==0 ? View.GONE : View.VISIBLE);
            if (value(query).equals(last.text) && last.region==region.getSelectedItemPosition()
                    && last.gear==equipment.getSelectedItemPosition()) return;
            last.text=value(query);
            last.region=region.getSelectedItemPosition();
            last.gear=equipment.getSelectedItemPosition();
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
                var line=ExerciseRow.panel(page,items,R.color.card_surface);
                var name=ExerciseRow.label(page,line,e.id,e.name,e.equipment+" · "+e.muscle);
                ExerciseRow.click(page,line,name,quick==null,() -> {
                    ui.sheet.dismiss();
                    choose.accept(e);
                });
                if (quick!=null) {
                    var add=PlanSheet.chip(page,line,"＋ 添加",R.color.v22_chip,0,() -> quick.accept(e));
                    add.setContentDescription("快捷添加"+e.name);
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
        TextChanges.after(query,value -> search.run());
        search.run();
        ui.show();
    }
}
