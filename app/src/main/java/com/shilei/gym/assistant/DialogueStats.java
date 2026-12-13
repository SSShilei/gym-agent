package com.shilei.gym.assistant;

import com.shilei.gym.data.RunMetrics;
import com.shilei.gym.data.State;
import java.util.*;

final class DialogueStats {
    private long attempts,completed,requests,known,missing,hit,miss,input,output,elapsed,first,samples,compressions,before,after;
    void add(RunMetrics r) {
        attempts++;
        if(r.outcome==RunMetrics.Outcome.COMPLETED)completed++;
        requests+=r.requests;
        known+=r.cacheSamples;
        missing+=r.unknownUsage;
        if(r.cacheSamples>0){hit+=r.hit;miss+=r.miss;}
        input+=r.input;
        output+=r.output;
        elapsed+=r.elapsedMillis;
        if(r.firstMillis>=0){first+=r.firstMillis;samples++;}
        if(r.compressed){compressions++;before+=r.before;after+=r.after;}
    }
    String summary() {
        if(attempts==0)return "暂无问答记录";
        String ratio=hit+miss==0?"不可用":String.format(Locale.ROOT,"%.1f%%",100d*hit/(hit+miss));
        return "完成 "+completed+"/"+attempts+" · 缓存命中 "+ratio+
                "\n缓存覆盖 "+known+"/"+requests+" 次请求 · 未知 "+(requests-known)+" 次"+
                "\n平均耗时 "+elapsed/attempts+" ms · 首字 "+(samples==0?"未知":first/samples+" ms")+
                "\n已知输入 "+(requests>missing?input:"未知")+" · 输出 "+(requests>missing?output:"未知")+" · 用量未知 "+missing+" 次"+
                (completed==0?"":String.format(Locale.ROOT,"\n每次完成均摊已知用量（含失败）\n输入 %s · 输出 %s · 未命中 %s · 请求 %.2f 次",
                    mean(input,requests-missing),mean(output,requests-missing),mean(miss,known),(double)requests/completed))+
                (compressions==0?"":"\n压缩 "+compressions+" 次 · 平均估算 "+before/compressions+" → "+after/compressions+" token");
    }
    private String mean(long value,long coverage) {
        return coverage==0?"未知":String.format(Locale.ROOT,"%.1f",(double)value/completed);
    }
    static String describe(State s) {
        var total=new DialogueStats();
        Map<String,DialogueStats> groups=new LinkedHashMap<>();
        for(var row:s.local) {
            if(!"metrics".equals(row.kind) || row.expiresAt<=System.currentTimeMillis())continue;
            RunMetrics r;
            try { r=CoachTask.JSON.fromJson(row.payload,RunMetrics.class); }
            catch(RuntimeException invalid){continue;}
            if(r==null || r.operation!=RunMetrics.Operation.DIALOGUE)continue;
            total.add(r);
            String key=r.compressed?"压缩首轮":r.round<=1?"首问":r.round<=4?"第 2–4 轮":r.round<=10?"第 5–10 轮":"第 11 轮起";
            groups.computeIfAbsent(key,k->new DialogueStats()).add(r);
        }
        StringBuilder out=new StringBuilder("近 14 天 · 本机保留的自由问答样本\n"+total.summary());
        groups.forEach((key,value)->out.append("\n\n").append(key).append("\n").append(value.summary()));
        return out.toString();
    }
}
