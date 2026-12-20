package com.shilei.gym.ui;

import android.text.InputType;
import android.widget.EditText;
import com.shilei.gym.R;
import com.shilei.gym.training.MassUnit;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.training.Training;
import java.util.*;
import java.util.stream.Collectors;
import static com.shilei.gym.ui.Editor.*;

public final class SettingsFragment extends TrainingPage {
    @Override protected void render() {
        title("设置",true);
        var preferences=requireContext().getSharedPreferences("appearance",0);
        card(box -> {
            label(box,"外观",19,true);
            var modes=line(box);
            int selected=preferences.getInt("mode",-1);
            for (int mode:new int[]{-1,1,2}) {
                button(modes,mode==-1?"跟随系统":mode==1?"浅色":"深色",mode==selected,() -> {
                    preferences.edit().putInt("mode",mode).apply();
                    ((androidx.appcompat.app.AppCompatActivity) requireActivity()).getDelegate().setLocalNightMode(mode);
                    redraw();
                });
            }
        });
        card(box -> {
            label(box,"训练与提醒",19,true);
            var check=new com.google.android.material.checkbox.MaterialCheckBox(requireContext());
            check.setText("每天首次开练前提醒称重");
            check.setChecked(preferences.getBoolean("weigh",false));
            check.setOnCheckedChangeListener((view,on) -> preferences.edit().putBoolean("weigh",on).apply());
            box.addView(check);
            button(box,"热身比例与时长估算",false,() -> warmup(Training.profile(data)));
            button(box,"休息提醒",false,() -> com.shilei.gym.reminder.Reminders.settings(this));
        });
        card(box -> {
            label(box,"计量单位",19,true);
            unitRow(box,false);
            unitRow(box,true);
            button(box,"重量换算 · kg ⇄ lb",false,() -> Units.calculator(this));
        });
        Profile profile = Training.profile(data);
        card(box -> {
            label(box,"场地与器械",19,true);
            label(box,"已启用 " + profile.gear.stream().filter(g -> g.enabled).count()
                    + " 种器械    ·    " + profile.warmupPercent.size() + " 档自动热身",14,false);
            button(box,"场地与杠片",false,() -> EquipmentUi.places(this));
            button(box,"器械与可用重量",false,() -> equipment(profile));
        });
        card(box -> {
            label(box,"动作库",19,true);
            label(box,"内置与自建共 " + Training.exercises(data).size() + " 个动作",14,false);
            button(box,"浏览可用动作",false,() -> picker(this,"动作库",e -> description(e,false),null));
            button(box,"新建动作",true,() -> exercise(null,profile));
            for (Exercise e : data.exercises)
                button(box,e.name + (e.enabled ? "  ·  自建" : "  ·  已停用"),false,() -> description(e,true));
        });
        card(box -> {
            label(box,"云端与隐私",19,true);
            button(box,"云端功能与教练偏好",false,() -> go(R.id.cloud,null,null));
            label(box,"排课、复盘和餐照识别分别确认发送。查看图表不会联网。",14,false);
        });
        card(box -> {
            label(box,"本地数据",19,true);
            button(box,"备份与恢复",false,() -> go(R.id.backup,null,null));
            label(box,"训练、测量和手动记餐均可离线使用。请定期导出本地记录。",14,false);
        });
    }
    private void unitRow(android.widget.LinearLayout box, boolean body) {
        label(box,body ? "体重" : "训练重量",15,false);
        var row=line(box);
        if (body) button(row,"跟随训练",Units.follows(),() -> { Units.set(requireContext(),true,null); redraw(); });
        for (var unit : MassUnit.values()) {
            boolean selected = body ? !Units.follows() && Units.body()==unit : Units.training()==unit;
            var option=button(row,unit==MassUnit.KG?"公斤 kg":"磅 lb",selected,() -> {
                Units.set(requireContext(),body,unit);
                redraw();
            });
            option.setSelected(selected);
            option.setContentDescription((body?"体重":"训练重量")+" "+unit);
        }
    }
    private void equipment(Profile p) {
        Map<String,Runnable> entries = new LinkedHashMap<>();
        for (Gear gear : p.gear) {
            String status = !gear.enabled ? "已停用" : !gear.levels.isEmpty() ? gear.levels.size() + " 档" :
                    gear.stepGrams == 0 ? "无步进" : Units.training().label(gear.minGrams) + " 起";
            entries.put(gear.name + "    ·    " + status, () -> gear(p,gear));
        }
        entries.put("＋ 新建器械",() -> gear(p,null));
        optionsSheet("器械与可用重量",entries);
    }
    private void gear(Profile p, Gear item) {
        Profile edit = Training.profile(data);
        Gear g = item == null ? new Gear() : edit.gear.get(p.gear.indexOf(item));
        if (item == null) edit.gear.add(g);
        Editor ui = new Editor(this,item == null ? "新建器械" : item.name);
        EditText name = item == null ? ui.field("器械名称","",InputType.TYPE_CLASS_TEXT) : null;
        var enabled = ui.check("可用于排课和热身",g.enabled);
        var unit=Units.training();
        var min = ui.field("最小负荷",new MassUnit.Mark(g.minGrams,g.minMilliLb).display(),InputType.TYPE_CLASS_TEXT);
        var step = ui.field("步进",new MassUnit.Mark(g.stepGrams,g.stepMilliLb).display(),InputType.TYPE_CLASS_TEXT);
        var levels = ui.field("固定档位",g.levels.stream().map(n -> new MassUnit.Mark(n,
                g.levelMilliLb==null?null:g.levelMilliLb.get(n)).display()).collect(Collectors.joining(", ")),InputType.TYPE_CLASS_TEXT);
        label(ui.box,"可填 0.5 kg、2.5 lb。未写单位按 "+unit+"。固定档位用逗号分隔，优先于步进。",14,false);
        ui.save("保存器械",() -> {
            if (name != null) g.name = value(name);
            g.enabled = enabled.isChecked();
            var minimum=unit.mark(value(min));
            var stride=unit.mark(value(step));
            g.minGrams=minimum.grams();
            g.minMilliLb=minimum.milliLb();
            g.stepGrams=stride.grams();
            g.stepMilliLb=stride.milliLb();
            g.levels.clear();
            g.levelMilliLb=null;
            if (!value(levels).isEmpty()) for (String token : value(levels).replaceAll("(?i)\\s+(?=kg|lbs?|公斤|千克|磅)","").split("[,，、\\s]+")) {
                var mark=unit.mark(token);
                if (g.levels.contains(mark.grams())) throw new IllegalArgumentException("档位重复，请核对");
                g.levels.add(mark.grams());
                if (mark.milliLb()!=null) {
                    if (g.levelMilliLb==null) g.levelMilliLb=new LinkedHashMap<>();
                    g.levelMilliLb.put(mark.grams(),mark.milliLb());
                }
            }
            gym.write(data,s -> Training.saveProfile(s,edit));
        });
    }
    private void warmup(Profile p) {
        Editor ui = new Editor(this,"热身与时长");
        label(ui.box,"按第一组工作重量计算，向下匹配可用档位。比例留空则不自动生成。",14,false);
        var values = ui.field("比例 %（逗号分隔）",p.warmupPercent.stream().map(String::valueOf)
                .collect(Collectors.joining(", ")), InputType.TYPE_CLASS_TEXT);
        var rep = ui.count("每次动作耗时（秒）",p.secondsPerRep,1,60);
        var change = ui.count("更换器械（秒）",p.switchSeconds,0,3600);
        ui.save("保存设置", () -> {
            Profile edit = Training.profile(data);
            edit.secondsPerRep = number(rep,1,60);
            edit.switchSeconds = number(change,0,3600);
            edit.warmupPercent.clear();
            try {
                if (!value(values).isEmpty()) for (String pct : value(values).split("[,，、\\s]+"))
                    edit.warmupPercent.add(Integer.valueOf(pct));
            } catch (NumberFormatException invalid) { throw new IllegalArgumentException("请输入 1 到 99 的整数比例"); }
            gym.write(data, s -> Training.saveProfile(s, edit));
        });
    }
    private void description(Exercise e, boolean custom) {
        Editor ui = new Editor(this,e.name);
        label(ui.box,e.muscle + "    ·    " + e.equipment + "    ·    " + load(e.load) + (e.timed ? "计时" : "计次"),15,false);
        demonstration(ui.box,e.id,true);
        label(ui.box,e.instructions,16,false);
        if (custom) button(ui.box,"编辑动作",false,() -> {
            ui.sheet.dismiss();
            exercise(e,Training.profile(data));
        });
        ui.show();
    }
    private void exercise(Exercise initial, Profile profile) {
        boolean fresh = initial == null;
        Editor ui = new Editor(this,fresh ? "新建动作" : "编辑动作");
        var name = ui.field("动作名称",fresh ? "" : initial.name,InputType.TYPE_CLASS_TEXT);
        var aliases = ui.field("别名",fresh ? "" : initial.aliases,InputType.TYPE_CLASS_TEXT);
        var muscle = ui.field("主要部位",fresh ? "" : initial.muscle,InputType.TYPE_CLASS_TEXT);
        var instructions = ui.field("动作说明",fresh ? "" : initial.instructions,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        List<String> gears = profile.gear.stream().map(g -> g.name).collect(Collectors.toList());
        label(ui.box,"器械与负荷口径",15,true);
        var equipment = ui.choice(ui.box,gears);
        var load = ui.choice(ui.box,Arrays.stream(Load.values()).map(TrainingPage::load).collect(Collectors.toList()));
        var timed = ui.check("按秒计时",!fresh && initial.timed);
        var enabled = ui.check("启用动作",fresh || initial.enabled);
        if (!fresh) {
            equipment.setSelection(gears.indexOf(initial.equipment));
            load.setSelection(initial.load.ordinal());
            equipment.setEnabled(false);
            load.setEnabled(false);
            timed.setEnabled(false);
            label(ui.box,"器械或计量不同，请另建动作，保留历史口径。",14,false);
        }
        ui.save("保存动作",() -> {
            Exercise e = new Exercise();
            if (!fresh) { e.id = initial.id; e.revision = initial.revision; }
            e.name = value(name);
            e.muscle = value(muscle);
            e.instructions = value(instructions);
            e.aliases = value(aliases);
            e.equipment = equipment.getSelectedItem().toString();
            e.load = Load.values()[load.getSelectedItemPosition()];
            e.enabled = enabled.isChecked();
            e.timed = timed.isChecked();
            gym.write(data, s -> Training.saveExercise(s,e));
        });
    }
}
