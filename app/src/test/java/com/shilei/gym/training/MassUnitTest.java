package com.shilei.gym.training;

import static com.shilei.gym.training.MassUnit.*;
import static org.junit.Assert.*;

import com.shilei.gym.backup.BackupCodec;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.Test;

public class MassUnitTest {
    @Test public void fractionalInputIsNotAUniversalHalfStep() {
        assertEquals(500,KG.parse("0.5"));
        assertEquals(2500,KG.parse("2.5"));
        assertEquals(250,KG.parse(".25"));
        assertEquals(1250,KG.parse("1,25"));
        assertEquals(227,LB.parse(".5"));
        assertEquals(1134,LB.parse("2.5"));
        assertEquals("1",LB.format(LB.parse("1")));
        assertEquals("1.25",LB.format(LB.parse("1.25")));
        assertEquals(61235,LB.parse("135"));
        assertEquals("61.235",LB.convert("135"));
        assertEquals("132.277",KG.convert("60"));
        assertEquals("132.28 lb",LB.label(60000));
        assertEquals("132.277 lb",LB.preciseLabel(60000));
        assertEquals("2.501 kg",KG.mark("2.501 kg").display());
        assertEquals(0,LB.parse("0"));
        assertEquals("",KG.edit(null));
        for (String invalid : new String[]{"", ".", "1.", "-0.5", "5.0001", "5e2", "5000.001", "NaN"})
            assertThrows(IllegalArgumentException.class,() -> KG.parse(invalid));
        assertThrows(IllegalArgumentException.class,() -> LB.parse("0.001"));
        assertEquals(2500,LB.mark("2.5 公斤").grams());
        assertEquals(1134,KG.mark("2.5 LBS").grams());
    }

    @Test public void everyEditorRoundTripsWithoutChangingStoredGrams() {
        for (int initial : new int[]{1,227,500,1134,1250,20412,60000,61235,72500,4999999,5000000}) {
            int value=initial;
            for (int i=0;i<100;i++) {
                MassUnit unit=i%2==0?LB:KG;
                value=unit.parse(unit.edit(value));
            }
            assertEquals(initial,value);
        }
    }

    @Test public void incrementsUseTheMarkingAndNeverAccumulateRounding() {
        Profile p=Training.profile(new State());
        Gear g=TrainingChecks.gear(p,"杠铃");
        g.levels.clear();
        g.minGrams=500;
        g.stepGrams=2500;
        assertFalse(GearWeights.allowed(g,2500));
        assertTrue(GearWeights.allowed(g,3000));
        assertEquals(3000,(int)Equipment.step(p,g.name,500,1));
        g.minGrams=LB.parse("45");
        g.minMilliLb=45000;
        g.stepGrams=LB.parse("2.5");
        g.stepMilliLb=2500;
        Integer current=g.minGrams;
        for(int i=1;i<=80;i++) {
            int previous=current;
            current=Equipment.step(p,g.name,current,1);
            assertEquals(LB.parse(String.valueOf(45+2.5*i)),(int)current);
            assertEquals(previous,(int)Equipment.step(p,g.name,current,-1));
            assertTrue(GearWeights.allowed(g,current));
            assertEquals(previous,Training.snap(g,current-1));
        }
        g.levels=List.of(30000,50000);
        assertEquals(50000,(int)Equipment.step(p,g.name,30000,1));
        assertFalse(GearWeights.allowed(g,40000));
    }

    @Test public void platesFreezeAtTheRoundedTotalAndSurviveBackup() throws Exception {
        State s=new State();
        Venue venue=new Venue();
        venue.name="测试场地";
        venue.profile=Training.profile(s);
        venue.barGrams=LB.parse("45");
        venue.barMilliLb=45000;
        venue.plates.put(20412,2);
        venue.plateMilliLb=Map.of(20412,45000);
        venue.plates.put(5000,2);
        Equipment.save(s,venue);
        Equipment.activate(s,venue.id);
        assertEquals(Map.of(20412,1),Equipment.plates(venue,61235).eachSide());
        assertTrue(Equipment.plates(venue,71235).exact());
        assertFalse(Equipment.plates(venue,61236).exact());
        assertEquals(Integer.valueOf(61235),Equipment.plates(venue,61236).lower());
        byte[] backup=BackupCodec.encode(s);
        State restored=BackupCodec.decode(new ByteArrayInputStream(backup));
        assertTrue(Equipment.plates(Equipment.current(restored),61235).exact());
        var frozen=TrainingChecks.gear(Equipment.reachable(restored),"杠铃");
        assertTrue(frozen.levels.contains(61235));
        assertFalse(frozen.levels.contains(61236));
        String json=new String(backup,StandardCharsets.UTF_8);
        assertThrows(IOException.class,() -> decode(json.replace("\"barMilliLb\":45000","\"barMilliLb\":44000")));
        assertThrows(IOException.class,() -> decode(json.replace("\"format\":3","\"format\":2")));
    }

    private State decode(String json) throws IOException {
        return BackupCodec.decode(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    @Test public void versionTwoMetricEquipmentKeepsExactGrams() throws Exception {
        State s=new State();
        Venue venue=new Venue();
        venue.name="旧公制";
        venue.profile=Training.profile(s);
        venue.plates.put(20000,2);
        Equipment.save(s,venue);
        String json=new String(BackupCodec.encode(s),StandardCharsets.UTF_8);
        State restored=decode(json.replace("\"format\":3","\"format\":2"));
        assertNull(restored.venues.get(0).barMilliLb);
        assertTrue(Equipment.plates(restored.venues.get(0),60000).exact());
    }
}
