package com.shilei.gym.data;

import android.content.Context;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;

@Database(entities = {GymRow.class, WorkFact.class}, version = 1)
public abstract class GymDatabase extends RoomDatabase {
    public abstract GymDao dao();
    private static GymDatabase instance;

    public static synchronized GymDatabase open(Context context) {
        if (instance == null) {
            instance = Room.databaseBuilder(context.getApplicationContext(), GymDatabase.class,
                    "gym.db").build();
        }
        return instance;
    }
}
