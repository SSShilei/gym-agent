package com.shilei.gym.ui;

import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import com.shilei.gym.data.State;
import com.shilei.gym.stats.TrainingStats;
import com.shilei.gym.stats.TrainingStats.*;
import java.time.LocalDate;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Distinct query and snapshot identities prevent late chart results from replacing corrections. */
public final class HistoryModel extends ViewModel {
    enum Tab { OVERVIEW, CALENDAR, EXERCISE, REPORT }
    record Query(String dataset, long version, Period period, LocalDate date, LocalDate today, com.shilei.gym.training.MassUnit unit) {}
    record Data(Query request, Range range, Report current, Report prior, java.util.List<Bucket> buckets) {}
    final MutableLiveData<Data> result = new MutableLiveData<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile Query active;
    Tab tab = Tab.OVERVIEW;
    boolean four, shortcuts;
    String filter;
    Period period = Period.FOUR;
    String selected;
    boolean strength, allDays;

    Data request(State state, LocalDate day) {
        Period requested = switch (tab) {
            case CALENDAR -> Period.MONTH;
            case OVERVIEW -> four ? Period.FOUR : Period.SEVEN;
            default -> period;
        };
        LocalDate today = LocalDate.now();
        if (active != null && !active.dataset().equals(state.dataset)) {
            selected = null;
            filter = null;
        }
        Query query = new Query(state.dataset, state.version, requested, day, today, Units.training());
        if (!query.equals(active)) {
            active = query;
            worker.execute(() -> {
                if (!query.equals(active)) return;
                Range range = requested.range(day);
                String cutoff = (day.isAfter(today) ? today : day).toString();
                Report current = TrainingStats.report(state, range, cutoff, null, query.unit());
                if (!query.equals(active)) return;
                Report previous = requested == Period.ALL ? null : TrainingStats.report(state,
                        requested.range(requested.move(day, -1)), cutoff);
                if (query.equals(active)) result.postValue(new Data(query, range, current, previous,
                        TrainingStats.buckets(current,day,requested == Period.FOUR)));
            });
        }
        Data value = result.getValue();
        return value != null && value.request.equals(query) ? value : null;
    }

    @Override protected void onCleared() { active = null; worker.shutdown(); }
}
