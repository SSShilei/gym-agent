package com.shilei.gym.agent;

import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.regex.Pattern;

/** Local-only projection of completed, ordered turns. The caller owns authorization and storage. */
public final class DialogueMemory {
    public static final int FORMAT = 2;
    private static final int LIMIT = AgentRunner.Limits.SINGLE.input();
    private static final int TRIGGER = LIMIT * 8 / 10, TARGET = LIMIT * 6 / 10;
    private DialogueMemory() {}

    public record Turn(String question, String answer, String day, String zone) {}
    public record Window(int covered, String summary, List<Turn> recent, int before, int after,
                         boolean compressed) {}
    @FunctionalInterface public interface Estimate {
        /** Includes the current question, system instructions and wire overhead. */
        int input(String summary, List<Turn> recent);
    }

    private enum Scope { SESSION, WEEK, DAY }
    private record Fact(int source, String key, String phrase, Scope scope) {}
    private static final Pattern DAILY=Pattern.compile("今天|今日|当天|这次|这回|本次|这场|本场|明天|明日");
    private static final Pattern WEEK=Pattern.compile("本周|这周|本星期|这星期|下周|(?<!每)周[一二三四五六日天](?!天|次|练)");
    private static final Pattern LONG_TERM=Pattern.compile("以后|长期|一直都|平时喜欢|一般喜欢|记住|永久");
    private static final Pattern QUESTION=Pattern.compile("吗|[?？]|是否|为什么|怎么|如何|能否|可不可以|哪种|哪个|多少");
    private static final Pattern DAYS=Pattern.compile("[一二三四五六七两1-7]\\s*(天|练|次/周)|每周.*次");
    private static final Pattern MINUTES=Pattern.compile("分钟|小时|时长上限");
    private static final Pattern REST=Pattern.compile("组间|间歇|休息|组与组之间|每组之间");
    private static final Pattern CORRECTION=Pattern.compile("改成|改为|改到|换成|调成|调整到|调整为|更正|应该是|改练|变成|缩短到|延长到|还是|^\\d+\\s*(分钟|小时|天)$");
    private static final Pattern SAFETY=Pattern.compile("受伤|疼|痛|损伤|不适|扭伤|拉伤|禁忌|医嘱");
    private static final Pattern EQUIPMENT=Pattern.compile("哑铃|杠铃|徒手|自重|弹力带|壶铃|器械|瑜伽垫|单杠|龙门架");
    private static final Pattern BODY=Pattern.compile("胸|背|肩|手臂|腿|腹|臀|核心|全身|上肢|下肢");
    private static final Pattern GOAL=Pattern.compile("增肌|减脂|减重|塑形|增重|耐力|提高力量|增长力量|目标");
    private static final Pattern HARD=Pattern.compile("不能|不想|不要|避免|不做|不练|只用|只有|只能|仅限|仅有|严禁|必须|一定|至少|最多|不超过|限制|禁止|没法|受伤|疼|痛");
    private static final Pattern NEGATIVE=Pattern.compile("不能|不想|不要|避免|不做|不练|禁止|不使用|排除");
    private static final Pattern OPTIONS=Pattern.compile(
            "(?s)(?:①|[A1一][.、)）]|第一个).+?(?:②|[B2二][.、)）]|第二个)");
    private static final Pattern DECISION=Pattern.compile("第[一二三四五六七八九1-9](个|项|种|方案)|选\\s*[A-Za-z1-9]|取消|都不|换一批");

