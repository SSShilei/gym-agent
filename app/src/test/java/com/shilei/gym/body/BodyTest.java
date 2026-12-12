package com.shilei.gym.body;

import com.shilei.gym.data.Models.Measurement;
import com.shilei.gym.data.State;
import java.math.BigDecimal;
import org.junit.Test;
import static org.junit.Assert.*;

public class BodyTest {
    private final State state = new State();

    @Test public void trendKeepsLastMeasurementInOriginalDayAndZone() {
        Measurement first = Body.create("体重", "2026-01-01", new BigDecimal("70.125"), 1);
        first.zone = "Asia/Shanghai";
        Measurement last = Body.create("体重", first.day, new BigDecimal("70.8"), 2);
        last.zone = "Europe/Paris";
        Body.save(state, last);
        Body.save(state, first);
        Body.save(state, Body.create("体重", "2026-01-03", new BigDecimal("70"), 3));
        assertEquals(70125, first.value);
        assertEquals(3, Body.history(state, "体重").size());
        assertEquals(2, Body.trend(state, "体重").size());
        assertEquals(last.id, Body.trend(state, "体重").get(0).id);
        Body.delete(state, last.id, 1);
        assertEquals(first.zone, Body.trend(state, "体重").get(0).zone);
        Body.validateBackup(state);
    }

    @Test public void correctionChecksRevisionAndPrecision() {
        Measurement waist = Body.create("腰围", "2026-12-31", new BigDecimal("83.1"), 4);
        Body.save(state, waist);
        assertEquals(831, waist.value);
        Body.setValue(waist, new BigDecimal("82.5"));
        Body.save(state, waist);
        assertThrows(IllegalStateException.class, () -> Body.save(state, waist));
        assertThrows(IllegalArgumentException.class, () -> Body.setValue(waist, new BigDecimal("81.05")));
        assertEquals(825, Body.history(state, "腰围").get(0).value);
        state.measurements.add(waist);
        assertThrows(IllegalArgumentException.class, () -> Body.validateBackup(state));
    }
}
