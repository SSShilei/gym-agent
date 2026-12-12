package com.shilei.gym.assistant;

import static org.junit.Assert.*;
import com.shilei.gym.agent.AgentRunner;
import com.shilei.gym.data.*;
import com.shilei.gym.training.Training;
import org.junit.Test;

public class InsightsTest {
    @Test public void excludesCustomAndPrivateDataAndRejectsUnlistedSuggestions() {
        State state = new State();
        Models.Exercise custom = Training.exercises(state).get(0);
        custom.id = Models.id();
        custom.name = "private";
        custom.muscle = "胸部";
        Training.saveExercise(state, custom);
        Models.Entry target = Training.entry(state, "bench-press", 3, 60000, 10, 60);
        target.name = "private";
        target.sets.get(0).note = "private";
        var scope = Insights.choices(state, target);
        assertFalse(scope.facts().contains("private"));
        assertTrue(Insights.decode(scope, "1|同肌群").startsWith(scope.choices().get(0).name));
        assertThrows(AgentRunner.Invalid.class, () -> Insights.decode(scope, "6|同计量"));
        assertThrows(AgentRunner.Invalid.class, () -> Insights.decode(scope, "1|新增另一个动作"));
        assertThrows(IllegalArgumentException.class, () ->
                Insights.choices(state, Training.entry(state, custom.id, 1, null, 10, 0)));
    }
}
