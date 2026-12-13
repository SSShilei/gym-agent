package com.shilei.gym.assistant;

import com.shilei.gym.data.Models.Entry;
import com.shilei.gym.data.Models.Plan;
import java.util.regex.Pattern;

import static com.shilei.gym.assistant.WeekPlanner.check;

/** Local, single-field proposals only. The editor still validates and confirms the change. */
record DraftInstruction(String entryId, Integer sets, Integer count, Integer rest) {
    private static final Pattern VALUE = Pattern.compile(
            "(.+?)(?:改成|改为|调到|调整为|设为|设置为)([0-9]{1,5})(组|次|秒)");
    private static final Pattern INDEX = Pattern.compile("第([1-9][0-9]{0,2}|[一二三四五六七八九十])(?:项|个)(?:动作)?");

    static DraftInstruction parse(Plan plan, String request) {
        var match=VALUE.matcher(request);
        if(!match.matches()) return null;
        check(plan!=null && !plan.entries.isEmpty(),"当天没有动作，请先添加动作");
        String key=match.group(1), unit=match.group(3);
        int value=Integer.parseInt(match.group(2));
        if(unit.equals("秒")) {
            if(!key.endsWith("休息")) return null; // A timed exercise is not a rest.
            key=key.substring(0,key.length()-2);
            check(value<=3600,"休息应为 0 至 3600 秒");
            if(key.isEmpty() || key.equals("统一") || key.equals("组间"))
                return new DraftInstruction(null,null,null,value);
        }
        var position=INDEX.matcher(key);
        Entry entry=null;
        if(position.matches()) {
            int index="一二三四五六七八九十".indexOf(position.group(1));
            if(index<0)index=Integer.parseInt(position.group(1))-1;
            check(index<plan.entries.size(),"当天没有这一项，请核对动作序号");
            entry=plan.entries.get(index);
        } else {
            for(Entry item:plan.entries) {
                if(item.name==null || !key.equals(item.name.replaceAll("\\s+","")))continue;
                check(entry==null,"有同名动作，请按顺序指定，例如「周一第2项改成4组」");
                entry=item;
            }
            check(entry!=null,"找不到对应动作，请核对全名或使用「第1项」指定动作");
        }
        if(unit.equals("秒"))return new DraftInstruction(entry.id,null,null,value);
        if(unit.equals("组")) {
            check(value>=1 && value<=100,"工作组数应为 1 至 100");
            return new DraftInstruction(entry.id,value,null,null);
        }
        check(!entry.timed,"计时动作不能填写次数，请在动作明细调整秒数");
        check(value>=1 && value<=3600,"次数应为 1 至 3600");
        return new DraftInstruction(entry.id,null,value,null);
    }
}
