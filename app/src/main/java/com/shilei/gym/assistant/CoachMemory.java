package com.shilei.gym.assistant;

import android.widget.Toast;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import com.google.android.material.snackbar.Snackbar;
import com.shilei.gym.agent.PreferenceRules;
import com.shilei.gym.agent.WeekSurvey;
import com.shilei.gym.data.GymDatabase;
import com.shilei.gym.data.GymViewModel;
import com.shilei.gym.data.Models;
import com.shilei.gym.data.Models.Local;
import com.shilei.gym.data.Models.Preference;
import com.shilei.gym.data.State;
import com.shilei.gym.security.CloudFragment;
import com.shilei.gym.security.Vault;
import com.shilei.gym.training.Training;
import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** Explicit user statements only. No model call, raw message, conversation write or task checkpoint. */
public final class CoachMemory {
    private CoachMemory() {}
    static final String RECEIPT = "memoryReceipt";
    private static final String LONG_TERM = "(?:以后|今后|往后|长期|从今起)";
    private static final Pattern DURATION = Pattern.compile(LONG_TERM
            + "(?:我)?(工作日|周末|每次|每天|都)(?:每次|每天|都)?(?:训练|锻炼)?"
            + "(?:最多|只练|只有|限制在|控制在|不超过|不超|限时|练)?(半小时|[1-9][0-9]{0,2}分钟)");
    private static final Pattern GOAL = Pattern.compile(LONG_TERM
            + "(?:我)?(?:以|想|目标是|训练目标是|主要练)(提高力量|增肌|建立习惯|保持状态|一般体能)(?:为目标)?");
    private static final Pattern GEAR = Pattern.compile("(?:" + LONG_TERM
            + "|一般|平时)(?:我)?(?:更)?(?:喜欢用|偏好|优先用|优先使用)(哑铃|杠铃|弹力带|壶铃|固定器械|徒手)");
    private static final Pattern EXCLUDE = Pattern.compile(LONG_TERM
            + "(?:都)?(?:不要|别|不再)(?:给我)?(?:安排|做|练)([\\p{IsHan}A-Za-z0-9]{1,32})");

    record Intent(String key, String value, String scope, String once) {
        boolean supported() { return !"exclude".equals(key); }
    }

    /** Temporary constraints, questions, quoted examples and mixed statements stay on the normal task route. */
    static Intent parse(String input) {
        String text = input.replaceAll("\\s+","").replaceFirst("^(?:请)?(?:我)?","").replaceFirst("[。！!]$","");
        var time = DURATION.matcher(text);
        if (time.matches()) {
            String scope = switch (time.group(1)) {
                case "工作日" -> "weekdays";
                case "周末" -> "weekends";
                default -> "all";
            };
            String amount = time.group(2);
            int n = "半小时".equals(amount) ? 30 : Integer.parseInt(amount.substring(0,amount.length()-2));
            if (PreferenceRules.verify(text,new PreferenceRules.Value(scope,n),List.of()).isEmpty()) return null;
            return new Intent("minutes",String.valueOf(n),scope,"今天只有 " + n + " 分钟");
        }
        var goal = GOAL.matcher(text);
        if (goal.matches() && WeekSurvey.Key.GOAL.choices.contains(goal.group(1)))
            return new Intent("goal",goal.group(1),"all","这次以" + goal.group(1) + "为目标");
        var gear = GEAR.matcher(text);
        if (gear.matches()) return new Intent("equipment",gear.group(1),"all","这次优先用" + gear.group(1));
        var exclude = EXCLUDE.matcher(text);
        if (exclude.matches() && !text.matches(".*(?:吗|呢|如何|为什么|可以吗)$"))
        {
            String name=exclude.group(1);
            var hits=Training.exercises(new State()).stream().filter(e->name.equals(e.name))
                    .collect(java.util.stream.Collectors.toList());
            if(hits.size()==1)return exclusion(hits.get(0));
            return new Intent("exclude",name,"all","这次不要安排"+name);
        }
        return null;
    }

