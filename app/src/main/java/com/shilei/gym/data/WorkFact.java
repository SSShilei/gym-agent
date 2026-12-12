package com.shilei.gym.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/** Rebuilt in the same transaction as its completed session. No body weight or notes. */
@Entity(tableName = "work", indices = {@Index(value = {"exerciseId", "endedAt"}), @Index("sessionId")})
public final class WorkFact {
    @PrimaryKey @NonNull public String setId = "";
    public String sessionId, exerciseId, load;
    public boolean timed;
    public long endedAt, revision;
    public int count;
    public Integer grams;
}
