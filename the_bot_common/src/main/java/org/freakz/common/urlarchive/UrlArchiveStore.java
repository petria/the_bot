package org.freakz.common.urlarchive;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.freakz.common.util.BatchConsumer;
import tools.jackson.databind.json.JsonMapper;

public class UrlArchiveStore {

  private static final char[] SHORT_CODE_ALPHABET = "23456789abcdefghijkmnopqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ".toCharArray();
  private static final int SHORT_CODE_LENGTH = 6;
  private static final int MAX_SHORT_CODE_ATTEMPTS = 32;
  private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();

  private final Path metadataDir;
  private final Path legacyMetadataDir;
  private final boolean migrationEnabled;
  private final JsonMapper jsonMapper;
  private final Clock clock;

  public UrlArchiveStore(Path mediaDir, JsonMapper jsonMapper) {
    this(mediaDir.resolve("url-metadata"), null, false, jsonMapper, Clock.systemUTC());
  }

  public UrlArchiveStore(Path mediaDir, JsonMapper jsonMapper, Clock clock) {
    this(mediaDir.resolve("url-metadata"), null, false, jsonMapper, clock);
  }

  public UrlArchiveStore(Path mediaDir, Path metadataDir, JsonMapper jsonMapper) {
    this(metadataDir, mediaDir.resolve("url-metadata"), false, jsonMapper, Clock.systemUTC());
  }

  public UrlArchiveStore(
      Path mediaDir,
      Path metadataDir,
      Path legacyMetadataDir,
      JsonMapper jsonMapper,
      Clock clock) {
    this(metadataDir, legacyMetadataDir, true, jsonMapper, clock);
  }

  private UrlArchiveStore(
      Path metadataDir,
      Path legacyMetadataDir,
      boolean migrationEnabled,
      JsonMapper jsonMapper,
      Clock clock) {
    this.metadataDir = metadataDir;
    this.legacyMetadataDir = legacyMetadataDir;
    this.migrationEnabled = migrationEnabled;
    this.jsonMapper = jsonMapper;
    this.clock = clock;
  }

  public UrlArchiveRecord create(
      String url,
      String provider,
      String title,
      String author,
      String description,
      Duration duration,
      Instant publishedAt,
      Long viewCount,
      Duration ttl,
      UrlArchiveSource source) throws IOException {
    return create(url, provider, title, author, description, duration, publishedAt, viewCount,
        Map.of(), ttl, source);
  }

  public UrlArchiveRecord create(
      String url,
      String provider,
      String title,
      String author,
      String description,
      Duration duration,
      Instant publishedAt,
      Long viewCount,
      Map<String, String> attributes,
      Duration ttl,
      UrlArchiveSource source) throws IOException {
    if (url == null || url.isBlank()) {
      throw new IllegalArgumentException("URL is required");
    }
    cleanupExpired();
    Files.createDirectories(metadataDir);

    Instant createdAt = Instant.now(clock);
    UrlArchiveRecord record = new UrlArchiveRecord(
        UUID.randomUUID().toString(),
        createUniqueShortCode(),
        url.trim(),
        clean(provider),
        clean(title),
        clean(author),
        clean(description),
        duration,
        publishedAt,
        viewCount,
        attributes,
        createdAt,
        createdAt.plus(ttl),
        source == null ? null : source.protocol(),
        source == null ? null : source.network(),
        source == null ? null : source.channelAlias(),
        source == null ? null : source.channelName(),
        source == null ? null : source.sender());
    writeRecord(record);
    return record;
  }

  public List<UrlArchiveListItem> listActive() throws IOException {
    List<UrlArchiveListItem> items = new ArrayList<>();
    forEachActive(Integer.MAX_VALUE, batch -> items.addAll(batch));
    items.sort(Comparator
        .comparing(UrlArchiveListItem::createdAt, Comparator.nullsLast(Comparator.reverseOrder()))
        .thenComparing(UrlArchiveListItem::id, Comparator.nullsLast(Comparator.naturalOrder())));
    return List.copyOf(items);
  }

