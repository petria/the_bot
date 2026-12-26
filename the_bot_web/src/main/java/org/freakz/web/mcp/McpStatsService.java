package org.freakz.web.mcp;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class McpStatsService {

  private final Path auditFile;
  private final JsonMapper mapper;
  private final McpTokenService tokenService;
  private final Clock clock;

  @Autowired
  public McpStatsService(@Qualifier("jsonMapper") JsonMapper mapper, McpTokenService tokenService,
      @Value("${the-bot-web.mcp.audit-file:runtime/data/mcp-audit.jsonl}") String auditFile) {
    this(Path.of(auditFile), mapper, tokenService, Clock.systemUTC());
  }

  McpStatsService(Path auditFile, JsonMapper mapper, McpTokenService tokenService, Clock clock) {
    this.auditFile = auditFile;
    this.mapper = mapper;
    this.tokenService = tokenService;
    this.clock = clock;
  }

  public Snapshot snapshot(String range) {
    if (!List.of("24h", "7d", "30d").contains(range)) {
      throw new IllegalArgumentException("Range must be 24h, 7d, or 30d");
    }
    Instant now = clock.instant();
    boolean hourly = range.equals("24h");
    Instant lastBucket = hourly ? now.truncatedTo(ChronoUnit.HOURS)
        : LocalDate.ofInstant(now, ZoneOffset.UTC).atStartOfDay().toInstant(ZoneOffset.UTC);
    int bucketCount = range.equals("24h") ? 24 : range.equals("7d") ? 7 : 30;
    LinkedHashMap<Instant, Counts> buckets = new LinkedHashMap<>();
    for (int i = bucketCount - 1; i >= 0; i--) {
      buckets.put(lastBucket.minus(i, hourly ? ChronoUnit.HOURS : ChronoUnit.DAYS), new Counts());
    }
    Instant firstBucket = buckets.keySet().iterator().next();
    Map<String, Counts> tools = new HashMap<>();
    Map<String, Counts> tokens = new HashMap<>();
    Counts totals = new Counts();
    int skippedEntries = 0;

    if (Files.exists(auditFile)) {
      try (BufferedReader reader = Files.newBufferedReader(auditFile, StandardCharsets.UTF_8)) {
        String line;
        while ((line = reader.readLine()) != null) {
          try {
            JsonNode event = mapper.readTree(line);
            if (event == null || !event.isObject()) {
              skippedEntries++;
              continue;
            }
            String type = event.path("event").asText("");
            if (!type.equals("tool.called") && !type.equals("tool.denied")) {
              continue;
            }
            Instant at = Instant.parse(event.path("timestamp").asText());
            if (at.isBefore(firstBucket) || at.isAfter(now)) {
              continue;
            }
            String tool = event.path("tool").asText("");
            String tokenId = event.path("tokenId").asText("");
            String outcome = type.equals("tool.denied") ? "denied" : event.path("outcome").asText("");
            if (tool.isBlank() || tokenId.isBlank()
                || !(outcome.equals("success") || outcome.equals("error") || outcome.equals("denied"))) {
              skippedEntries++;
              continue;
            }
            Instant bucket = hourly ? at.truncatedTo(ChronoUnit.HOURS)
                : LocalDate.ofInstant(at, ZoneOffset.UTC).atStartOfDay().toInstant(ZoneOffset.UTC);
            increment(totals, outcome);
            increment(buckets.get(bucket), outcome);
            increment(tools.computeIfAbsent(tool, ignored -> new Counts()), outcome);
            increment(tokens.computeIfAbsent(tokenId, ignored -> new Counts()), outcome);
          } catch (RuntimeException e) {
            skippedEntries++;
          }
        }
      } catch (IOException e) {
        throw new IllegalStateException("Could not read MCP audit log", e);
      }
    }

    List<Bucket> bucketRows = buckets.entrySet().stream()
        .map(entry -> new Bucket(entry.getKey().toString(), entry.getValue().success,
            entry.getValue().error, entry.getValue().denied)).toList();
    List<Tool> toolRows = tools.entrySet().stream()
        .map(entry -> new Tool(entry.getKey(), entry.getValue().success,
            entry.getValue().error, entry.getValue().denied))
        .sorted(Comparator.comparingLong(Tool::total).reversed().thenComparing(Tool::name))
        .limit(10).toList();
    Map<String, McpTokenInfo> tokenInfo = new HashMap<>();
    for (McpTokenInfo token : tokenService.list()) {
      tokenInfo.put(token.id(), token);
    }
    List<Token> tokenRows = new ArrayList<>();
    for (McpTokenInfo info : tokenInfo.values()) {
      Counts count = tokens.remove(info.id());
      if (count == null) count = new Counts();
      tokenRows.add(new Token(info.id(), info.name(), info.revokedAt() == 0 && info.expiresAt() > now.toEpochMilli(),
          info.lastUsedAt(), count.success, count.error, count.denied));
    }
    for (Map.Entry<String, Counts> entry : tokens.entrySet()) {
      Counts count = entry.getValue();
      tokenRows.add(new Token(entry.getKey(), "Unknown token", false, 0,
          count.success, count.error, count.denied));
    }
    tokenRows.sort(Comparator.comparingLong(Token::total).reversed().thenComparing(Token::name));
    return new Snapshot(range, now.toString(), skippedEntries,
        new Totals(totals.success, totals.error, totals.denied), bucketRows, toolRows, tokenRows);
  }

  private static void increment(Counts counts, String outcome) {
    switch (outcome) {
      case "success" -> counts.success++;
      case "error" -> counts.error++;
      case "denied" -> counts.denied++;
      default -> throw new IllegalArgumentException("Unknown outcome");
    }
  }

  private static class Counts {
    long success;
    long error;
    long denied;
  }

  public record Snapshot(String range, String generatedAt, int skippedEntries,
      Totals totals, List<Bucket> buckets, List<Tool> tools, List<Token> tokens) {}
  public record Totals(long success, long error, long denied) {}
  public record Bucket(String start, long success, long error, long denied) {}
  public record Tool(String name, long success, long error, long denied) {
    public long total() { return success + error + denied; }
  }
  public record Token(String id, String name, boolean active, long lastUsedAt,
      long success, long error, long denied) {
    public long total() { return success + error + denied; }
  }
}
