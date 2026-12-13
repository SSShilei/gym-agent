package com.shilei.gym.assistant;

import com.shilei.gym.data.State;
import com.shilei.gym.training.Training;
import static com.shilei.gym.data.Models.*;
import java.time.*;
import java.util.*;

/** A read-only local reference. Nothing from a workout enters a free chat request. */
record Discussion(String dataset,long version,long grant,LocalDate day,ZoneId zone,
                  String selected,Map<String,Long> revisions) {
    static Discussion review(State s,String id,long grant) {
        LocalDate today=LocalDate.now();
        Map<String,Long> ids=new LinkedHashMap<>();
        for(Session w:Training.history(s)) {
            if(!CoachTask.effective(w)) continue;
            if(id==null ? w.day.compareTo(today.minusDays(27).toString())>=0 && w.day.compareTo(today.toString())<=0
                    : id.equals(w.id)) ids.put(w.id,w.revision);
        }
        return new Discussion(s.dataset,s.version,grant,today,ZoneId.systemDefault(),id,ids);
    }

    static boolean follow(String q) {
        return q.replaceAll("\\s","").matches("(那|那么|所以|我|那我)?(下次|下一次|接下来|为什么|怎么调整|如何调整|再说说|这个动作|第[一二三四五六七八九十0-9]+[项个]|上次.*做了多少|加重吗|需要加重吗).*");
    }

    String answer(State s,long permission,String q) {
        if(!follow(q)) return null;
        if(!dataset.equals(s.dataset) || version!=s.version || grant!=permission ||
                !day.equals(LocalDate.now()) || !zone.equals(ZoneId.systemDefault()) ||
                revisions.isEmpty() || !equals(review(s,selected,permission)))
            return "复盘范围或记录已变化，请重新选择训练。";
        StringBuilder out=new StringBuilder("仅本机 · "+revisions.size()+" 场有效训练");
        int total=0,below=0;
        for(Session w:Training.history(s)) if(revisions.containsKey(w.id)) {
            int index=0;
            for(Entry e:w.entries) {
                index++;
                int done=com.shilei.gym.stats.TrainingStats.groups(e,false);
                total+=done;
                Set<String> missed=new HashSet<>();
                SetRow last=null;
                for(SetRow r:e.sets) if(!r.warmup && r.status==Status.DONE && r.actualCount!=null && r.actualCount>0) {
                    last=r;
                    if(r.count!=null && r.actualCount<r.count && (r.dropId==null || missed.add(r.dropId)))below++;
                }
                if(last==null || selected==null)continue;
                out.append("\n").append(w.day).append(" · 第").append(index).append("项 ").append(e.name)
                        .append(" · ").append(done).append(" 组，末组 ").append(last.actualCount)
                        .append(e.timed?" 秒":" 次");
                if(e.load==Load.BODY)out.append(" · 自重");
                else if(last.actualGrams!=null) out.append(" · ").append(switch(e.load){
                    case EACH -> "单手";
                    case ASSISTED -> "助力";
                    case EXTRA -> "额外";
                    default -> "总重";
                }).append(java.math.BigDecimal.valueOf(last.actualGrams,3)
                        .stripTrailingZeros().toPlainString()).append(" kg");
            }
        }
        return out+"\n"+total+" 个工作组中，"+below+" 组低于原定次数或时长。"+
                (below>0?"下次优先复核未达标组的目标和休息。":"下次先按原目标对比完成情况。")+
                "仅凭这些记录不能确定加重幅度。";
    }
}
