package com.shilei.gym.assistant;

import static com.shilei.gym.assistant.WeekPlanner.check;
import static com.shilei.gym.assistant.WeekFollowUp.Kind.*;
import static com.shilei.gym.data.Models.*;
import com.shilei.gym.assistant.WeekPlanner.Draft;
import com.shilei.gym.data.State;
import com.shilei.gym.training.PlanFill;
import java.util.*;
import java.util.regex.Pattern;

/** Only complete, local instructions produce proposals. No generated prose is interpreted as a command. */
final class WeekFollowUp {
    enum Kind { OTHER, DAY, SWAP, TIME, REPLACE, PICK, INPUT, REPEAT, WHY, PREVIOUS, LESS, CLOSE }
    record Request(Kind kind, int day, int number, String key, String filter) {}
    private static final String DIGITS = "零一二三四五六七八九十";
    private static final String ORDINAL = "([一二三四五六七八九十]|[1-9][0-9]{0,2})";
    private static final Pattern DATE = Pattern.compile("^(?:周|星期)([一二三四五六日天])的?");
    private static final Pattern DURATION = Pattern.compile("(?:那)?(?:我)?(?:只有?|最多|改成|改为|缩短到)?([0-9]{1,3})分钟(?:呢|吧)?");
    private static final Pattern CHOICE = Pattern.compile("(?:就|选|就选)?第?" + ORDINAL + "(?:个|项|号)?(?:吧|好了)?");
    private static final Pattern SUBSTITUTE = Pattern.compile("(?:那)?(第"+ORDINAL+"(?:个动作|个|项动作|项)|这个动作|它|[\\p{IsHan}]{2,14})?换(?:成|为)?(一个|个|哑铃|杠铃|徒手|固定器械|绳索|壶铃|单杠|双杠)?(?:呢|吧)?");
    private static int ordinal(String value) {
        int n = DIGITS.indexOf(value);
        return n > 0 ? n : Integer.parseInt(value);
    }
    static Request parse(String input) {
        String raw = input.replaceAll("\\s+", "").replaceFirst("[。！!？?]$", "");
        if (raw.matches("(退出|结束|关闭)(当前|本次)?(讨论|对象|指代)")) return new Request(CLOSE,-1,0,"","");
        if (raw.matches("(?:请)?(?:帮我)?(?:把)?(?:周[一二三四五六日](?:(?:和|与)周[一二三四五六日](?:交换|对调)|(?:换到|移到)周[一二三四五六日])|(?:交换|对调)周[一二三四五六日][和与]周[一二三四五六日])"))
            return new Request(SWAP,-1,0,"","");
        String text = raw.replaceFirst("^(?:请)?(?:帮我)?(?:把)?", "");
        var date = DATE.matcher(text);
        int day = -1;
        if (date.find()) {
            day = Math.min(6, "一二三四五六日天".indexOf(date.group(1)));
            text = text.substring(date.end()).replaceFirst("^把", "");
        }
        if (text.matches("为什么(要)?((这么|这样)(排|安排|练)|放(在)?最后)|解释(一下)?(这份|这个|本周|下周)?(计划|草案|安排)|排课依据"))
            return new Request(WHY,day,0,text,"");
        if (day >= 0 && text.matches("|编辑|调整")) return new Request(DAY,day,0,"","");
        if (day >= 0 && text.matches("也一样|也这样|也这么改|同样调整|也照这个改")) return new Request(REPEAT,day,0,"","");
        if (text.matches("还是之前那个好|恢复上版|换回上一个")) return new Request(PREVIOUS,day,0,"","");
        if (text.matches("再少一点|再轻一点|少一组|减一组|重量|组数"))
            return new Request(LESS,day,0,text,"");
        var time = DURATION.matcher(text);
        if (time.matches()) return new Request(TIME,day,Integer.parseInt(time.group(1)),"","");
        var pick = CHOICE.matcher(text);
        if (day < 0 && pick.matches()) return new Request(PICK,day,ordinal(pick.group(1)),"","");
        var replace = SUBSTITUTE.matcher(text);
        if (!text.matches(".*(不要|别|是否|要不要|可不可以|应该|可以|为什么|怎么|如何|能否).*") && replace.matches()) {
            String key = Objects.toString(replace.group(1), "");
            if (key.matches("那|它|这个动作")) key = "";
            String gear = Objects.toString(replace.group(3), "");
            return new Request(REPLACE,day,replace.group(2) == null ? 0 : ordinal(replace.group(2)),
                    key, gear.matches("一个|个") ? "" : gear);
        }
        if (!text.matches(".*(不要|是否|要不要|可以|为什么|怎么|如何|能否).*")
                && text.matches("[\\p{IsHan}0-9]+(?:改成|改为|调到|调整为|设为|设置为)[0-9]{1,5}(组|次|秒)"))
            return new Request(INPUT,day,0,text,"");
        return new Request(OTHER,-1,0,"","");
    }

