package com.shilei.gym.assistant;

import com.shilei.gym.data.Models.Entry;
import com.shilei.gym.data.Models.Plan;
import org.junit.Test;

import static org.junit.Assert.*;

public class DraftInstructionTest {
    private final Plan plan=new Plan();
    private Entry add(String name) {
        Entry e=new Entry();
        e.name=name;
        plan.entries.add(e);
        return e;
    }
    @Test public void exactNameAndPositionAreScopedToOneEntry() {
        Entry first=add("俯卧撑");
        assertEquals(new DraftInstruction(first.id,4,null,null),DraftInstruction.parse(plan,"俯卧撑改成4组"));
        Entry second=add("俯卧撑");
        assertThrows(IllegalArgumentException.class,()->DraftInstruction.parse(plan,"俯卧撑改成4组"));
        assertEquals(new DraftInstruction(second.id,null,8,null),DraftInstruction.parse(plan,"第2项改为8次"));
        assertEquals(new DraftInstruction(second.id,null,8,null),DraftInstruction.parse(plan,"第二个动作改为8次"));
        assertThrows(IllegalArgumentException.class,()->DraftInstruction.parse(plan,"第3项改为8次"));
        assertTrue(second.sets.isEmpty());
    }
    @Test public void restIsExplicitAndDoesNotRewriteTimer() {
        Entry e=add("平板支撑");
        e.timed=true;
        assertNull(DraftInstruction.parse(plan,"平板支撑调到60秒"));
        assertThrows(IllegalArgumentException.class,()->DraftInstruction.parse(plan,"平板支撑调到6次"));
        assertEquals(new DraftInstruction(e.id,null,null,0),DraftInstruction.parse(plan,"平板支撑休息调到0秒"));
        assertEquals(new DraftInstruction(null,null,null,90),DraftInstruction.parse(plan,"休息改为90秒"));
    }
    @Test public void cannotSilentlyApplyFragmentsOrInvalidNumbers() {
        add("卧推");
        assertNull(DraftInstruction.parse(plan,"卧推改成4组合适吗"));
        assertNull(DraftInstruction.parse(plan,"卧推改成4组每组8次"));
        assertThrows(IllegalArgumentException.class,()->DraftInstruction.parse(plan,"卧推改成0组"));
        assertThrows(IllegalArgumentException.class,()->DraftInstruction.parse(plan,"休息改成3601秒"));
        assertThrows(IllegalArgumentException.class,()->DraftInstruction.parse(plan,"不要把卧推改成3组"));
    }
}