  public void forEachActive(int batchSize, BatchConsumer<UrlArchiveListItem> consumer) throws IOException {
    if (batchSize < 1) {
      throw new IllegalArgumentException("Batch size must be greater than zero");
    }
    List<UrlArchiveListItem> batch = new ArrayList<>();
    Map<String, UrlArchiveRecord> localRecords = new LinkedHashMap<>();
    readRecords(metadataDir, Set.of(), records -> {
      for (UrlArchiveRecord record : records) {
        localRecords.put(record.getId(), record);
        if (!isExpired(record)) {
          addItem(batch, UrlArchiveListItem.fromRecord(record), batchSize, consumer);
        }
      }
    });

    Map<String, UrlArchiveRecord> legacyRecords = new LinkedHashMap<>();
    if (hasLegacyMetadataDir()) {
      Set<String> localFileNames = new HashSet<>();
      for (String id : localRecords.keySet()) {
        localFileNames.add(recordPath(metadataDir, id).getFileName().toString());
      }
      readRecords(legacyMetadataDir, localFileNames, records -> {
        for (UrlArchiveRecord record : records) {
          legacyRecords.put(record.getId(), record);
          if (!localRecords.containsKey(record.getId()) && !isExpired(record)) {
            addItem(batch, UrlArchiveListItem.fromRecord(record), batchSize, consumer);
          }
        }
      });
    }

    for (UrlArchiveRecord record : localRecords.values()) {
      if (isExpired(record)) {
        deleteQuietly(recordPath(metadataDir, record.getId()));
        if (hasLegacyMetadataDir()) {
          deleteQuietly(recordPath(legacyMetadataDir, record.getId()));
        }
      }
    }
    for (UrlArchiveRecord record : legacyRecords.values()) {
      if (isExpired(record)) {
        deleteQuietly(recordPath(legacyMetadataDir, record.getId()));
        if (!localRecords.containsKey(record.getId())) {
          deleteQuietly(recordPath(metadataDir, record.getId()));
        }
      }
    }
    if (!batch.isEmpty()) {
      consumer.accept(List.copyOf(batch));
    }
  }

  private void addItem(
      List<UrlArchiveListItem> batch,
      UrlArchiveListItem item,
      int batchSize,
      BatchConsumer<UrlArchiveListItem> consumer) throws IOException {
    batch.add(item);
    if (batch.size() >= batchSize) {
      consumer.accept(List.copyOf(batch));
      batch.clear();
    }
  }

  private void readRecords(
      Path directory,
      Set<String> skipFileNames,
      BatchConsumer<UrlArchiveRecord> consumer) throws IOException {
    if (!Files.isDirectory(directory)) {
      return;
    }
    try (var paths = Files.list(directory)) {
      for (Path path : paths.filter(path -> path.getFileName().toString().endsWith(".json")).toList()) {
        if (skipFileNames.contains(path.getFileName().toString())) {
          continue;
        }
        UrlArchiveRecord record;
        try {
          record = jsonMapper.readValue(path.toFile(), UrlArchiveRecord.class);
        } catch (Exception ignored) {
          continue;
        }
        if (record.getId() != null && !record.getId().isBlank()) {
          consumer.accept(List.of(record));
        }
      }
    }
  }

  public void cleanupExpired() throws IOException {
    listActive();
  }

  private Map<String, UrlArchiveRecord> readRecords(Path directory) throws IOException {
    return readRecords(directory, Set.of());
  }

