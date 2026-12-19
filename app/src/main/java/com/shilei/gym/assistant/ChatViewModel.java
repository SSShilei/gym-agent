package com.shilei.gym.assistant;

import android.app.Application;
import android.os.Bundle;
import androidx.lifecycle.*;
import com.shilei.gym.data.*;
import com.shilei.gym.security.Vault;
import com.shilei.gym.training.LocalChanges;
import com.shilei.gym.training.Planning;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.concurrent.*;

/** Routes only explicit UI intents. Reading this model never opens a network connection. */
public final class ChatViewModel extends AndroidViewModel {
    static final int WINDOW = 12;
    record Item(String id, long revision, boolean daily, String title, String detail, long updated, boolean pending) {}
    record Page(String dataset, String mode, String id, String day, String workout,
                DailyThreads.Card card, List<Item> rows, String message) {}
    final MutableLiveData<Page> page = new MutableLiveData<>();
    final SavedStateHandle saved;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final GymDatabase db;
    private final GymRepository repository;
    private final DailyThreads daily;
    private final WeekSessions weeks;
    private final Vault vault;
    private State source;
    private Bundle pending;
    private volatile int ticket;
    private volatile WeekSeed.Hints weekHints;
    WeekSeed.Hints hints(WeekSessions.View session) {
        var value=weekHints;
        return value!=null && value.matches(session,grant()) ? value:null;
    }
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    // In-memory only. A page without a persistent ID owns just its current composer.
    private final Map<String,String> drafts = new HashMap<>();
    private record PendingQuestion(long revision,String text) {}
    private final Map<String,PendingQuestion> questions = new HashMap<>();
    private String anonymousDraft = "";
    final CoachReferences references=new CoachReferences();
    int readingY=-1;
    boolean reviewingSteps;
    private String carryDraft;
    private long draftGrant = Long.MIN_VALUE;
    private boolean switching;
    boolean ownsInput(Page owner) {
        return owner!=null && owner==page.getValue() && !switching && source!=null
                && source.dataset.equals(owner.dataset) && vault.version()==draftGrant && grant()==lastGrant;
    }
    String draft(Page owner) {
        if (!ownsInput(owner)) return "";
        return owner.id==null ? anonymousDraft : drafts.getOrDefault(owner.id,"");
    }
    void draft(Page owner,String value) {
        if (!ownsInput(owner)) return;
        if (owner.id==null) anonymousDraft=value;
        else if (value.isEmpty()) drafts.remove(owner.id);
        else drafts.put(owner.id,value);
    }
    String question, command;
    void compose(String text, DailyThreads.Card previous) {
        ticket++;
        switching=false;
        command = null;
        question = text;
        String id = previous == null ? null : previous.id();
        if (previous!=null) questions.put(id,new PendingQuestion(previous.revision(),text));
        remember(id == null ? "home" : "daily",id,null,null);
        page.setValue(new Page(source.dataset,"chat",id,null,null,previous,List.of(),""));
    }
    int visibleTurns=WINDOW;
    void answered(DailyThreads.Card card) {
        ticket++;
        switching=false;
        Page current=page.getValue();
        if (current!=null && "chat".equals(current.mode) && current.id==null && !anonymousDraft.isEmpty())
            drafts.put(card.id(),anonymousDraft);
        anonymousDraft="";
        questions.remove(card.id());
        question = null;
        remember("daily",card.id(),null,null);
        if(current!=null && current.card!=null && current.card.id().equals(card.id()))visibleTurns++;
        if (card.turns().size() > visibleTurns + 1) {
            int end = card.turns().size();
            card = new DailyThreads.Card(card.id(),card.revision(),card.header(),card.body(),card.bytes(),
                    List.copyOf(card.turns().subList(end-visibleTurns-1,end)));
        }
        page.setValue(new Page(source.dataset,"daily",card.id(),null,null,card,List.of(),""));
    }
    private long lastGrant = Long.MIN_VALUE;
    private Page shownPanel;
    private volatile LocalChanges.Preview suggestion;
    LocalChanges.Preview preview(State state,String day) {
        var p=suggestion;
        return p!=null && p.day().equals(day) && state.dataset.equals(p.dataset())
                && p.version()==state.version ? p:null;
    }
    boolean consumePanel(Page value) {
        if (value == shownPanel) return false;
        shownPanel=value;
        remember("home",null,null,null);
        return true;
    }

