package org.freakz.common.model.stats;

import java.time.Instant;
import java.util.List;

public record LiveCountsSnapshot(
    String network,
    String counterKey,
    String counterName,
    long totalCount,
    int nickCount,
    List<LiveCountRow> rows,
    Instant updatedAt) {

  public LiveCountsSnapshot {
    rows = rows == null ? List.of() : List.copyOf(rows);
  }

  public record LiveCountRow(int rank, String nick, int value) {
  }
}
