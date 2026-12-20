package com.shilei.gym.assistant;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import androidx.lifecycle.*;
import com.shilei.gym.CoachForeground;
import com.shilei.gym.agent.*;
import com.shilei.gym.coach.AssistProtocol;
import com.shilei.gym.data.*;
import com.shilei.gym.security.Vault;
import com.shilei.gym.training.CoachFollow;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

/** The host owns a frozen send, not a Fragment. No constructor, observer or resume starts HTTP. */
public final class AssistViewModel extends AndroidViewModel {
    record Send(AssistSession session, int revision, String id, String question, String model,
                boolean multi, AssistProtocol protocol, String weekKey) {}
    record Result(Send send, AssistDecision decision, boolean toolsUsed) {}
    interface Client { AgentRunner.Model create(AssistProtocol protocol,String model) throws Exception; }

    private final Vault vault;
    private final GymRepository repository;
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    final MutableLiveData<Integer> changed=new MutableLiveData<>(0);
    final MutableLiveData<List<CoachFollow.Review>> reviews=new MutableLiveData<>(List.of());
    private volatile int ticket;
    private volatile AssistCoordinator runner;
    private volatile AgentRunner.Checkpoint checkpoint;
    private volatile Send current;
    private Send offered;
    private long offerTicket;
    private volatile boolean pausing;
    private Result result;
    private AssistSession.Scope scope;
    AssistSession session;
    String status="", usage="", progress="", retryText="", receipt="";
    String reviewToOpen;
    CoachFollow.Preview applied, awaitingReceipt;
    boolean busy, paused, multi;
    boolean direct;
    static final int CONSENT_MINUTES=10, CONSENT_MESSAGES=6;
    private ConversationGrant conversation;
    private record ConversationGrant(AssistSession owner, String model, boolean history,
                                     AssistProtocol.ReadScope allowed, long foreground, long until, int left) {
        ConversationGrant used(){
            return left<=1?null:new ConversationGrant(owner,model,history,allowed,foreground,until,left-1);
        }
    }
    void forgetGrant(){conversation=null;}
    boolean granted(){
        var g=conversation;
        if(g==null)return false;
        if(session!=g.owner || !CoachForeground.current(g.foreground) || !vault.enabled()
                || session.scope.grant()!=vault.version() || !vault.model().equals(g.model)
                || !session.scope.today().equals(LocalDate.now()) || !session.scope.zone().equals(ZoneId.systemDefault())
                || android.os.SystemClock.elapsedRealtime()>=g.until){
            forgetGrant();
            return false;
        }
        return true;
    }
    boolean historyAllowed(){return granted()?conversation.history:multi;}
    String runningQuestion(){return current==null?"":current.question;}
    boolean continueMessage(State s,Send t){
        if(!granted())return false;
        var g=conversation;
        if(paused || t.weekKey!=null || t.session!=g.owner || !g.allowed.covers(t.protocol)){
            forgetGrant();
            return false;
        }
        offer(t);
        if(!CoachForeground.current(g.foreground) || !granted())return false;
        start(s,t,g.used());
        return true;
    }
    final Trace trace=new Trace();
    private final Client client;
    private static final AgentRunner.Clock TIMER=new AgentRunner.Clock() {
        public long now(){return System.currentTimeMillis();}
        public void pause(int ms) throws InterruptedException {Thread.sleep(ms);}
    };

    public AssistViewModel(Application app) { this(app,null); }
    AssistViewModel(Application app,Client fake) {
        super(app);
        vault=new Vault(app);
        repository=new GymRepository(GymDatabase.open(app));
        client=fake!=null?fake:(protocol,model)->protocol.model(vault.unlock(),model);
    }

