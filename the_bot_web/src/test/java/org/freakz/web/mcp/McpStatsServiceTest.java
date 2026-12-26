package org.freakz.web.mcp;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class McpStatsServiceTest {
  @TempDir Path tempDir;
  private final Instant now = Instant.parse("2026-12-26T12:30:00Z");
  private final McpTokenService tokens = mock(McpTokenService.class);

  @Test
  void countsOnlyRecordedToolEventsInWindowAndKeepsTokenMetadata() throws Exception {
    Path audit = tempDir.resolve("audit.jsonl");
    Files.writeString(audit, String.join("\n",
        event("2026-12-26T11:00:00Z", "tool.called", "success", "topCounts.get"),
        event("2026-12-26T11:10:00Z", "tool.called", "error", "topCounts.get"),
        event("2026-12-26T11:20:00Z", "tool.denied", "scope_required", "bot.message.send"),
        event("2026-12-25T12:29:59Z", "tool.called", "success", "old.tool"),
        event("2026-12-26T12:31:00Z", "tool.called", "success", "future.tool"),
        event("2026-12-26T11:30:00Z", "token.created", "success", "ignored"),
        "not-json", " "));
    when(tokens.list()).thenReturn(List.of(new McpTokenInfo("t1", "reader", Set.of(McpTokenScope.READ),
        1, now.plusSeconds(60).toEpochMilli(), now.toEpochMilli(), 0)));

    var result = service(audit).snapshot("24h");

    assertThat(result.totals()).isEqualTo(new McpStatsService.Totals(1, 1, 1));
    assertThat(result.skippedEntries()).isEqualTo(2);
    assertThat(result.buckets()).hasSize(24);
    assertThat(result.buckets().get(22).start()).isEqualTo("2026-12-26T11:00:00Z");
    assertThat(result.buckets().get(22).denied()).isEqualTo(1);
    assertThat(result.tools()).extracting(McpStatsService.Tool::name)
        .containsExactly("topCounts.get", "bot.message.send");
    assertThat(result.tokens()).hasSize(1);
    assertThat(result.tokens().getFirst().name()).isEqualTo("reader");
    assertThat(result.tokens().getFirst().active()).isTrue();
    assertThat(result.tokens().getFirst().total()).isEqualTo(3);
  }

  @Test
  void returnsCalendarDayBucketsAndEmptyResultsWhenLogIsMissing() {
    when(tokens.list()).thenReturn(List.of(new McpTokenInfo("expired", "old reader", Set.of(McpTokenScope.READ),
        1, now.minusSeconds(1).toEpochMilli(), 0, 0)));
    var service = service(tempDir.resolve("absent.jsonl"));
    assertThat(service.snapshot("7d").buckets()).hasSize(7);
    assertThat(service.snapshot("7d").buckets().getFirst().start()).isEqualTo("2026-12-20T00:00:00Z");
    assertThat(service.snapshot("30d").buckets()).hasSize(30);
    assertThat(service.snapshot("24h").totals()).isEqualTo(new McpStatsService.Totals(0, 0, 0));
    assertThat(service.snapshot("24h").tokens().getFirst().active()).isFalse();
    assertThatThrownBy(() -> service.snapshot("all")).isInstanceOf(IllegalArgumentException.class);
  }

  private McpStatsService service(Path file) {
    return new McpStatsService(file, JsonMapper.builder().build(), tokens, Clock.fixed(now, ZoneOffset.UTC));
  }

  private String event(String at, String type, String outcome, String tool) {
    return "{\"timestamp\":\"" + at + "\",\"event\":\"" + type + "\",\"outcome\":\""
        + outcome + "\",\"tokenId\":\"t1\",\"tool\":\"" + tool + "\"}";
  }
}
