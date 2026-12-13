package com.shilei.gym.data;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import androidx.annotation.NonNull;
import androidx.lifecycle.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public final class GymViewModel extends AndroidViewModel {
    private final MutableLiveData<State> data = new MutableLiveData<>();
    private final MutableLiveData<String> errors = new MutableLiveData<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final GymRepository repository;
    private volatile boolean closed;

    public GymViewModel(@NonNull Application app) {
        super(app);
        repository = new GymRepository(GymDatabase.open(app));
        refresh();
    }
    public LiveData<State> state() { return data; }
    public LiveData<String> errors() { return errors; }
    public void consumeError() { errors.setValue(null); }
    public void refresh() { execute(repository::read, null); }
    public void write(State seen, Consumer<State> command) { write(seen, command, null); }
    public void write(State seen, Consumer<State> command, Consumer<State> success) {
        execute(() -> repository.write(seen, command), success);
    }
    public void replace(State seen, State replacement, Consumer<State> success) {
        execute(() -> {
            if (replacement.importSeal == null) throw new IllegalStateException("请重新选择并验证备份");
            State restored = repository.replace(seen, replacement);
            com.shilei.gym.media.PrivateMedia.collect(getApplication());
            return restored;
        }, success);
    }
    public void confirm(State seen, String kind, String id, Consumer<State> command, Consumer<State> success) {
        execute(() -> repository.confirm(seen, kind, id, command), success);
    }
    public void decideTargets(State seen,com.shilei.gym.training.LocalChanges.Preview preview,
                              java.util.Set<String> selected,boolean decline,String id,Consumer<State> success) {
        if(decline) execute(() -> repository.declineTargets(seen,preview,id),success);
        else confirm(seen,com.shilei.gym.training.LocalChanges.KIND,id,s ->
                com.shilei.gym.training.LocalChanges.decide(s,preview,selected,false,id,
                        java.time.Clock.systemDefaultZone()),success);
    }
    private void execute(java.util.concurrent.Callable<State> action, Consumer<State> success) {
        if (closed) return;
        worker.execute(() -> {
            try {
                State snapshot = action.call();
                // An activity may already be stopped when the completion transaction commits.
                com.shilei.gym.reminder.Reminders.sync(getApplication(), snapshot);
                main.post(() -> {
                    if (closed) return;
                    data.setValue(snapshot);
                    if (success != null) success.accept(snapshot);
                });
            } catch (Exception e) {
                String message = e instanceof IllegalArgumentException || e instanceof IllegalStateException
                        ? e.getMessage() : null;
                errors.postValue(message != null && message.matches("[\\p{IsHan}].{0,110}")
                        ? message : "操作失败，原有记录已保留");
                try {
                    State latest = repository.read();
                    main.post(() -> { if (!closed) data.setValue(latest); });
                } catch (RuntimeException unavailable) {
                    errors.postValue("无法读取本地记录，请检查可用空间后重试");
                }
            }
        });
    }
    @Override protected void onCleared() {
        closed = true;
        worker.shutdown();
    }
}