    void attach(State s) {
        var next=AssistSession.Scope.of(s,vault.enabled()?vault.version():-1,Clock.systemDefaultZone());
        if (next.equals(scope)) return;
        String day=session!=null && session.scope.dataset().equals(s.dataset)?session.day:null;
        var old=session;
        boolean sameScope=day!=null && scope.grant()==next.grant();
        boolean inFlight=busy || paused;
        String unfinished=sameScope && current!=null ? current.question() : "";
        boolean acknowledged=awaitingReceipt!=null && sameScope && !CoachFollow.receipt(s,awaitingReceipt.id()).isBlank();
        var submitted=acknowledged?awaitingReceipt:applied;
        clear();
        scope=next;
        if(day!=null)session=old.refresh(s,next,Clock.systemDefaultZone(),acknowledged);
        if(sameScope && inFlight){
            retryText=unfinished;
            status="训练资料已更新，旧运行已停止。可重新核对后发送。";
        }
        // Room is authoritative even when the submitting Fragment was rotated before delivery.
        if(sameScope && submitted!=null && submitted.day().equals(day)){
            receipt=CoachFollow.receipt(s,submitted.id());
            if(!receipt.isEmpty())applied=submitted;
        }
        reviews.setValue(List.of());
        io.execute(()->{
            List<CoachFollow.Review> list=CoachFollow.reviews(s,Clock.systemDefaultZone());
            main.post(()->{if(next.equals(scope))reviews.setValue(list);});
        });
    }
    void open(String day) {
        clear();
        session=new AssistSession(scope,day);
    }
    void clear() {
        cancel();
        direct=false;
        session=null;
        reviewToOpen=null;
        awaitingReceipt=null;
        applied=null;
        receipt="";
        status=usage=progress=retryText="";
        trace.clear();
        multi=false;
    }
    void cancel() {
        ticket++;
        forgetGrant();
        offered=null;
        multi=false;
        AssistCoordinator run=runner;
        runner=null;
        if (current!=null) retryText=current.question();
        current=null;
        checkpoint=null;
        result=null;
        pausing=busy=paused=false;
        if (run!=null) run.cancel();
    }
    void stop() {
        var run=runner;
        if(run!=null){
            var metrics=new RunMetrics(RunMetrics.Operation.REACT);
            metrics.collect(run.stats());
            usage=usageLabel(metrics);
        }
        cancel();
        trace.ended("已取消");
        progress=trace.details();
        status="已停止，未应用任何修改。可以编辑后重新发送。";
        notifyUi();
    }
    private static String usageLabel(RunMetrics m) {
        return "请求 "+m.requests+" 次 · 工具 "+m.tools+" 次 · 输入 "
                +(m.requests>m.unknownUsage?m.input:"未知")+" · 输出 "
                +(m.requests>m.unknownUsage?m.output:"未知")+" token"
                +" · 缓存命中 "+(m.cacheSamples>0?m.hit:"未知")
                +(m.unknownUsage>0?" · "+m.unknownUsage+" 次用量未返回":"");
    }
    void pause() {
        AssistCoordinator run=runner;
        if (run==null || !busy || pausing)return;
        pausing=true;
        if (!run.pause()) {
            pausing=false;
            status="完整查询轮结束前不能暂停，可以直接停止";
            notifyUi();
        }
    }
    void notifyUi(){ changed.setValue(changed.getValue()+1); }
    boolean hasResult(){ return result!=null; }
    Result take(boolean daily,boolean weekly) {
        if(result==null || (result.send.weekKey==null ? !daily : !weekly))return null;
        var next=result;
        result=null;
        return next;
    }
    Send suspended() {return paused?current:null;}
    private boolean expired(){
        var cp=checkpoint;
        long now=TIMER.now();
        return cp==null || now<cp.startedAt || now>=cp.deadline;
    }
    String offer(Send request) {
        if(busy || request==null || !active(request) || paused && request!=current)
            throw new IllegalStateException("任务已变化，请重新核对");
        if(paused && expired()){
            stop();
            throw new IllegalStateException("暂停任务已失效，请核对输入后重新发送");
        }
        offered=request;
        offerTicket=CoachForeground.ticket();
        if(!CoachForeground.current(offerTicket)){
            offered=null;
            throw new IllegalStateException("请回到前台重新核对发送范围");
        }
        if(!paused)return "";
        var limits=AgentRunner.Limits.DEFAULT;
        var cp=checkpoint;
        return "继续原任务，最多还可请求 "+(limits.requests()-cp.requests)+" 次、查询 "
                +(limits.calls()-cp.calls)+" 次。下方为原授权上限，截止时间不变。\n\n";
    }
    void dismiss(Send request) {
        if(offered==request){
            offered=null;
            if(!paused)multi=false;
        }
    }
    boolean canConfirm(Send request){
        return request!=null && request==offered && active(request) && CoachForeground.current(offerTicket);
    }
    boolean active(Send t) {
        return session==t.session && session.revision==t.revision && matches(t);
    }
    private boolean matches(Send t) {
        var scope=t.session.scope;
        return vault.enabled() && vault.version()==scope.grant() && vault.model().equals(t.model)
                && scope.zone().equals(ZoneId.systemDefault()) && scope.today().equals(LocalDate.now());
    }
    void start(State state,Send t) {
        start(state,t,null);
    }
    void allowConversation(State state,Send t){
        if(!canConfirm(t) || t.weekKey!=null || paused || !t.protocol.reusable())
            throw new IllegalStateException("本次需要单独确认");
        var grant=new ConversationGrant(t.session,t.model,t.multi,t.protocol.readScope(),offerTicket,
                android.os.SystemClock.elapsedRealtime()+CONSENT_MINUTES*60_000L,CONSENT_MESSAGES-1);
        start(state,t,grant);
    }
    private void start(State state,Send t,ConversationGrant grant) {
        if (busy || t==null || t!=offered || !active(t) || !t.session.scope.equals(scope) ||
                !scope.dataset().equals(state.dataset) || scope.version()!=state.version)
            throw new IllegalStateException("数据或授权已变化，请重新核对");
        long foreground=offerTicket;
        if(!CoachForeground.current(foreground)){
            dismiss(t);
            throw new IllegalStateException("发送授权已过期，请重新核对。");
        }
        boolean resume=paused && current==t;
        if(paused && (!resume || expired())){
            stop();
            throw new IllegalStateException("暂停任务已失效，请核对输入后重新发送");
        }
        if (!WeekSessions.BUSY.compareAndSet(false,true)) throw new IllegalStateException("上一项任务正在结束，请稍后再试");
        conversation=grant;
        multi=t.multi;
        offered=null;
        int token=++ticket;
        if (!resume) {
            checkpoint=null;
            trace.begin(t.id);
        }
        current=t;
        busy=true;
        paused=pausing=false;
        result=null;
        retryText=usage="";
        progress=trace.details();
        status=resume?"正在核对原任务的剩余预算…":"正在核对发送范围…";
        notifyUi();
        io.execute(()->run(state,t,token,resume,foreground));
    }
    private void run(State s,Send t,int token,boolean resume,long foreground) {
        long start=System.currentTimeMillis();
        RunMetrics metrics=new RunMetrics(t.multi?RunMetrics.Operation.REACT:RunMetrics.Operation.PLAN);
        metrics.resumed=resume;
        AssistCoordinator run=null;
        AssistDecision decision=null;
        boolean suspended=false;
        String failed="本次请求未完成，未修改计划。可手动调整或重新发送。";
        try {
            BooleanSupplier valid=()->token==ticket && matches(t)
                    && repository.current(s);
            if(!valid.getAsBoolean())throw new IllegalStateException();
            String binding=t.session.scope+"|"+t.session.day+"|"+t.revision+"|"+t.multi+"|"+t.weekKey;
            var clientForTurn=CoachForeground.bind(client.create(t.protocol,t.model),foreground);
            run=new AssistCoordinator(t.id,binding,t.multi,clientForTurn,t.protocol,TIMER,
                    cp->{ if(token==ticket)checkpoint=cp; },valid,
                    event->event(token,event),resume?checkpoint:null);
            runner=run;
            if(!valid.getAsBoolean()) { run.cancel(); return; }
            AssistDecision completed=run.run(t.protocol);
            if(!valid.getAsBoolean())throw new IllegalStateException();
            decision=completed;
            metrics.outcome=RunMetrics.Outcome.COMPLETED;
        } catch(Exception ignored) {
            suspended=run!=null && run.phase()==AssistCoordinator.Phase.PAUSED && checkpoint!=null;
            if (token!=ticket) metrics.outcome=RunMetrics.Outcome.CANCELLED;
            else if(run!=null && run.stats().deadline<=System.currentTimeMillis()){
                metrics.outcome=RunMetrics.Outcome.TIMEOUT;
                failed="已到原任务时限。保留输入，请主动重新发起。";
            } else if(!CoachForeground.current(foreground))
                failed="任务因退到后台或锁屏而中断，未自动续发。可重新核对后发送。";
        } finally {
            WeekSessions.BUSY.set(false);
            if(run!=null) metrics.collect(run.stats());
            metrics.elapsedMillis=System.currentTimeMillis()-start;
            if (!suspended && token==ticket && matches(t) && metrics.requests>0) repository.metrics(s,metrics);
            var answer=decision;
            boolean hold=suspended;
            String message=failed;
            main.post(()->{
                if(token!=ticket)return;
                runner=null;
                busy=pausing=false;
                if(!active(t)){
                    // Invalidate the run first. attach preserves the selected date on revocation.
                    cancel();
                    attach(s);
                    status="来源或授权已变化，已丢弃旧结果";
                } else {
                    usage=usageLabel(metrics);
                    trace.ended(hold?"已暂停":answer==null?"未完成":"");
                    progress=trace.details();
                    paused=hold;
                    if(answer==null)forgetGrant();
                    if(hold)status="已暂停。继续时沿用原授权、截止时间和剩余额度。";
                    else {
                        multi=false;
                        checkpoint=null;
                        current=null;
                        status=answer==null?message:"";
                        if(answer==null){
                            retryText=t.question;
                            if(session.preview()!=null)session.blocked=true;
                        }
                        else result=new Result(t,answer,metrics.tools>0);
                    }
                }
                notifyUi();
            });
        }
    }
    private void event(int token,AgentRunner.Event e) {
        main.post(()->{
            if(token!=ticket || !busy)return;
            String step=trace.accept(e);
            if(step==null)return;
            status=step+"…";
            progress=trace.details();
            notifyUi();
        });
    }