    record Choices(String draftId, long version, int day, String entryId, String filter, List<String> ids) {}

    static Choices choices(WeekPlanner p, Draft d, int day, Request request, String focusedId) {
        new WeekDraftEdit(p,d,day);
        Plan plan = d.plans[day];
        check(plan != null, "当天为休息日，请先添加动作");
        Entry old;
        if (request.number > 0) {
            check(request.number <= plan.entries.size(), "当天没有这一项，请核对动作序号");
            old = plan.entries.get(request.number-1);
        } else if (request.key.isEmpty() && focusedId != null) {
            old = State.require(plan.entries, focusedId);
        } else {
            List<Entry> matches = new ArrayList<>();
            for (Entry e : plan.entries)
                if (request.key.isEmpty() || request.key.equals(e.name.replaceAll("\\s+", ""))) matches.add(e);
            check(!matches.isEmpty(), "找不到这个动作，请核对名称");
            check(matches.size()==1, "想换当天第几个动作？");
            old = matches.get(0);
        }
        List<Exercise> library = p.choices(d,day);
        String muscle = State.require(library,old.exerciseId).muscle;
        List<String> ids = library.stream().filter(x -> x.enabled && x.timed == old.timed && !x.id.equals(old.exerciseId)
                        && (request.filter.isEmpty() || request.filter.equals(x.equipment)))
                .sorted(Comparator.comparing(x -> !x.muscle.equals(muscle))).limit(6).map(x -> x.id)
                .collect(java.util.stream.Collectors.toList());
        check(!ids.isEmpty(), "当前场地与限制下没有匹配动作，请换一种器械");
        return new Choices(d.id,d.preview,day,old.id,request.filter,List.copyOf(ids));
    }

    static Draft pick(WeekPlanner p, Draft d, Choices options, int number) {
        check(options.draftId.equals(d.id) && options.version == d.preview, "草案已变化，请重新选择候选");
        check(number > 0 && number <= options.ids.size(), "请按列表中的序号选择");
        Request request = new Request(REPLACE,options.day,0,"",options.filter);
        check(options.equals(choices(p,d,options.day,request,options.entryId)), "候选已变化，请重新选择");
        Draft next = new WeekDraftEdit(p,d,options.day).replace(options.entryId,options.ids.get(number-1));
        p.validate(next);
        return next;
    }