    /** Retain only normalized choices in this fragment's RAM. Rejection/dismissal never writes a receipt. */
    public static final class Offers extends ViewModel {
        private record Key(String dataset,long grant,String session,Intent intent,LocalDate day) {}
        private final LinkedHashSet<Key> shown = new LinkedHashSet<>();
        boolean first(String dataset,long grant,String session,Intent intent,Clock clock) {
            var key = new Key(dataset,grant,session,intent,LocalDate.now(clock));
            shown.removeIf(k -> !k.day.equals(key.day) || !k.dataset.equals(dataset) || k.grant != grant);
            if (!shown.add(key)) return false;
            if (shown.size() > 128) shown.remove(shown.iterator().next());
            return true;
        }
    }
    static void clear(Fragment owner) {
        new ViewModelProvider(owner).get(Offers.class).shown.clear();
    }

    private record Previous(String id, long revision, String value, String source, boolean enabled) {}

    record Proposal(String id,String dataset,long version,long grant,String zone,String day,
                    Intent intent,Previous before) {
        private void check(State s,long currentGrant,Clock clock) {
            if (s == null || !dataset.equals(s.dataset) || s.version != version || currentGrant != grant
                    || !zone.equals(clock.getZone().getId()) || !day.equals(LocalDate.now(clock).toString()))
                throw new IllegalStateException("偏好候选已失效，请重新核对");
        }

        Preference preference() {
            Preference p = new Preference();
            p.id = before == null ? id : before.id;
            p.key = intent.key;
            p.scope = intent.scope;
            p.value = intent.value;
            p.fromDay = day;
            p.source = "minutes".equals(p.key) ? "coach" : "manual";
            return p;
        }

        /** Called inside GymRepository.confirm. Replayed receipts never restore deleted values. */
        void apply(State s,long currentGrant,Clock clock) {
            if (dataset.equals(s.dataset) && s.local(RECEIPT,id) != null) return;
            check(s,currentGrant,clock);
            if (!Objects.equals(before,previous(s,intent,day)))
                throw new IllegalStateException("原偏好已变化，请重新核对");
            CloudFragment.remember(s,preference());
            Local receipt = new Local();
            receipt.id = id;
            receipt.kind = RECEIPT;
            s.local.add(receipt);
        }

        /** Only undo our exact revision. The original receipt continues to block stale confirmation. */
        void undo(State s) {
            if (!dataset.equals(s.dataset) || s.local(RECEIPT,id) == null)
                throw new IllegalStateException("原偏好已变化");
            Previous current = previous(s,intent,day);
            if (current == null || !current.id.equals(before == null ? id : before.id)
                    || current.revision != (before == null ? 1 : before.revision + 1)
                    || !current.enabled || !current.value.equals(intent.value))
                throw new IllegalStateException("原偏好已变化，请在设置中查看");
            Preference p = State.require(s.preferences,current.id);
            if (before == null) s.preferences.remove(p);
            else {
                p.value = before.value;
                p.enabled = before.enabled;
                p.source = before.source;
                p.revision++;
            }
        }
    }

    private static Previous previous(State s,Intent intent,String day) {
        for (Preference p : s.preferences) if (intent.key.equals(p.key) && intent.scope.equals(p.scope)
                && day.equals(p.fromDay) && p.untilDay == null)
            return new Previous(p.id,p.revision,p.value,p.source,p.enabled);
        return null;
    }

    static Proposal preview(State s,Intent intent,long grant,Clock clock) {
        if (!intent.supported()) throw new IllegalArgumentException("此偏好仅支持本次使用");
        String day = LocalDate.now(clock).toString();
        return new Proposal(Models.id(),s.dataset,s.version,grant,clock.getZone().getId(),
                day,intent,previous(s,intent,day));
    }

