package com.shilei.gym.ui;

import com.shilei.gym.data.State;
import java.time.*;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Captures local calendar meaning at preview. Re-read the zone inside each Room write. */
record PlanDate(LocalDate today, ZoneId zone) {
    static PlanDate at(Clock clock) { return new PlanDate(LocalDate.now(clock),clock.getZone()); }
    static PlanDate now() { return at(Clock.systemDefaultZone()); }

    void check(Clock clock, String... days) {
        PlanDate current=at(clock);
        if (!equals(current)) throw new IllegalArgumentException("日期或时区已变化，请重新预览");
        for (String day:days) if (LocalDate.parse(day).isBefore(current.today))
            throw new IllegalArgumentException("过去的日期只读，请选择今天或未来日期");
    }

    Consumer<State> guard(Consumer<State> action,String... days) {
        return guard(Clock::systemDefaultZone,action,days);
    }

    Consumer<State> guard(Supplier<Clock> clock,Consumer<State> action,String... days) {
        return state -> {
            check(clock.get(),days);
            action.accept(state);
        };
    }
}