    /** Keep original wording for constraints, never derive a preference from an assistant answer. */
    private static String key(String phrase) {
        if (SAFETY.matcher(phrase).find()) return "safety/"+phrase;
        if (REST.matcher(phrase).find()) return "rest";
        if (MINUTES.matcher(phrase).find()) return "minutes";
        if (DAYS.matcher(phrase).find()) return "frequency";
        if (NEGATIVE.matcher(phrase).find()) return "exclude/"+phrase;
        if (GOAL.matcher(phrase).find()) return "goal";
        if (EQUIPMENT.matcher(phrase).find()) return "equipment";
        if (HARD.matcher(phrase).find()) return "constraint/"+phrase;
        if (BODY.matcher(phrase).find()) return "focus";
        return null;
    }
    private static Scope scope(String phrase) {
        if (DAILY.matcher(phrase).find()) return Scope.DAY;
        if (WEEK.matcher(phrase).find()) return Scope.WEEK;
        return Scope.SESSION;
    }
    private record Range(LocalDate start, LocalDate end, boolean relativeFuture) {
        String label() { return start.equals(end) ? start.toString() : start+" 至 "+end; }
    }
    private record Anchor(Scope scope, Range range, String zone, String sourceDay) {
        boolean validWhenSpoken(Turn turn) {
            if (scope==Scope.SESSION) return true;
            if (!Objects.equals(zone,turn.zone())) return false;
            if (sourceDay!=null && turn.day()!=null && turn.day().compareTo(sourceDay)<0) return false;
            // Missing dates cannot turn an old temporary correction into a permanent default.
            if (range==null || turn.day()==null) return true;
            try { return !LocalDate.parse(turn.day()).isAfter(range.end); }
            catch (DateTimeException invalid) { return true; }
        }
    }
    private static Range range(Turn turn, Scope scope, String text, LocalDate today, String zone) {
        // Old messages have no reliable local timestamp. Do not guess a temporary scope.
        if (turn.day()==null || !zone.equals(turn.zone())) return null;
        LocalDate source;
        try { source=LocalDate.parse(turn.day()); }
        catch (DateTimeException invalid) { return null; }
        if (source.isAfter(today)) return null;
        if (scope==Scope.DAY) {
            boolean future=text.contains("明天") || text.contains("明日");
            LocalDate target=future ? source.plusDays(1) : source;
            return new Range(target,target,future);
        }
        boolean future=text.contains("下周");
        LocalDate target=source.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        if (future) target=target.plusWeeks(1);
        return new Range(target,target.plusDays(6),future);
    }

    private static final class Facts {
        final List<Fact> active=new ArrayList<>();
        int replaceThrough;
        int pending=-1;
        String pendingText;
        String correctionTarget;

        void read(List<Turn> turns, String question, LocalDate today, String zone) {
            Map<String,Fact> winners=new HashMap<>();
            Map<String,Deque<Anchor>> scopes=new HashMap<>();
            for (int i=0;i<=turns.size();i++) {
                boolean current=i==turns.size();
                Turn turn=current ? new Turn(question,"",today.toString(),zone) : turns.get(i);
                if (!current) {
                    if (DECISION.matcher(turn.question()).find()) pending=-1;
                    var options=OPTIONS.matcher(turn.answer());
                    if (options.find() && (turn.answer().contains("选")
                            || turn.answer().contains("？") || turn.answer().contains("?"))) {
                        pending=i;
                        pendingText=turn.answer().substring(options.start());
                    }
                }
                Scope inherited=Scope.SESSION;
                Range inheritedTarget=null;
                for (String raw : turn.question().split("[，,。；;\\n]")) {
                    String phrase=raw.trim();
                    if (phrase.isEmpty()) continue;
                    Scope scope=scope(phrase);
                    Range target=null;
                    boolean corrected=false;
                    boolean explicitDefault=phrase.contains("每周") || phrase.contains("每次");
                    if (scope!=Scope.SESSION) {
                        inherited=scope;
                        inheritedTarget=target=range(turn,scope,phrase,today,zone);
                    } else if (!explicitDefault) {
                        scope=inherited;
                        target=inheritedTarget;
                    }
                    String key=key(phrase);
                    if (key!=null && !QUESTION.matcher(phrase).find() && !LONG_TERM.matcher(phrase).find()) {
                        // Resolve the reference on the day of the correction, before discarding
                        // anything expired today. Replaying the conversation must yield the same scope.
                        var prior=scopes.computeIfAbsent(key,k->new ArrayDeque<>());
                        if (scope==Scope.SESSION && !explicitDefault && CORRECTION.matcher(phrase).find()) {
                            for (Anchor anchor:prior) if (anchor.validWhenSpoken(turn)) {
                                scope=anchor.scope;
                                target=anchor.range;
                                corrected=scope!=Scope.SESSION;
                                break;
                            }
                        }
                        prior.push(new Anchor(scope,target,turn.zone(),turn.day()));
                    }
                    if (!current && ((scope!=Scope.SESSION && (target==null || today.isAfter(target.end)))
                            || LONG_TERM.matcher(phrase).find())) {
                        replaceThrough=Math.max(replaceThrough,i+1);
                        if (pending==i) pending=-1;
                        continue;
                    }
                    if (QUESTION.matcher(phrase).find() || LONG_TERM.matcher(phrase).find()) continue;
                    if (key==null) continue;
                    if (scope!=Scope.SESSION && target!=null && (target.relativeFuture || corrected)) {
                        // Keep a future restriction distinct from the active day/week. Anchor it
                        // once so a follow-up on the target date cannot move it forward again.
                        if (target.start.isAfter(today)) key+="/"+target.label();
                        if (current && corrected) correctionTarget=target.label();
                        if (!current) {
                            replaceThrough=Math.max(replaceThrough,i+1);
                            phrase=target.label()+" · "+phrase.replaceFirst("明天|明日|下周","");
                        }
                    }
                    Fact value=new Fact(i,key,phrase,scope);
                    Fact old=winners.get(key);
                    // More specific restrictions take precedence only while applicable.
                    if (old!=null && old.scope.ordinal()>scope.ordinal()) {
                        if (!current) replaceThrough=Math.max(replaceThrough,i+1);
                        continue;
                    }
                    if (old!=null && old.source!=i && !old.phrase.equals(phrase))
                        replaceThrough=Math.max(replaceThrough,old.source+1);
                    if (old!=null && old.source==i && old.scope==scope)
                        value=new Fact(i,key,old.phrase+"，"+phrase,scope);
                    winners.put(key,value);
                }
            }
            active.addAll(winners.values());
            active.sort(Comparator.comparingInt(Fact::source).thenComparing(Fact::key));
        }