    public ChatViewModel(Application app, SavedStateHandle saved) {
        super(app);
        this.saved = saved;
        db = GymDatabase.open(app);
        repository = new GymRepository(db);
        daily = new DailyThreads(db);
        vault = new Vault(app);
        weeks = new WeekSessions(db, WeekViewModel.deviceClock(), this::grant);
    }
    long grant() { return vault.enabled() ? vault.version() : -1; }
    static Bundle route(String kind, String id) {
        Bundle args = new Bundle();
        args.putString("taskKind", kind);
        args.putString("sessionId", id);
        return args;
    }
    void attach(State s) {
        State previous = source;
        source = s;
        long currentGrant=grant();
        boolean newScope=previous==null || !previous.dataset.equals(s.dataset)
                || vault.version()!=draftGrant || currentGrant!=lastGrant;
        if (!newScope && previous.version == s.version) return;
        lastGrant=currentGrant;
        draftGrant=vault.version();
        if (newScope && previous!=null) {
            ticket++;
            references.clear();
            carryDraft=null;
            readingY=-1;
            reviewingSteps=false;
            weekHints=null;
            drafts.clear();
            questions.clear();
            anonymousDraft="";
            question = command = null;
            pending = null;
            page.setValue(null);
        }
        if (pending != null) {
            Bundle route = pending;
            pending = null;
            request(route);
            return;
        }
        if (question != null && page.getValue() != null && "chat".equals(page.getValue().mode())) {
            // Returning from cloud settings must never dispatch or discard the unsent text.
            DailyThreads.Card previousCard = page.getValue().card();
            compose(question,previousCard!=null && previousCard.header().consent==currentGrant ? previousCard:null);
            return;
        }
        String kind = s.dataset.equals(saved.get("dataset")) ? saved.get("mode") : null;
        if ("choose".equals(kind)) kind="history";
        if ("chooseImport".equals(kind)) kind="import";
        Bundle args = route(kind == null ? "recent" : kind, kind == null ? null : saved.get("session"));
        args.putString("dayOrMonday", saved.get("day"));
        args.putString("workoutId", saved.get("workout"));
        String keep=!newScope ? anonymousDraft : "";
        String original=!newScope ? command : null;
        request(args,original);
        anonymousDraft=keep;
    }
    void remember(String mode, String id, String day, String workout) {
        saved.set("dataset", source.dataset);
        saved.set("mode", mode);
        saved.set("session", id);
        saved.set("day", day);
        saved.set("workout", workout);
    }
    void request(Bundle args) {
        request(args,null);
    }
    void draftAfterSwitch(String text) {
        if(switching)carryDraft=text;
    }

