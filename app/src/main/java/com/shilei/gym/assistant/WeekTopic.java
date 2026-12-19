package com.shilei.gym.assistant;

import static com.shilei.gym.assistant.WeekPlanner.check;
import com.shilei.gym.assistant.WeekPlanner.Draft;
import java.util.*;

/** Fragment-scoped only. A fresh session, draft, authorization or dataset invalidates pending replies. */
public final class WeekTopic extends androidx.lifecycle.ViewModel {
    private record Key(String dataset, String session, long sequence, String draft, long version, long consent) {
        static Key of(WeekSessions.View v) {
            return new Key(v.dataset(), v.id(), v.revision(), v.draft().id, v.draft().preview, v.draft().consent);
        }
    }
    private Key key;
    private String saving;
    long focusVersion, assistanceGrant;
    int day = -1;
    String entryId;
    Draft proposed, previous;
    WeekFollowUp.Choices choices;
    final Set<Integer> touched = new LinkedHashSet<>();
    String question, answer;
    WeekFollowUp.Request waiting;
    boolean closed;

    void clear() {
        focusVersion++;
        assistanceGrant = 0;
        key = null;
        saving = null;
        day = -1;
        entryId = null;
        proposed = previous = null;
        choices = null;
        touched.clear();
        question = answer = null;
        waiting = null;
        closed = false;
    }

    void bind(WeekSessions.View v) {
        if (v == null || v.draft() == null || v.draft().applied || v.header().archived
                || !"待确认".equals(v.header().status)) {
            clear();
            return;
        }
        Key next = Key.of(v);
        if (next.equals(key)) return;
        boolean own = key != null && key.dataset.equals(next.dataset) && key.session.equals(next.session)
                && (key.consent == next.consent || key.consent == 0 && next.consent == assistanceGrant)
                && next.draft.equals(saving) && key.draft.equals(v.draft().parentId);
        int keepDay = own && day >= 0 && v.draft().selected.contains(day)
                && v.draft().plans[day] != null ? day : -1;
        String keepEntry = keepDay >= 0 && v.draft().plans[keepDay].entries.stream()
                .anyMatch(entry -> entry.id.equals(entryId)) ? entryId : null;
        clear();
        key = next;
        day = keepDay;
        entryId = keepEntry;
    }

    void require(WeekSessions.View v) {
        check(v != null && v.draft() != null && Key.of(v).equals(key)
                && !v.draft().applied && !v.header().archived && "待确认".equals(v.header().status),
                "讨论对象已更新，请重新选择");
    }

    void focus(int index, String id) {
        focusVersion++;
        closed = false;
        day = index;
        entryId = id;
        choices = null;
        waiting = null;
        question = null;
        answer = null;
    }

    Draft current(Draft source) { return proposed == null ? source : proposed; }
    boolean pending() { return proposed != null || choices != null || question != null; }
    void stage(Draft source, Draft next, int index, String id) {
        check(current(source).id.equals(next.parentId), "草案已变化，请重新核对");
        previous = current(source);
        proposed = next;
        touched.add(index);
        focus(index,next.plans[index] != null && next.plans[index].entries.stream()
                .anyMatch(entry -> entry.id.equals(id)) ? id : null);
    }
    void saving(Draft next, int index) {
        saving = next.id;
        if (day != index) entryId = null;
        day = index;
    }
    Draft parent(WeekSessions.View v) {
        require(v);
        if (proposed != null) return previous;
        Draft d = v.draft();
        for (Draft candidate : v.versions())
            if (candidate.id.equals(d.parentId) && candidate.consent == d.consent
                    && candidate.answers == d.answers && !candidate.applied) return candidate;
        throw new IllegalArgumentException("没有可复用的有效上版，请指定修改");
    }
    Draft confirmation(WeekSessions.View v, WeekPlanner planner) {
        require(v);
        Draft d = v.draft();
        check(proposed != null && !touched.isEmpty() && choices == null && question == null, "请重新核对修改");
        planner.current(d);
        for (int index : touched) new WeekDraftEdit(planner,d,index);
        planner.validate(proposed);
        // Interim steps are not persisted versions. Rebase the complete reviewed batch onto the actual parent.
        Draft next = WeekPlanner.derive(proposed);
        next.parentId = d.id;
        next.preview = d.preview + 1;
        return next;
    }
}