  private Map<String, UrlArchiveRecord> readRecords(Path directory, Set<String> skipFileNames) throws IOException {
    if (!Files.isDirectory(directory)) {
      return Map.of();
    }
    try (var paths = Files.list(directory)) {
      Map<String, UrlArchiveRecord> records = new LinkedHashMap<>();
      for (Path path : paths.filter(path -> path.getFileName().toString().endsWith(".json")).toList()) {
        if (skipFileNames.contains(path.getFileName().toString())) {
          continue;
        }
        try {
          UrlArchiveRecord record = jsonMapper.readValue(path.toFile(), UrlArchiveRecord.class);
          if (record.getId() != null && !record.getId().isBlank()) {
            records.put(record.getId(), record);
          }
        } catch (Exception ignored) {
          // Keep unreadable metadata for manual inspection.
        }
      }
      return records;
    }
  }

  private boolean isMigrationEnabled() {
    return migrationEnabled && hasLegacyMetadataDir();
  }

  private boolean hasLegacyMetadataDir() {
    return legacyMetadataDir != null && !legacyMetadataDir.equals(metadataDir);
  }

  private Path recordPath(Path directory, String id) {
    return directory.resolve(id.replaceAll("[^a-zA-Z0-9-]", "") + ".json");
  }

  private void writeRecord(UrlArchiveRecord record) throws IOException {
    writeRecordTo(metadataDir, record);
    if (isMigrationEnabled()) {
      writeRecordTo(legacyMetadataDir, record);
    }
  }

  private void writeRecordTo(Path directory, UrlArchiveRecord record) throws IOException {
    Files.createDirectories(directory);
    Path path = recordPath(directory, record.getId());
    Path tempFile = Files.createTempFile(directory, record.getId(), ".tmp");
    String json = jsonMapper.writerWithDefaultPrettyPrinter().writeValueAsString(record);
    Files.writeString(tempFile, json, StandardCharsets.UTF_8);
    Files.move(tempFile, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
  }

  private String createUniqueShortCode() throws IOException {
    for (int attempt = 0; attempt < MAX_SHORT_CODE_ATTEMPTS; attempt++) {
      String code = createShortCode();
      if (!shortCodeExists(code)) {
        return code;
      }
    }
    throw new IOException("Unable to allocate unique URL archive short code");
  }

  private String createShortCode() {
    byte[] bytes = new byte[SHORT_CODE_LENGTH];
    RANDOM.nextBytes(bytes);
    String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    StringBuilder code = new StringBuilder(SHORT_CODE_LENGTH);
    for (int i = 0; i < token.length() && code.length() < SHORT_CODE_LENGTH; i++) {
      char c = token.charAt(i);
      if (new String(SHORT_CODE_ALPHABET).indexOf(c) >= 0) {
        code.append(c);
      }
    }
    while (code.length() < SHORT_CODE_LENGTH) {
      code.append(SHORT_CODE_ALPHABET[RANDOM.nextInt(SHORT_CODE_ALPHABET.length)]);
    }
    return code.toString();
  }

  private boolean shortCodeExists(String shortCode) throws IOException {
    if (shortCodeExistsIn(metadataDir, shortCode)) {
      return true;
    }
    return hasLegacyMetadataDir() && shortCodeExistsIn(legacyMetadataDir, shortCode);
  }

  private boolean shortCodeExistsIn(Path directory, String shortCode) throws IOException {
    if (!Files.isDirectory(directory)) {
      return false;
    }
    try (var paths = Files.list(directory)) {
      for (Path path : paths.filter(path -> path.getFileName().toString().endsWith(".json")).toList()) {
        try {
          UrlArchiveRecord record = jsonMapper.readValue(path.toFile(), UrlArchiveRecord.class);
          if (shortCode.equals(record.getShortCode())) {
            return true;
          }
        } catch (Exception ignored) {
          // Keep unreadable metadata for manual inspection.
        }
      }
    }
    return false;
  }

  private boolean isExpired(UrlArchiveRecord record) {
    return record.getExpiresAt() == null || !record.getExpiresAt().isAfter(Instant.now(clock));
  }

  private void deleteQuietly(Path path) {
    try {
      Files.deleteIfExists(path);
    } catch (IOException ignored) {
    }
  }

  private String clean(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    return value.replaceAll("\\s+", " ").trim();
  }
}
