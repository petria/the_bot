package org.freakz.engine.services.topcounter;

import org.freakz.common.enums.TopCountsEnum;
import org.freakz.common.model.dto.DataValuesModel;
import org.freakz.common.model.stats.LiveCountsSnapshot;
import org.freakz.common.model.stats.LiveCountsSnapshot.LiveCountRow;
import org.freakz.engine.data.service.DataValuesService;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

@Service
public class LiveCountEventService {

  private final DataValuesService dataValuesService;
  private final Map<LiveCountScope, ScopeState> states = new ConcurrentHashMap<>();

  public LiveCountEventService(DataValuesService dataValuesService) {
    this.dataValuesService = dataValuesService;
  }

  public LiveCountsSnapshot getSnapshot(String network, TopCountsEnum counter) {
    ScopeState state = stateFor(network, counter);
    synchronized (state) {
      return buildSnapshot(state.scope);
    }
  }

  public LiveCountsSnapshot publish(String channel, String network, TopCountsEnum counter) {
    ScopeState state = stateFor(network, counter);
    synchronized (state) {
      LiveCountsSnapshot snapshot = buildSnapshot(state.scope);
      for (Consumer<LiveCountsSnapshot> subscriber : List.copyOf(state.subscribers)) {
        try {
          subscriber.accept(snapshot);
        } catch (RuntimeException e) {
          state.subscribers.remove(subscriber);
        }
      }
      return snapshot;
    }
  }

  public LiveCountSubscription subscribe(
      String network,
      TopCountsEnum counter,
      Consumer<LiveCountsSnapshot> subscriber) {
    if (subscriber == null) {
      throw new IllegalArgumentException("A live count subscriber is required");
    }
    ScopeState state = stateFor(network, counter);
    synchronized (state) {
      LiveCountsSnapshot current = buildSnapshot(state.scope);
      state.subscribers.add(subscriber);
      try {
        subscriber.accept(current);
      } catch (RuntimeException e) {
        state.subscribers.remove(subscriber);
      }
    }
    return new LiveCountSubscription(() -> {
      synchronized (state) {
        state.subscribers.remove(subscriber);
      }
    });
  }

  private ScopeState stateFor(String network, TopCountsEnum counter) {
    LiveCountScope scope = new LiveCountScope(network, counter);
    return states.computeIfAbsent(scope, ignored -> new ScopeState(scope));
  }

  private LiveCountsSnapshot buildSnapshot(LiveCountScope scope) {
    List<DataValuesModel> storedValues =
        dataValuesService.getDataValuesAscForNetwork(
            scope.network(), scope.counter().getKeyName());
    List<DataValuesModel> values =
        storedValues == null ? new ArrayList<>() : new ArrayList<>(storedValues);
    values.sort(Comparator
        .comparingInt((DataValuesModel value) -> countOf(value))
        .reversed()
        .thenComparing(
            value -> value.getNick() == null ? "" : value.getNick(),
            String.CASE_INSENSITIVE_ORDER));

    List<LiveCountRow> rows = new ArrayList<>();
    long totalCount = 0;
    int rank = 1;
    for (DataValuesModel value : values) {
      int count = countOf(value);
      totalCount += count;
      rows.add(new LiveCountRow(rank++, value.getNick(), count));
    }
    return new LiveCountsSnapshot(
        scope.network(),
        scope.counter().getKeyName(),
        scope.counter().getName(),
        totalCount,
        rows.size(),
        rows,
        Instant.now());
  }

  private static int countOf(DataValuesModel value) {
    try {
      return Integer.parseInt(value.getValue());
    } catch (NumberFormatException | NullPointerException e) {
      return 0;
    }
  }

  private static String normalize(String value) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException("Live count network is required");
    }
    return value.trim().toLowerCase(Locale.ROOT);
  }

  private record LiveCountScope(String network, TopCountsEnum counter) {
    private LiveCountScope {
      network = normalize(network);
      counter = Objects.requireNonNull(counter, "counter");
    }
  }

  private static class ScopeState {
    private final LiveCountScope scope;
    private final List<Consumer<LiveCountsSnapshot>> subscribers = new ArrayList<>();

    private ScopeState(LiveCountScope scope) {
      this.scope = scope;
    }
  }

  public record LiveCountSubscription(Runnable closeAction) implements AutoCloseable {
    @Override
    public void close() {
      closeAction.run();
    }
  }
}
