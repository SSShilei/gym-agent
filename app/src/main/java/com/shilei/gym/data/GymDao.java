package com.shilei.gym.data;

import androidx.room.*;
import java.util.List;

@Dao
public interface GymDao {
    @Query("SELECT * FROM records ORDER BY kind,id") List<GymRow> rows();
    @Insert void add(GymRow row);
    @Delete void remove(GymRow row);
    @Query("DELETE FROM work WHERE sessionId=:session") void removeFacts(String session);
    @Insert void addFact(WorkFact fact);
    @Query("SELECT * FROM work WHERE exerciseId=:exercise AND sessionId IN " +
           "(SELECT sessionId FROM work WHERE exerciseId=:exercise AND endedAt>=:since " +
           "GROUP BY sessionId ORDER BY MAX(endedAt) DESC, sessionId LIMIT 4) " +
           "ORDER BY endedAt DESC,sessionId,setId")
    List<WorkFact> recent(String exercise, long since);
}
