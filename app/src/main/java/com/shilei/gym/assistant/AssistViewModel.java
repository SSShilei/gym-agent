package com.shilei.gym.assistant;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import androidx.lifecycle.*;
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
    private volatile boolean pausing;
    private Result result;
    private AssistSession.Scope scope;
    AssistSession session;
    String status="", usage="", progress="", retryText="", receipt="";
    String reviewToOpen;
    CoachFollow.Preview applied, awaitingReceipt;
    boolean busy, paused, multi;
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
        var submitted=awaitingReceipt;
        boolean sameScope=day!=null && scope.grant()==next.grant() && scope.today().equals(next.today())
                && scope.zone().equals(next.zone());
        clear();
        scope=next;
        // Invalidate proposals and focus, but never silently switch to a different training day.
        if(day!=null)session=new AssistSession(next,day);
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
        session=null;
        reviewToOpen=null;
        awaitingReceipt=null;
        applied=null;
        receipt="";
        status=usage=progress=retryText="";
        multi=false;
    }
    void cancel() {
        ticket++;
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
    Result take() { var next=result; result=null; return next; }
    Send suspended() {return paused?current:null;}
    String offer(Send request) {
        if(busy || request==null || !active(request) || paused && request!=current)
            throw new IllegalStateException("任务已变化，请重新核对");
        offered=request;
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
    boolean active(Send t) {
        return session==t.session && session.revision==t.revision && matches(t);
    }
    private boolean matches(Send t) {
        var scope=t.session.scope;
        return vault.enabled() && vault.version()==scope.grant() && vault.model().equals(t.model)
                && scope.zone().equals(ZoneId.systemDefault()) && scope.today().equals(LocalDate.now());
    }
    void start(State state,Send t) {
        if (busy || t==null || t!=offered || !active(t) || !t.session.scope.equals(scope) ||
                !scope.dataset().equals(state.dataset) || scope.version()!=state.version)
            throw new IllegalStateException("数据或授权已变化，请重新核对");
        boolean resume=paused && current==t;
        if(paused && (!resume || checkpoint==null || checkpoint.deadline<=TIMER.now())){
            stop();
            throw new IllegalStateException("暂停任务已失效，请核对输入后重新发送");
        }
        if (!WeekSessions.BUSY.compareAndSet(false,true)) throw new IllegalStateException("上一项任务正在结束，请稍后再试");
        offered=null;
        int token=++ticket;
        if (!resume) checkpoint=null;
        current=t;
        busy=true;
        paused=pausing=false;
        result=null;
        retryText=progress=usage="";
        status=resume?"正在核对原任务的剩余预算…":"正在核对发送范围…";
        notifyUi();
        io.execute(()->run(state,t,token,resume));
    }
    private void run(State s,Send t,int token,boolean resume) {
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
            run=new AssistCoordinator(t.id,binding,t.multi,client.create(t.protocol,t.model),t.protocol,TIMER,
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
            }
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
                    paused=hold;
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
        String step=switch(e.type()){
            case "model.started" -> "正在分析你的要求";
            case "tool.started" -> "正在读取已授权的训练依据";
            case "tool.finished" -> "已核对一项训练依据";
            case "context.compaction.finished" -> "已在本机整理上下文";
            default -> null;
        };
        if(step!=null)main.post(()->{
            if(token!=ticket || !busy)return;
            status=step+"…";
            progress+=(progress.isEmpty()?"":"\n")+step;
            notifyUi();
        });
    }
    @Override protected void onCleared(){
        scope=null;
        cancel();
        io.shutdown();
    }
}
