package com.shilei.gym.data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Detached aggregates. Only a repository transaction may publish a modified copy. */
public final class Models {
    private Models() {}
    public static String id() { return UUID.randomUUID().toString(); }

    public abstract static class Item {
        public String id = Models.id();
        public long revision = 1;
    }

    public enum Load { TOTAL, EACH, EXTRA, ASSISTED, BODY }
    public enum Status { PENDING, DONE, SKIPPED }
    public enum Phase { ACTIVE, COMPLETED, ABANDONED }

    public static final class Exercise extends Item {
        public String name, aliases = "", muscle, equipment, instructions = "";
        public Load load;
        public boolean timed, enabled = true;
    }

    public static final class Gear {
        public String name;
        public boolean enabled = true;
        public int minGrams, stepGrams;
        // Optional nameplate values in thousandths of a pound. Null means exact metric grams.
        public Integer minMilliLb, stepMilliLb;
        public java.util.Map<Integer,Integer> levelMilliLb;
        public List<Integer> levels = new ArrayList<>();
    }

    public static final class Profile extends Item {
        public List<Gear> gear = new ArrayList<>();
        public List<Integer> warmupPercent = new ArrayList<>();
        public int secondsPerRep = 3, switchSeconds = 45;
    }

    public static final class SetRow extends Item {
        public String sourceId, dropId, effortScale, note;
        public Integer minCount, maxCount, effortHalf; // original value × 2, RIR >5 uses 11
        public Boolean withdrawn;
        public boolean warmup, automatic, edited;
        /** Count is seconds iff the parent entry is timed. Grams are null when unknown or BODY. */
        public Integer grams, count, actualGrams, actualCount;
        public int restSeconds = 90;
        public Status status = Status.PENDING;
        public long completedAt;
    }

    public static final class Entry extends Item {
        public String exerciseId, sourceId, name, equipment, slotId, supersetId, progression, targetScale;
        public Integer targetHalf;
        public Boolean warmupEnabled;
        public List<String> alternatives;
        public Load load;
        public boolean timed;
        public List<SetRow> sets = new ArrayList<>();
    }

    public static final class Plan extends Item {
        public String day, source = "manual", title, templateId, scheduleId, rotationSlotId, venueId;
        public Boolean rotationConsumed;
        public List<Entry> entries = new ArrayList<>();
    }

    public static final class Rest {
        public String setId;
        public long wallEnd, elapsedEnd;
        public int boot, seconds;
    }

    public static final class Session extends Item {
        public String day, zone;
        public long startedAt, endedAt;
        public Phase phase = Phase.ACTIVE;
        public Plan snapshot;
        public String focusEntryId, focusSetId, lastSetId, note;
        public Long undoRevision, timerVersion, reorderRevision;
        public Profile frozenProfile;
        public List<Entry> entries = new ArrayList<>();
        public Rest rest;
    }

    public static final class Measurement extends Item {
        public String metric, day, zone;
        public int value; // g or mm
        public long measuredAt;
    }

    public static final class Food extends Item {
        public String name, state = "", unit = "g", energyUnit = "kcal", source = "manual", fdcId;
        public BigDecimal basis, energy, gramsPerServing, gramsPerMl, protein, carbs, fat;
        public String recipeId;
        public Long recipeRevision;
    }

    public static final class Portion extends Item {
        public Food food;
        public BigDecimal amount;
        public String unit, method = "manual";
        public boolean estimated;
    }

    public static final class Meal extends Item {
        public String day, zone, type;
        public boolean whole;
        public List<Portion> portions = new ArrayList<>();
    }

    public static final class Preference extends Item {
        public String key, value, scope, fromDay, untilDay, source;
        public boolean enabled = true;
    }

    public static final class Template extends Item {
        public String name, venueId;
        public List<Entry> entries = new ArrayList<>();
    }

    public static final class Slot extends Item {
        public String templateId;
        public int percent = 100;
    }

    public static final class Schedule extends Item {
        public String name, startDay, endDay, mode;
        public boolean enabled;
        public int pointer;
        public List<Slot> slots = new ArrayList<>();
    }

    public static final class RestDay extends Item { public String day; }

    public static final class Venue extends Item {
        public String name;
        public Profile profile;
        public boolean active;
        public int barGrams = 20000;
        public Integer barMilliLb;
        public java.util.Map<Integer,Integer> plateMilliLb;
        public java.util.Map<Integer,Integer> plates = new java.util.LinkedHashMap<>();
    }

    public static final class Split extends Item {
        public List<String> selected = new ArrayList<>();
        public List<Entry> targets = new ArrayList<>();
    }

    public static final class Favorite extends Item { public String exerciseId; }

    public static final class Goal extends Item {
        public String day;
        public Integer weightGrams;
        public Integer waistMillimeters;
        public BigDecimal kcal, protein, carbs, fat;
    }

    public static final class Recipe extends Item {
        public String name;
        public BigDecimal servings, finishedGrams;
        public List<Portion> ingredients = new ArrayList<>();
    }

    public static final class Barcode extends Item { public String code, foodId; }

    /** Local-only metadata. Never included in replacement backups. */
    public static final class Local extends Item {
        public String kind, day, payload;
        public long expiresAt;
    }
}