    static Draft time(WeekPlanner p, Draft d, int day, int minutes) {
        new WeekDraftEdit(p,d,day);
        check(d.plans[day] != null, "当天为休息日，请选择训练日");
        check(minutes > 0 && minutes <= 300, "请填写 1 至 300 分钟");
        Draft next = WeekPlanner.derive(d);
        next.minutes.put(day,Math.min(p.limits[day],minutes));
        int limit = p.limit(next,day)*60;
        if (p.seconds(next,day) > limit) {
            // Remove tail work sets in rounds, keeping the order, one work set and all special groups.
            // A binary search bounds full duration estimates even on a large plan.
            List<List<String>> rounds = new ArrayList<>();
            var entries = next.plans[day].entries;
            for (int i=entries.size()-1;i>=0;i--) {
                Entry e = entries.get(i);
                if (e.supersetId!=null || e.sets.stream().anyMatch(row -> row.dropId!=null)) continue;
                int count=PlanFill.groupCount(e), round=0;
                for (int j=e.sets.size()-1;j>=0 && round<count-1;j--) {
                    SetRow row=e.sets.get(j);
                    if (!PlanFill.ordinary(row)) break;
                    if (rounds.size()<=round)rounds.add(new ArrayList<>());
                    rounds.get(round++).add(row.id);
                }
            }
            List<String> ids = new ArrayList<>();
            rounds.forEach(ids::addAll);
            int lo=1, hi=ids.size();
            Draft best=null;
            while(lo<=hi) {
                int mid=(lo+hi)/2;
                Set<String> remove=new HashSet<>(ids.subList(0,mid));
                Draft test=WeekPlanner.derive(d);
                test.minutes.put(day,next.minutes.get(day));
                for(Entry e:test.plans[day].entries)e.sets.removeIf(row -> remove.contains(row.id));
                if(p.seconds(test,day)<=limit) {
                    best=test;
                    hi=mid-1;
                } else lo=mid+1;
            }
            check(best!=null,"保留每项至少一组仍超时，请调整时长或动作");
            next=best;
        }
        p.validate(next);
        return next;
    }

    static Draft repeat(WeekPlanner p, Draft before, Draft after, int from, int to) {
        check(from!=to && after.parentId!=null && after.parentId.equals(before.id)
                && before.consent==after.consent && before.answers==after.answers && !before.applied,
                "请先选择要复用的修改");
        new WeekDraftEdit(p,before,from);
        new WeekDraftEdit(p,after,from);
        WeekDraftEdit dest = new WeekDraftEdit(p,after,to);
        Plan first = before.plans[from], last = after.plans[from], target = after.plans[to];
        check(first!=null && last!=null && target!=null && first.entries.size()==last.entries.size(),
                "请先核对来源与目标动作");
        if (!Objects.equals(before.minutes.get(from),after.minutes.get(from)) && after.minutes.containsKey(from))
            return time(p,after,to,after.minutes.get(from));
        int changed = -1;
        for (int i=0;i<last.entries.size();i++) {
            Entry old=first.entries.get(i), now=last.entries.get(i);
            check(old.id.equals(now.id), "动作顺序已变化，请指定要调整的动作");
            if (CoachTask.JSON.toJsonTree(old).equals(CoachTask.JSON.toJsonTree(now))) continue;
            check(changed<0, "请指定要复用的动作");
            changed = i;
        }
        check(changed>=0 && target.entries.size()>changed, "请核对目标日的动作序号");
        Entry old=first.entries.get(changed), now=last.entries.get(changed), entry=target.entries.get(changed);
        check(entry.exerciseId.equals(old.exerciseId), "目标日对应动作不同，请指定要调整的动作");
        Draft next;
        if (!old.exerciseId.equals(now.exerciseId)) next = dest.replace(entry.id,now.exerciseId);
        else {
            var a = new WeekDraftEdit(p,before,from).new Action(old.id,null).original;
            var b = new WeekDraftEdit(p,after,from).new Action(now.id,null).original;
            var action = dest.new Action(entry.id,null);
            var t = action.original;
            next = action.update(new WeekDraftEdit.Target(a.sets()==b.sets()?t.sets():b.sets(),
                    Objects.equals(a.grams(),b.grams())?t.grams():b.grams(), a.min()==b.min()?t.min():b.min(),
                    a.max()==b.max()?t.max():b.max(),a.rest()==b.rest()?t.rest():b.rest()));
        }
        p.validate(next);
        return next;
    }
}