    /** Consume confirmed-intent text before it can become a dialogue turn or an automatic request. */
    static boolean offer(Fragment owner,GymViewModel gym,State seen,ChatViewModel chat,
                         ChatViewModel.Page page,String text,Consumer<String> once) {
        Intent intent = parse(text);
        if (intent == null) return false;
        return propose(owner,gym,seen,chat,page,intent,once);
    }
    private static Intent exclusion(Models.Exercise e) {
        return new Intent("exclude/"+e.id,e.id,"all","这次不要安排"+e.name);
    }
    private static boolean propose(Fragment owner,GymViewModel gym,State seen,ChatViewModel chat,
                                   ChatViewModel.Page page,Intent intent,Consumer<String> once) {
        if (!chat.ownsInput(page) || (page.card() != null && page.card().header().archived)) {
            message(owner,"请在可编辑的会话中设置偏好");
            return true;
        }
        Clock clock = Clock.systemDefaultZone();
        var app = owner.requireContext().getApplicationContext();
        Vault vault = new Vault(app);
        long grant = vault.version();
        var offers = new ViewModelProvider(owner).get(Offers.class);
        if (!offers.first(seen.dataset,grant,page.id(),intent,clock)) {
            message(owner,"本会话已提示过这项偏好，未再次保存");
            return true;
        }
        String day = LocalDate.now(clock).toString();
        Consumer<String> temporary = value -> {
            if (chat.ownsInput(page) && day.equals(LocalDate.now().toString())
                    && clock.getZone().equals(java.time.ZoneId.systemDefault()) && gym.state().getValue() != null
                    && seen.dataset.equals(gym.state().getValue().dataset) && seen.version == gym.state().getValue().version)
                once.accept(value);
            else message(owner,"条件已变化，请重新确认");
        };
        if (!intent.supported()) {
            var pick=new CoachMenu(owner.requireContext(),"想排除哪个内置动作？");
            pick.option("选好后再确认生效范围。已有计划和手动训练不变。",null);
            for(var e:Training.exercises(new State()))
                pick.option(e.name+" · "+e.equipment,()->propose(owner,gym,seen,chat,page,exclusion(e),once));
            pick.option("取消",null);
            show(owner,pick);
            return true;
        }
        Proposal card = preview(seen,intent,grant,clock);
        for (Preference p : seen.preferences) if (p.enabled && intent.key.equals(p.key)
                && intent.value.equals(p.value) && intent.scope.equals(p.scope)
                && p.fromDay.compareTo(day) <= 0 && p.untilDay == null) {
            message(owner,"已有相同的长期偏好，可在设置中修改");
            return true;
        }
        var dialog = new CoachMenu(owner.requireContext(),"长期偏好 · 单独确认");
        String replacement = card.before == null ? "" : "\n将替换同范围、同生效日的旧值 " + card.before.value;
        String effect = intent.key.startsWith("exclude/") ? "用于之后生成的教练日计划和周计划，手动训练不受影响。" :
                "minutes".equals(intent.key) ? "多条限制同时生效时取最短时长。" : "仅在周计划问卷中提示，由你选择。";
        dialog.option(CloudFragment.describe(card.preference()) + "\n来源 · 你刚才的输入\n"
                + day + " 起长期生效" + replacement + "\n" + effect + "不会更改已有计划。",null);
        dialog.option("仅本次使用",() -> temporary.accept(intent.once));
        dialog.option("记住",() -> {
            if (!chat.ownsInput(page)) { message(owner,"会话已变化，请重新核对"); return; }
            gym.confirm(seen,RECEIPT,card.id,s -> {
                if (page.card() != null) {
                    var rows = GymDatabase.open(app).dao().readThreadRow(s.dataset,page.card().id());
                    if (rows.size() != 1 || rows.get(0).sequence != page.card().revision())
                        throw new IllegalStateException("会话已变化，请重新核对");
                } else if ("week".equals(page.mode()) && page.id() != null) {
                    var rows = GymDatabase.open(app).dao().readThreadRow(s.dataset,page.id());
                    if (rows.size() != 1 || DailyThreads.daily(rows.get(0))
                            || CoachTask.JSON.fromJson(rows.get(0).payload,WeekSessions.Header.class).archived)
                        throw new IllegalStateException("会话已变化，请重新核对");
                }
                card.apply(s,vault.version(),Clock.systemDefaultZone());
            },updated -> {
                if (!owner.isAdded() || owner.getView() == null || !owner.isResumed()) return;
                Snackbar.make(owner.requireView(),"已记住，可在设置中停用或删除",Snackbar.LENGTH_LONG)
                        .setAction("撤销",v -> gym.write(updated,card::undo)).show();
            });
        });
        dialog.option("忽略",() -> message(owner,"未保存长期偏好"));
        show(owner,dialog);
        return true;
    }

    private static void show(Fragment owner,CoachMenu sheet) {
        LifecycleOwner view = owner.getViewLifecycleOwner();
        var close = new DefaultLifecycleObserver() {
            @Override public void onDestroy(LifecycleOwner ignored) { sheet.dismiss(); }
        };
        view.getLifecycle().addObserver(close);
        sheet.setOnDismissListener(d -> view.getLifecycle().removeObserver(close));
        sheet.show();
    }

    private static void message(Fragment owner,String text) {
        if (owner.getContext() != null) Toast.makeText(owner.requireContext(),text,Toast.LENGTH_SHORT).show();
    }
}
