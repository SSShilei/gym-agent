package com.shilei.gym.ui;

import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import com.google.gson.Gson;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import com.shilei.gym.training.Equipment;
import com.shilei.gym.training.Training;
import java.util.*;
import java.util.stream.Collectors;
import com.shilei.gym.training.MassUnit.Mark;

final class EquipmentUi {
    private EquipmentUi() {}

    private static String plate(Venue v,int grams) {
        return new Mark(grams,v.plateMilliLb==null?null:v.plateMilliLb.get(grams)).display();
    }
    private static String bar(Venue v) { return new Mark(v.barGrams,v.barMilliLb).display(); }

    static void places(TrainingPage page) {
        Editor ui=new Editor(page,"场地与杠片");
        page.label(ui.box,"切换后，器械、重量步进与热身设置按场地保存。",15,false);
        State seen=page.data;
        for (Venue venue:seen.venues) {
            page.label(ui.box,venue.name+(venue.active?"  ·  使用中":""),18,true);
            page.label(ui.box,"空杆 "+bar(venue)+" · "+venue.plates.size()+" 种杠片",15,false);
            var row=page.line(ui.box);
            page.button(row,"编辑",false,() -> { ui.sheet.dismiss(); edit(page,venue); });
            if(!venue.active) page.button(row,"切换",true,() -> {
                List<String> conflicts=Equipment.conflicts(seen,venue.id);
                String message=conflicts.isEmpty()?"现有计划都可执行。":"切换后请逐项替换或移除以下动作\n"+String.join("\n",conflicts);
                page.confirm("切换到"+venue.name+"？",message,"切换",() ->
                        page.gym.write(seen,s -> Equipment.activate(s,venue.id),saved -> ui.sheet.dismiss()));
            });
        }
        page.button(ui.box,"新增场地",true,() -> { ui.sheet.dismiss(); edit(page,null); });
        ui.show();
    }

    private static void edit(TrainingPage page,Venue initial) {
        State seen=page.data;
        Venue draft=initial==null?new Venue():new Gson().fromJson(new Gson().toJson(initial),Venue.class);
        if (initial==null) draft.profile=Training.profile(seen);
        Editor ui=new Editor(page,"场地设置");
        EditText name=ui.field("场地名称",draft.name,InputType.TYPE_CLASS_TEXT);
        var unit=Units.training();
        var bar=ui.field("空杆重量",bar(draft),InputType.TYPE_CLASS_TEXT);
        var plateInput=ui.field("规格 × 总片数",draft.plates.entrySet().stream()
                .map(e -> plate(draft,e.getKey())+"×"+e.getValue()).collect(Collectors.joining(", ")),InputType.TYPE_CLASS_TEXT);
        page.label(ui.box,"按铭牌输入，例如 45 lb×2，5 kg×4。未写单位按 "+unit+"。仅成对使用。",14,false);
        page.label(ui.box,"可用器械",17,true);
        for (Gear gear:draft.profile.gear) ui.check(gear.name,gear.enabled)
                .setOnCheckedChangeListener((v,on) -> gear.enabled=on);
        ui.save("保存场地",() -> {
            draft.name=Editor.value(name);
            var rod=unit.mark(Editor.value(bar));
            draft.barGrams=rod.grams();
            draft.barMilliLb=rod.milliLb();
            draft.plateMilliLb=null;
            draft.plates.clear();
            String inventory=Editor.value(plateInput).replace(" ","");
            if (!inventory.isEmpty()) for (String pair:inventory.split("[,，、]")) {
                String[] fields=pair.split("[xX×*]");
                if (fields.length!=2) throw new IllegalArgumentException("请按规格 × 总片数填写");
                try {
                    var mark=unit.mark(fields[0]);
                    if (draft.plates.put(mark.grams(),Integer.parseInt(fields[1]))!=null)
                        throw new IllegalArgumentException("规格重复");
                    if (mark.milliLb()!=null) {
                        if (draft.plateMilliLb==null) draft.plateMilliLb=new LinkedHashMap<>();
                        draft.plateMilliLb.put(mark.grams(),mark.milliLb());
                    }
                } catch (NumberFormatException invalid) { throw new IllegalArgumentException("片数应为整数"); }
            }
            page.gym.write(seen,s -> Equipment.save(s,draft),saved -> { if (page.page!=null) places(page); });
        });
    }

    static void plates(TrainingPage page,LinearLayout box,EditText input) {
        Venue venue=page.data.venues.stream().filter(v -> v.active).findFirst().orElse(null);
        page.button(box,"杠铃配片",false,() -> {
            if (venue==null) { page.toast("请先在设置中添加场地、配置杠片并切换"); return; }
            var unit=Units.unit(input);
            int target=unit.parse(Editor.value(input));
            var result=Equipment.plates(venue,target);
            Editor ui=new Editor(page,unit.preciseLabel(target)+" · 杠铃配片");
            page.label(ui.box,venue.name+"  ·  空杆 "+bar(venue),15,false);
            if (result.exact()) {
                page.label(ui.box,result.eachSide().isEmpty()?"只用空杆":"每侧安装",18,true);
                result.eachSide().forEach((g,n) -> page.label(ui.box,plate(venue,g)+" × "+n+" 片",16,false));
            } else {
                page.label(ui.box,"当前库存不能精确配重。选择临近重量只会更新输入框。",15,false);
                for (Integer grams:new Integer[]{result.lower(),result.upper()}) if (grams!=null)
                    page.button(ui.box,unit.preciseLabel(grams),false,() -> { input.setText(unit.format(grams)); ui.sheet.dismiss(); });
            }
            ui.show();
        });
    }
}
