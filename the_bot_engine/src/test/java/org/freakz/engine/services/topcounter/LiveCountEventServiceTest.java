package org.freakz.engine.services.topcounter;

import org.freakz.common.enums.TopCountsEnum;
import org.freakz.common.model.dto.DataValuesModel;
import org.freakz.common.model.stats.LiveCountsSnapshot;
import org.freakz.engine.data.service.DataValuesService;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LiveCountEventServiceTest {

  @Test
  void buildsNormalizedRankedSnapshotWithTotals() {
    DataValuesService dataValuesService = mock(DataValuesService.class);
    when(dataValuesService.getDataValuesAscForNetwork("ircnet", "GLUGGA_COUNT"))
        .thenReturn(List.of(
            new DataValuesModel("NickB", null, "ircnet", "GLUGGA_COUNT", "7"),
            new DataValuesModel("NickA", null, "ircnet", "GLUGGA_COUNT", "12")));
    LiveCountEventService service = new LiveCountEventService(dataValuesService);

    LiveCountsSnapshot snapshot =
        service.getSnapshot("IRCNet", TopCountsEnum.GLUGGA_COUNT);

    assertThat(snapshot.network()).isEqualTo("ircnet");
    assertThat(snapshot.counterKey()).isEqualTo("GLUGGA_COUNT");
    assertThat(snapshot.totalCount()).isEqualTo(19);
    assertThat(snapshot.nickCount()).isEqualTo(2);
    assertThat(snapshot.rows())
        .extracting(row -> row.nick())
        .containsExactly("NickA", "NickB");
    assertThat(snapshot.rows())
        .extracting(row -> row.value())
        .containsExactly(12, 7);
  }

  @Test
  void sendsCurrentSnapshotAndFansOutOneUpdatedSnapshotPerScope() {
    DataValuesService dataValuesService = mock(DataValuesService.class);
    when(dataValuesService.getDataValuesAscForNetwork("ircnet", "GLUGGA_COUNT"))
        .thenReturn(
            List.of(new DataValuesModel("NickA", null, "ircnet", "GLUGGA_COUNT", "1")),
            List.of(new DataValuesModel("NickA", null, "ircnet", "GLUGGA_COUNT", "2")));
    LiveCountEventService service = new LiveCountEventService(dataValuesService);
    List<LiveCountsSnapshot> received = new ArrayList<>();

    LiveCountEventService.LiveCountSubscription subscription =
        service.subscribe("ircnet", TopCountsEnum.GLUGGA_COUNT, received::add);
    service.publish("#TEST", "IRCNet", TopCountsEnum.GLUGGA_COUNT);

    assertThat(received).hasSize(2);
    assertThat(received).extracting(LiveCountsSnapshot::totalCount).containsExactly(1L, 2L);
    verify(dataValuesService, times(2)).getDataValuesAscForNetwork("ircnet", "GLUGGA_COUNT");

    subscription.close();
  }
}