    /** Explicit action on the model's week card. Only create a local questionnaire, never a plan. */
    void seedWeek(com.shilei.gym.agent.AssistDecision seed,LocalDate monday) {
        if(!ownsInput(page.getValue()))return;
        int expected=ticket+1;
        ZoneId zone=ZoneId.systemDefault();
        LocalDate today=LocalDate.now(zone);
        switching=true;
        question=command=null;
        long consent=grant();
        State bound=source;
        submit(s -> db.runInTransaction(()->{
            if(expected!=ticket || consent!=grant() || !repository.current(bound) || consent<=0)
                throw new IllegalStateException("条件已变化");
            var v=weeks.inline(s,monday,seed);
            if(expected!=ticket || consent!=grant() || !zone.equals(ZoneId.systemDefault())
                    || !today.equals(LocalDate.now(zone)))throw new IllegalStateException("授权或日期已变化");
            weekHints=new WeekSeed.Hints(s.dataset,v.id(),consent,monday.toString(),
                    seed.value(),seed.keep(),seed.minutes());
            return new Page(s.dataset,"week",v.id(),monday.toString(),null,null,List.of(),"");
        }));
    }
    void request(Bundle args, String original) {
        if (source == null) { pending = new Bundle(args); return; }
        switching=true;
        carryDraft=null;
        visibleTurns=WINDOW;
        anonymousDraft="";
        question = null;
        command = original;
        submit(s -> resolve(s, args));
    }
    /** Page identity and ticket guard both queued work and completed reads awaiting the main loop. */
    private <T> LiveData<T> readFor(Page owner,java.util.function.Supplier<T> read) {
        return readFor(owner,read,null);
    }
    private <T> LiveData<T> readFor(Page owner,java.util.function.Supplier<T> read,T unavailable) {
        MutableLiveData<T> result = new MutableLiveData<>();
        if (!ownsInput(owner)) {
            result.setValue(unavailable);
            return result;
        }
        int current = ticket;
        worker.execute(() -> {
            T value;
            try { value = current == ticket ? read.get() : null; }
            catch (RuntimeException changed) { value = null; }
            T latest = value;
            main.post(() -> result.setValue(latest != null && current == ticket && ownsInput(owner) ? latest : unavailable));
        });
        return result;
    }

    LiveData<String> usage() {
        Page owner = page.getValue();
        return readFor(owner,() -> {
            State state = repository.read();
            return state.dataset.equals(owner.dataset) ? DialogueStats.describe(state) : null;
        },"当前用量不可用");
    }

    /** The displayed window is never the model input. Rebuild from complete authorized source turns. */
    LiveData<CoachTask> prepare(Page owner,String text) {
        long permission = grant();
        State expected = source;
        return readFor(owner,() -> {
            if (permission < 0 || grant() != permission) return null;
            State state = repository.read();
            if (!owner.dataset.equals(state.dataset) || expected.version != state.version) return null;
            DailyThreads.Card previous = null;
            if (owner.card != null) {
                if (!owner.card.id().equals(owner.id)) return null;
                previous = daily.read(state,owner.id,permission);
                if (previous.revision() != owner.card.revision()) return null;
            }
            CoachTask task = CoachTask.ask(state,permission,text,previous,vault.model());
            if (owner.card != null) {
                var latest = db.dao().readThreadRow(state.dataset,owner.id);
                if (latest.size() != 1 || latest.get(0).sequence != owner.card.revision()) return null;
            }
            return permission == grant() && repository.current(state) ? task : null;
        });
    }

    /** Ascending result. The oldest row is a sentinel only when the result exceeds WINDOW. */
    LiveData<List<DailyThreads.Turn>> older(Page owner,int loaded) {
        long permission = grant();
        return readFor(owner,() -> db.runInTransaction(() -> {
            if (loaded < 0 || owner.card == null || !owner.card.id().equals(owner.id)
                    || permission != grant() || !db.dao().owns(owner.dataset)) return null;
            var rows = db.dao().readThreadRow(owner.dataset,owner.id);
            if (rows.size() != 1 || rows.get(0).sequence != owner.card.revision()) return null;
            var h = DailyThreads.decode(rows.get(0));
            if (!"chat".equals(h.taskKind) || h.consent != permission) return null;
            return turns(owner.dataset,owner.id,loaded);
        }));
    }