        String summary(int covered) {
            if (covered==0 && correctionTarget==null) return "";
            StringJoiner lines=new StringJoiner("\n");
            for (Fact fact : active) if (fact.source<covered) lines.add(fact.phrase);
            String result=lines.length()==0 ? "" : "本地摘要 · 用户此前说明的条件\n"+lines;
            if (correctionTarget!=null)
                result+=(result.isEmpty()?"":"\n")+"本轮更正适用日期 · "+correctionTarget;
            if (pending>=0 && pending<covered)
                result+=(result.isEmpty()?"":"\n")+"教练此前给出的选项（用户尚未选择）\n"+pendingText;
            return result;
        }
    }

    /** A frozen boundary advances only at a budget crossing or when earlier text became invalid. */
    public static Window select(List<Turn> turns, int frozen, String question, LocalDate today,
                                String zone, Estimate estimate) {
        int total=turns.size();
        if (frozen<0 || frozen>total) frozen=0;
        Facts facts=new Facts();
        facts.read(turns,question,today,zone);
        int start=Math.max(frozen,facts.replaceThrough);
        int before=estimate.input(facts.summary(start),turns.subList(start,total));
        int end=start;
        int lastBoundary=facts.pending>=start ? facts.pending : total-1;
        if (before>=TRIGGER && start<lastBoundary) {
            // Search candidate boundaries without mutating history or issuing a model request.
            // Never trim the latest answer: the options and follow-up often occur at the end.
            int low=start+1, high=lastBoundary;
            while (low<high) {
                int mid=(low+high)>>>1;
                int cost=estimate.input(facts.summary(mid),turns.subList(mid,total));
                if (cost>TARGET) low=mid+1;
                else high=mid;
            }
            end=low;
        }
        String summary=facts.summary(end);
        List<Turn> recent=Collections.unmodifiableList(new ArrayList<>(turns.subList(end,total)));
        int after=end==start ? before : estimate.input(summary,recent);
        if (after>LIMIT)
            throw new IllegalArgumentException("当前问题、有效条件与最近问答超过输入预算，请缩小问题范围或新建会话");
        return new Window(end,summary,recent,before,after,end>frozen);
    }
}
