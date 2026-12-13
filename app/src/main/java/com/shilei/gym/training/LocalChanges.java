package com.shilei.gym.training;

import com.google.gson.Gson;
import com.shilei.gym.data.State;
import com.shilei.gym.data.Models.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static com.shilei.gym.training.Training.*;

/** Local, closed-set changes. No text from a coach or a chart is executable. */
public final class LocalChanges {
    private LocalChanges() {}
    public static final String KIND = "targetDecision";
    private static final Gson JSON = new Gson();

    public record Change(String entryId, String title, String detail, String reason,
                         String sessionId, long sourceRevision) {}
    public record Preview(String dataset, long version, String today, String zone, String day,
                          String planId, long revision, int minutes, int before, int after,
                          List<Change> changes, List<String> unchanged) {}
    public record Receipt(String day, long time, boolean declined, List<String> decisions,
                          Map<String,Long> sources) {}

    private static void require(boolean condition, String reason) {
        if (!condition) throw new IllegalArgumentException(reason);
    }
    private static String value(Entry e, SetRow r) {
        String unit = switch (e.load) {
            case EACH -> "每手 ";
            case ASSISTED -> "辅助 ";
            case EXTRA -> "额外 ";
            default -> "";
        };
        String kg = e.load == Load.BODY ? "" : unit + (r.grams == null ? "未设重量" :
                BigDecimal.valueOf(r.grams,3).stripTrailingZeros().toPlainString() + " kg") + " × ";
        return kg + r.count + (e.timed ? " 秒" : " 次");
    }

    private static String diff(Entry entry, Entry proposal) {
        List<String> lines = new ArrayList<>();
        int number = 0;
        for (SetRow row : entry.sets) if (!row.warmup) {
            number++;
            SetRow target = State.require(proposal.sets, row.id);
            String before = value(entry,row), after = value(entry,target);
            if (!before.equals(after)) lines.add("第 " + number + " 组  " + before + " → " + after);
        }
        String oldWarmup = warmups(entry), newWarmup = warmups(proposal);
        if (!oldWarmup.equals(newWarmup)) lines.add("自动热身  "+oldWarmup+" → "+newWarmup);
        return String.join("\n",lines);
    }

    private static String warmups(Entry entry) {
        List<String> values = new ArrayList<>();
        for (SetRow r : entry.sets) if (r.warmup && r.automatic && !r.edited) values.add(value(entry,r));
        return values.isEmpty() ? "无" : String.join("、",values);
    }

    public static int limit(State state, String day, int minutes) {
        boolean weekday = LocalDate.parse(day).getDayOfWeek().getValue() <= 5;
        for (Preference p : state.preferences) {
            if (p.enabled && "minutes".equals(p.key) && day.compareTo(p.fromDay) >= 0
                    && (p.untilDay == null || day.compareTo(p.untilDay) <= 0)
                    && ("all".equals(p.scope) || (weekday ? "weekdays" : "weekends").equals(p.scope)))
                minutes = Math.min(minutes,Integer.parseInt(p.value));
        }
        return minutes;
    }

    /** A positive limit trims only ordinary tail rows. Each exercise retains its first work set. */
    private static int trim(State state, Plan copy, int minutes, List<Change> changes) {
        int seconds = estimateSeconds(state,copy);
        for (int i=copy.entries.size()-1; i>=0 && seconds>minutes*60; i--) {
            Entry e = copy.entries.get(i);
            if (e.supersetId != null || e.sets.stream().anyMatch(r -> r.dropId != null)) continue;
            int before = (int)e.sets.stream().filter(r -> !r.warmup).count(), left = before;
            for (int j=e.sets.size()-1; j>=0 && left>1 && seconds>minutes*60; j--) {
                if (e.sets.get(j).warmup) continue;
                e.sets.remove(j);
                left--;
                seconds = estimateSeconds(state,copy);
            }
            if (left < before) changes.add(new Change(e.id, (i+1)+" · "+e.name,
                    before+" 组 → "+left+" 组","从末尾减少普通工作组，保留热身",null,0));
        }
        require(seconds <= minutes*60, "保留热身、组合和每个动作首组后仍超时，请手动调整");
        return seconds;
    }

