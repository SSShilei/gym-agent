package com.shilei.gym.data;

import android.content.Context;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;

@Database(entities = {GymRow.class, WorkFact.class,
        Conversation.ThreadRow.class,
        Conversation.AnswerRow.class,
        Conversation.MessageRow.class,
        Conversation.RunRow.class,
        Conversation.DraftRow.class,
        Conversation.ReceiptRow.class}, version = 2)
public abstract class GymDatabase extends RoomDatabase {
    public static final androidx.room.migration.Migration MIGRATION_1_2 =
            new androidx.room.migration.Migration(1, 2) {
        @Override public void migrate(@androidx.annotation.NonNull androidx.sqlite.db.SupportSQLiteDatabase db) {
            for (String table : new String[] {"coach_sessions", "coach_answers", "coach_messages",
                    "coach_runs", "week_drafts", "week_receipts"}) {
                db.execSQL("CREATE TABLE " + table + " (dataset TEXT NOT NULL, sessionId TEXT NOT NULL,"
                        + " id TEXT NOT NULL, payload TEXT NOT NULL, sequence INTEGER NOT NULL,"
                        + " PRIMARY KEY(dataset,id))");
                String unique = "coach_messages".equals(table) ? "UNIQUE " : "";
                db.execSQL("CREATE " + unique + "INDEX index_" + table
                        + "_dataset_sessionId_sequence ON " + table + "(dataset,sessionId,sequence)");
            }
            db.execSQL("DELETE FROM records WHERE kind = 'local/coachTask'");
        }
    };

    /** Device UI tests inject an in-memory database and must not touch production files or alarms. */
    public boolean persistent() { return "gym.db".equals(getOpenHelper().getDatabaseName()); }
    public abstract GymDao dao();
    private static GymDatabase instance;

    public static synchronized GymDatabase open(Context context) {
        if (instance == null) {
            instance = Room.databaseBuilder(context.getApplicationContext(), GymDatabase.class,
                    "gym.db").addMigrations(MIGRATION_1_2).build();
        }
        return instance;
    }
}
