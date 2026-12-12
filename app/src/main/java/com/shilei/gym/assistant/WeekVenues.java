package com.shilei.gym.assistant;

import static com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import com.shilei.gym.training.Training;
import java.util.*;

/** Ephemeral training views. Only the transaction's plan collections are shared for Training.applyPlan.
 * No global venue change, profile write, or private venue name goes to the model. */
final class WeekVenues {
    private WeekVenues() {}
    static final String PREFIX = "venue:";
    static String name(State state, String value) {
        if (value == null || value.isEmpty()) return "当前场地";
        if ("徒手".equals(value)) return "居家徒手";
        for (Venue v : state.venues) if ((PREFIX + v.id).equals(value)) return v.name;
        return "场地已失效，请重新选择";
    }
    static String current(State source) {
        for (Venue v : source.venues) if (v.active) return PREFIX + v.id;
        return "";
    }
    static Set<String> available(State source) {
        Set<String> names = new LinkedHashSet<>();
        for (Exercise x : Training.exercises(new State())) names.add(x.equipment);
        Set<String> result = new LinkedHashSet<>();
        for (Gear gear : Training.profile(source).gear)
            if (gear.enabled && names.contains(gear.name)) result.add(gear.name);
        for (Venue venue : source.venues) for (Gear gear : venue.profile.gear)
            if (gear.enabled && names.contains(gear.name)) result.add(gear.name);
        return result;
    }

    static State at(State source, String venueId) {
        if (venueId == null) return source;
        Venue venue = State.require(source.venues, venueId);
        if (venue.active) return source;
        State local = new State();
        local.exercises = source.exercises;
        local.plans = source.plans;
        local.restDays = source.restDays;
        local.profiles.add(venue.profile);
        Venue active = CoachTask.JSON.fromJson(CoachTask.JSON.toJson(venue), Venue.class);
        active.active = true;
        local.venues.add(active);
        return local;
    }
}