    public static Preview preview(State s, String day, int requested, Clock clock) {
        String today = LocalDate.now(clock).toString();
        require(day != null && day.compareTo(today) >= 0 && !Planning.locked(s,day), "过去或已开练的日期不能自动调整");
        require(requested >= 0 && requested <= 300, "请输入 1 至 300 分钟");
        require(requested == 0 || day.equals(today), "日期已变化，请重新选择今天");
        require(s.plan(day) != null, "这天还没有计划，请先安排训练");
        Plan copy = editPlan(s,day);
        Venue venue = Equipment.current(s);
        require(copy.venueId == null || venue != null && copy.venueId.equals(venue.id), "请切换到计划指定的场地");
        int before = estimateSeconds(s,copy), after = before;
        List<Change> changes = new ArrayList<>();
        List<String> unchanged = new ArrayList<>();
        if (requested > 0) {
            requested = limit(s,day,requested);
            after = trim(s,copy,requested,changes);
        } else {
            int index = 0;
            for (Entry entry : copy.entries) {
                String title = (++index)+" · "+entry.name;
                Progression.Suggestion candidate = Progression.preview(s,entry);
                if (!candidate.changed()) {
                    unchanged.add(title+" · "+candidate.reason());
                    continue;
                }
                Session evidence = State.require(s.sessions,candidate.sessionId());
                changes.add(new Change(entry.id,title,diff(entry,candidate.entry()),candidate.reason(),
                        evidence.id,evidence.revision));
            }
        }
        return new Preview(s.dataset,s.version,today,clock.getZone().getId(),day,copy.id,copy.revision,
                requested,before,after,Collections.unmodifiableList(changes),Collections.unmodifiableList(unchanged));
    }

    /** Recompute inside the business transaction. A UI selection contains only entry IDs. */
    public static void decide(State s, Preview seen, Set<String> selected, boolean decline, String commitId, Clock clock) {
        require(s.dataset.equals(seen.dataset) && seen.version == s.version, "相关记录已变更，请重新核对");
        Preview current = preview(s,seen.day,seen.minutes,clock);
        require(current.equals(seen), "日期、计划或实绩已变更，请重新核对");
        require(!current.changes.isEmpty() && (decline ? selected.isEmpty() : !selected.isEmpty()),"请选择要应用的建议");
        Set<String> allowed = new HashSet<>();
        for (Change change : seen.changes) allowed.add(change.entryId);
        require(allowed.containsAll(selected), "候选已失效");
        require(decline || seen.minutes == 0 || allowed.equals(selected), "时长调整须整份核对");
        Plan copy = editPlan(s,seen.day);
        List<String> lines = new ArrayList<>();
        Map<String,Long> sources = new LinkedHashMap<>();
        for (Change c : seen.changes) {
            boolean take = selected.contains(c.entryId);
            if (c.sessionId != null) sources.put(c.sessionId,c.sourceRevision);
            lines.add(c.title+" · "+(decline ? "已拒绝" : take ? "已采纳" : "未采用")+"\n"+c.detail);
            if (take && seen.minutes == 0) {
                Entry original = State.require(copy.entries,c.entryId);
                Entry next = Progression.preview(s,original).entry();
                copy.entries.set(copy.entries.indexOf(original),next);
            }
        }
        if (!decline) {
            if (seen.minutes > 0) trim(s,copy,seen.minutes,new ArrayList<>());
            require(estimateSeconds(s,copy) <= limit(s,seen.day,Integer.MAX_VALUE / 60)*60,
                    "已超过当天时长上限，请返回修改");
            applyPlan(s,copy);
        }
        Local marker = new Local();
        marker.id = commitId;
        marker.kind = KIND;
        marker.day = seen.day;
        marker.payload = JSON.toJson(new Receipt(seen.day,clock.millis(),decline,lines,sources));
        s.local.add(marker);
    }

    public static Receipt receipt(State state, Local marker) {
        Receipt result = JSON.fromJson(marker.payload,Receipt.class);
        for (Map.Entry<String,Long> source : result.sources.entrySet()) {
            if (state.sessions.stream().noneMatch(w -> w.id.equals(source.getKey())
                    && w.phase == Phase.COMPLETED && w.revision == source.getValue())) return null;
        }
        return result;
    }
}
