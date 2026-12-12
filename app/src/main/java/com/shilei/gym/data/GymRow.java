package com.shilei.gym.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;

@Entity(tableName = "records", primaryKeys = {"kind", "id"},
        indices = {@Index(value = "slot", unique = true), @Index(value = {"kind", "day"})})
public final class GymRow {
    @NonNull public String kind = "";
    @NonNull public String id = "";
    @NonNull public String json = "";
    public String day, slot;
}