    private List<DailyThreads.Turn> turns(String dataset,String id,int loaded) {
        var rows = db.dao().recentTurns(dataset,id,loaded,WINDOW+1);
        List<DailyThreads.Turn> values = new ArrayList<>(rows.size());
        for (int i=rows.size()-1;i>=0;i--)
            values.add(CoachTask.JSON.fromJson(rows.get(i).payload,DailyThreads.Turn.class));
        return List.copyOf(values);
    }
    private DailyThreads.Card detail(State state,String id,long permission) {
        return db.runInTransaction(() -> {
            var rows = db.dao().readThreadRow(state.dataset,id);
            if (rows.size()!=1) throw new IllegalStateException("会话已删除");
            var row = rows.get(0);
            var h = DailyThreads.decode(row);
            if (!"chat".equals(h.taskKind)) return daily.read(state,id,permission);
            DailyThreads.status(state,id,permission,h);
            boolean authorized = h.consent == permission;
            List<DailyThreads.Turn> recent = authorized ? turns(state.dataset,id,0) : List.of();
            // Transcript cards do not display storage size. Avoid scanning every old body just to sum it.
            return new DailyThreads.Card(id,row.sequence,h,"",-1,recent);
        });
    }
    LiveData<Page> history() {
        if (source == null) return new MutableLiveData<>();
        String dataset = source.dataset;
        return readFor(page.getValue(),() -> {
            State state = repository.read();
            return state.dataset.equals(dataset) ? resolve(state,route("history",null)) : null;
        },new Page(dataset,"history",null,null,null,null,List.of(),"会话已变化，请重新打开历史。"));
    }
    void revisitWeek(String id,String monday) {
        Page last=page.getValue();
        if(switching || last==null || !"week".equals(last.mode()) || !source.dataset.equals(last.dataset()))return;
        remember("week",id,monday,null);
        if(!Objects.equals(last.id(),id))
            page.setValue(new Page(source.dataset,"week",id,monday,null,null,List.of(),""));
    }
    void manageItem(Item item,String action,String title) {
        if(!ownsInput(page.getValue()))return;
        long permission=grant();
        switching=true;
        submit(s->db.runInTransaction(()->{
            if(permission!=grant())throw new IllegalStateException("授权已变化");
            if(item.daily){
                var card=detail(s,item.id,permission);
                if(card.revision()!=item.revision)throw new IllegalStateException("会话已变化");
                daily.manage(s,card,action,title);
            }else{
                var v=weeks.open(s.dataset,item.id);
                if(v.revision()!=item.revision)throw new IllegalStateException("会话已变化");
                switch(action){
                    case "rename" -> weeks.rename(v,title);
                    case "archive" -> weeks.archive(v);
                    case "delete" -> weeks.delete(v);
                    default -> throw new IllegalArgumentException("未知操作");
                }
            }
            return resolve(s,"delete".equals(action)?route("home",null):route(item.daily?"daily":"week",item.id));
        }));
        if("delete".equals(action)){drafts.remove(item.id);questions.remove(item.id);}
    }
    void manage(DailyThreads.Card card, String action, String title) {
        if ("delete".equals(action)) {
            drafts.remove(card.id());
            questions.remove(card.id());
        }
        submit(s -> {
            daily.manage(s, card, action, title);
            return resolve(s, route("delete".equals(action) ? "history" : "daily", card.id()));
        });
    }
    void deleteAll(Page entry) {
        drafts.clear();
        questions.clear();
        submit(s -> db.runInTransaction(() -> {
            if (WeekSessions.isRunning() || !s.dataset.equals(entry.dataset))
                throw new IllegalStateException("请先停止运行中的任务");
            ConversationStore store = new ConversationStore(db);
            for (Item row : entry.rows) {
                store.delete(s.dataset, row.id, row.revision);
                if (row.daily) repository.clearCheckpoint(s, row.id);
            }
            return resolve(s, route("history", null));
        }));
    }
    private void submit(java.util.function.Function<State,Page> work) {
        State s = source;
        int id = ++ticket;
        worker.execute(() -> {
            if (id != ticket) return;
            try {
                State current = repository.read();
                if (!current.dataset.equals(s.dataset)) throw new IllegalStateException();
                deliver(id, work.apply(current));
            } catch (RuntimeException bad) {
                deliver(id, new Page(s.dataset, "home", null, null, null, null, List.of(),
                        "会话或授权已变化，请重新查看历史记录。"));
            }
        });
    }
    private void deliver(int id, Page value) {
        main.post(() -> {
            if (id != ticket || !source.dataset.equals(value.dataset)) return;
            switching=false;
            if (value.card!=null) {
                PendingQuestion savedQuestion=questions.remove(value.id);
                if (savedQuestion!=null && savedQuestion.revision==value.card.revision()
                        && !value.card.header().archived && value.card.header().consent==grant()) {
                    compose(savedQuestion.text,value.card);
                    return;
                }
            }
            remember(value.mode, value.id, value.day, value.workout);
            if(carryDraft!=null){
                if(value.id==null)anonymousDraft=carryDraft;
                else if(!carryDraft.isEmpty())drafts.putIfAbsent(value.id,carryDraft);
                carryDraft=null;
            }
            page.setValue(value);
        });
    }
    private List<Item> rows(State s) {
        long permission = grant();
        return db.runInTransaction(() -> {
            if (!db.dao().owns(s.dataset)) throw new IllegalStateException("数据集已变化");
            List<Item> result = summaries(s,permission);
            if (permission != grant()) throw new IllegalStateException("授权已变化");
            return result;
        });
    }
    private List<Item> summaries(State s,long permission) {
        List<Item> rows = new ArrayList<>();
        List<String> needsTitle = new ArrayList<>();
        var threads = new ConversationStore(db).list(s.dataset);
        Map<String,DailyThreads.Header> dailyHeaders = new LinkedHashMap<>();
        for (var r : threads) {
            if (DailyThreads.daily(r)) {
                var h = DailyThreads.decode(r);
                DailyThreads.status(s,r.id,permission,h);
                dailyHeaders.put(r.id,h);
                if ("chat".equals(h.taskKind) && "训练问答".equals(h.title) && h.consent == permission)
                    needsTitle.add(r.id);
            } else {
                var h = CoachTask.JSON.fromJson(r.payload,WeekSessions.Header.class);
                rows.add(new Item(r.id,r.sequence,false,h.title,
                        (h.archived ? "归档 · " : "") + h.status + " · "
                                + (h.monday == null ? "尚未选周" : h.monday + " 起")
                                + (h.inline!=null && !h.inline.advanced?" · "+h.inline.known()
                                : h.question == null ? "" : " · 第 " + (h.question.ordinal() + 1) + " 题"),
                        h.updated,!h.archived && "待确认".equals(h.status)));
            }
        }
        // Keep bind counts below the SQLite limit. Named, unauthorized and non-chat
        // conversations need no message body to display their header.
        for (int start=0;start<needsTitle.size();start+=400) {
            var ids = needsTitle.subList(start,Math.min(start+400,needsTitle.size()));
            for (var first : db.dao().firstTurns(s.dataset,ids)) {
                if (first.payload == null) continue;
                String text = CoachTask.JSON.fromJson(first.payload,DailyThreads.Turn.class).question();
                dailyHeaders.get(first.sessionId).title += " · " + (text.codePointCount(0,text.length())>18
                        ? text.substring(0,text.offsetByCodePoints(0,18))+"…" : text);
            }
        }
        for (var r : threads) {
            var h = dailyHeaders.get(r.id);
            if (h == null) continue;
            rows.add(new Item(r.id, r.sequence, true, h.title,
                    (h.archived ? "归档 · " : "") + h.status + " · " + h.day, h.updated,!h.archived && "待确认".equals(h.status)));
        }
        rows.sort(Comparator.comparingLong(Item::updated).reversed());
        return rows;
    }
    private Page resolve(State s, Bundle args) {
        String kind = args.getString("taskKind", "home");
        String day = args.getString("dayOrMonday"), id = args.getString("sessionId");
        if ("suggestions".equals(kind)) {
            var today=LocalDate.now().toString();
            if(day==null)day=s.plans.stream().map(p->p.day).filter(d->d.compareTo(today)>=0 && !Planning.locked(s,d))
                    .min(String::compareTo).orElse(null);
            String reason="";
            suggestion=null;
            if(day!=null) {
                try {suggestion=LocalChanges.preview(s,day,0,Clock.systemDefaultZone());}
                catch(IllegalArgumentException | IllegalStateException bad) {reason=bad.getMessage();}
            }
            return new Page(s.dataset,kind,id,day,null,null,List.of(),reason==null?"":reason);
        }
        if ("import".equals(kind)) {
            List<Item> candidates=rows(s).stream().filter(Item::pending).collect(java.util.stream.Collectors.toList());
            if(candidates.isEmpty())return new Page(s.dataset,"chooseImport",null,null,null,null,List.of(),
                    "暂无待导入的计划。完成排课后，可在对话中查看并导入。");
            return new Page(s.dataset,"chooseImport",null,null,null,null,candidates,"选择要导入的草案");
        }
        if ("recent".equals(kind) || "history".equals(kind)) {
            List<Item> items = rows(s);
            if ("history".equals(kind)) return new Page(s.dataset, "history", null, null, null, null, items, "");
            if (items.isEmpty() || !items.get(0).pending() &&
                    (com.shilei.gym.training.CoachFollow.goalDays(s,Clock.systemDefaultZone())>0
                    || !com.shilei.gym.training.CoachFollow.reviews(s,Clock.systemDefaultZone()).isEmpty())) {
                CoachTask pending = CoachTask.pending(s, grant());
                kind = pending == null ? "home" : "today";
            } else {
                Item item = items.get(0);
                kind = item.daily ? "daily" : "week";
                id = item.id;
            }
        }
        if ("inlineWeek".equals(kind)) {
            LocalDate monday=LocalDate.parse(day);
            return db.runInTransaction(()->{
                if(!repository.current(s))throw new IllegalStateException("数据已变化");
                var view=weeks.inline(s,monday,null);
                return new Page(s.dataset,"week",view.id(),monday.toString(),null,null,List.of(),"");
            });
        }
        if ("week".equals(kind)) {
            if (id == null) {
                LocalDate monday = day == null ? LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                        : LocalDate.parse(day).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                List<WeekSessions.Summary> hits = candidates(weeks.list(s.dataset), monday.toString());
                if (hits.size() > 1) {
                    List<Item> choices = new ArrayList<>();
                    for (var row : hits) choices.add(new Item(row.id(), row.revision(), false, row.header().title,
                            monday + " · " + row.header().status + (row.header().question == null ? "" :
                                    " · 第 " + (row.header().question.ordinal() + 1) + " 题"),row.header().updated,false));
                    return new Page(s.dataset,"choose",null,monday.toString(),null,null,choices,"请选择本周您要继续的会话");
                }
                if (hits.isEmpty()) return newWeek(s,monday.toString());
                id = hits.get(0).id();
            }
            WeekSessions.View view = weeks.open(s.dataset, id);
            String draftId = args.getString("draftId");
            if (draftId != null && !draftId.equals(view.header().current)) throw new IllegalStateException();
            day = view.header().monday;
        } else if ("newWeek".equals(kind)) {
            return newWeek(s,day);
        }
        DailyThreads.Card card = "daily".equals(kind) ? detail(s,id,grant()) : null;
        return new Page(s.dataset,kind,id,day,args.getString("workoutId"),card,List.of(),"");
    }
    static List<WeekSessions.Summary> candidates(List<WeekSessions.Summary> entries, String monday) {
        List<WeekSessions.Summary> hits = new ArrayList<>();
        for (var row : entries) {
            var h = row.header();
            if (monday.equals(h.monday) && !h.archived && !"已应用".equals(h.status) && !"已拒绝".equals(h.status))
                hits.add(row);
        }
        return hits;
    }
    private Page newWeek(State s, String day) {
        return db.runInTransaction(() -> {
            var view = weeks.create(s);
            if (day != null) {
                var a = new com.shilei.gym.agent.WeekSurvey.Answer(com.shilei.gym.agent.WeekSurvey.Key.WEEK, day);
                view = weeks.answer(view,s,a,day + " 至 " + LocalDate.parse(day).plusDays(6));
            }
            return new Page(s.dataset,"week",view.id(),day,null,null,List.of(),"");
        });
    }
    @Override protected void onCleared() { ticket++; worker.shutdownNow(); }
}