    /** Public business events only. Never render arbitrary event text or model deltas. */
    static final class Trace {
        private final List<String> steps=new ArrayList<>();
        private String run, pending;
        private int attempt, sequence, completed;
        boolean expanded;
        void clear(){ begin(null); }
        void begin(String id) {
            steps.clear();
            run=id;
            pending=null;
            attempt=sequence=completed=0;
            expanded=false;
        }
        String details(){ return String.join("\n",steps); }
        String title(){
            return completed==0 ? "执行记录与用量" : "已核对 "+completed+" 项依据";
        }
        private static String label(String name) {
            return switch(name) {
                case "training_overview" -> "训练概况";
                case "entry_history" -> "动作实绩";
                default -> null;
            };
        }
        void ended(String outcome) {
            if(pending!=null) {
                steps.set(steps.size()-1,"本机 · "+label(pending)+" · "+(outcome.isEmpty()?"未核实":outcome));
                pending=null;
            }
        }
        String accept(AgentRunner.Event event) {
            if(run==null || !run.equals(event.taskId()) || event.attempt()<attempt || event.sequence()<=sequence)
                return null;
            attempt=event.attempt();
            sequence=event.sequence();
            String line;
            switch(event.type()){
                case "model.started" -> line="云端 · 第 "+attempt+" 次请求";
                case "model.retry" -> line="云端 · 连接中断，等待重试";
                case "model.correct" -> line="本机 · 未采用无效回复，等待修正";
                case "context.compaction.finished" -> line="本机 · 已整理上下文";
                case "context.resumed" -> line="本机 · 已核对原任务与剩余额度";
                case "tool.started" -> {
                    if(event.text()==null || label(event.text())==null)return null;
                    pending=event.text();
                    line="本机 · 正在查询"+label(pending);
                }
                case "tool.finished" -> {
                    if(pending==null || event.text()==null || !event.text().startsWith(pending+" · "))return null;
                    String safe=event.text().substring(pending.length()+3);
                    String pattern=pending.equals("training_overview") ? "[0-9]{1,10} 场有效训练，[0-9]{1,10} 个工作组" :
                            "[0-4] 场可比训练";
                    if(!safe.matches("近 28 天 · "+pattern+"(（复用）)?"))return null;
                    line="本机 · "+label(pending)+" · "+safe+(safe.startsWith("近 28 天 · 0 场")?"（无样本）":"");
                    steps.set(steps.size()-1,line);
                    pending=null;
                    completed++;
                    return line;
                }
                default -> { return null; }
            }
            steps.add(line);
            return line;
        }
    }
    @Override protected void onCleared(){
        scope=null;
        cancel();
        io.shutdown();
    }
}
