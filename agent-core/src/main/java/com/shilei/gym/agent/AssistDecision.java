package com.shilei.gym.agent;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** A complete, non-writing model decision. References are local to the frozen turn. */
public record AssistDecision(Kind kind, String text, String ref, String value, String unit,
                             int minutes, List<Edit> edits, List<String> keep, boolean planOnly) {
    public AssistDecision(Kind kind, String text, String ref, String value, String unit,
                          int minutes, List<Edit> edits, List<String> keep) {
        this(kind,text,ref,value,unit,minutes,edits,keep,false);
    }
    public enum Kind {
        ANSWER, QUESTION, INFEASIBLE, CONVERT, SELECT, EDIT, SHORTEN, OVERVIEW, TREND, WEEK, PREVIOUS, RETRY, PLAN_ONLY
    }

    public record Edit(String ref, Integer sets, Integer reps, Integer rest) {
        public Edit {
            if (ref == null || ref.isBlank() || sets == null && reps == null && rest == null)
                throw new AgentRunner.Invalid();
        }
    }

    public AssistDecision {
        if (kind == null) throw new AgentRunner.Invalid();
        text = Objects.toString(text, "");
        ref = Objects.toString(ref, "");
        value = Objects.toString(value, "");
        unit = Objects.toString(unit, "");
        edits = edits == null ? List.of() : List.copyOf(edits);
        keep = keep == null ? List.of() : List.copyOf(keep);
        // Reject the entire compound action, even when just one clause conflicts.
        Set<String> bound = new HashSet<>();
        for (String key : keep)
            if (key.isBlank() || !bound.add(key)) throw new AgentRunner.Invalid();
        for (Edit edit : edits)
            if (!bound.add(edit.ref())) throw new AgentRunner.Invalid();
    }
}
