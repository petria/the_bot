package org.freakz.common.urlarchive;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import tools.jackson.databind.json.JsonMapper;

class UrlArchiveStoreTest {

  @TempDir
  java.nio.file.Path tempDir;

  @Test
  void storesAndListsUrlMetadataNewestFirst() throws Exception {
    JsonMapper mapper = JsonMapper.builder().findAndAddModules().build();
    Instant base = Instant.parse("2026-01-01T12:00:00Z");
    UrlArchiveStore olderStore = new UrlArchiveStore(tempDir, mapper, Clock.fixed(base, ZoneOffset.UTC));
    UrlArchiveStore newerStore = new UrlArchiveStore(tempDir, mapper, Clock.fixed(base.plusSeconds(60), ZoneOffset.UTC));

    UrlArchiveRecord older = olderStore.create(
        "https://example.com/older",
        "Web",
        "Older",
        null,
        "Older description",
        null,
        null,
        null,
        Duration.ofDays(1),
        new UrlArchiveSource("irc", "IRCNet", "IRC-TEST", "#test", "petria"));
    UrlArchiveRecord newer = newerStore.create(
        "https://example.com/newer",
        "Web",
        "Newer",
        "author",
        null,
        Duration.ofMinutes(2),
        base,
        12L,
        Duration.ofDays(1),
        new UrlArchiveSource("discord", "Discord", "DISCORD-TEST", "test", "petri"));

    assertThat(newerStore.listActive())
        .extracting(UrlArchiveListItem::id)
        .containsExactly(newer.getId(), older.getId());
    assertThat(newerStore.listActive().getFirst())
        .satisfies(item -> {
          assertThat(item.shortCode()).matches("[a-zA-Z0-9]{6}");
          assertThat(item.url()).isEqualTo("https://example.com/newer");
          assertThat(item.provider()).isEqualTo("Web");
          assertThat(item.duration()).isEqualTo(Duration.ofMinutes(2));
          assertThat(item.publishedAt()).isEqualTo(base);
          assertThat(item.viewCount()).isEqualTo(12L);
          assertThat(item.sourceProtocol()).isEqualTo("discord");
        });
  }

  @Test
  void rejectsMissingUrl() {
    UrlArchiveStore store = new UrlArchiveStore(tempDir, new JsonMapper());

    assertThatThrownBy(() -> store.create(
        "",
        "Web",
        "Title",
        null,
        null,
        null,
        null,
        null,
        Duration.ofDays(1),
        null))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("URL");
  }

  @Test
  void storesAndListsUrlWithoutMetadataTitle() throws Exception {
    JsonMapper mapper = JsonMapper.builder().findAndAddModules().build();
    UrlArchiveStore store = new UrlArchiveStore(tempDir, mapper);

    UrlArchiveRecord record = store.create(
        "https://example.com",
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        Duration.ofDays(1),
        new UrlArchiveSource("irc", "IRCNet", "IRC-TEST", "#test", "petria"));

    assertThat(store.listActive())
        .singleElement()
        .satisfies(item -> {
          assertThat(item.id()).isEqualTo(record.getId());
          assertThat(item.url()).isEqualTo("https://example.com");
          assertThat(item.title()).isNull();
          assertThat(item.provider()).isNull();
          assertThat(item.sourceChannelAlias()).isEqualTo("IRC-TEST");
        });
  }

  @Test
  void listActiveCleansExpiredUrlMetadata() throws Exception {
    JsonMapper mapper = JsonMapper.builder().findAndAddModules().build();
    Instant base = Instant.parse("2026-01-01T12:00:00Z");
    UrlArchiveStore creator = new UrlArchiveStore(tempDir, mapper, Clock.fixed(base, ZoneOffset.UTC));
    UrlArchiveRecord created = creator.create(
        "https://example.com",
        "Web",
        "Example",
        null,
        null,
        null,
        null,
        null,
        Duration.ofMinutes(1),
        null);

    UrlArchiveStore reader = new UrlArchiveStore(tempDir, mapper, Clock.fixed(base.plus(Duration.ofMinutes(2)), ZoneOffset.UTC));

    assertThat(reader.listActive()).isEmpty();
    assertThat(tempDir.resolve("url-metadata").resolve(created.getId() + ".json")).doesNotExist();
  }

  @Test
  void writesToExplicitLocalMetadataDirectory() throws Exception {
    JsonMapper mapper = JsonMapper.builder().findAndAddModules().build();
    Path mediaDir = tempDir.resolve("media");
    Path localMetadataDir = tempDir.resolve("local-metadata");
    UrlArchiveStore store = new UrlArchiveStore(mediaDir, localMetadataDir, null, mapper, Clock.systemUTC());

    UrlArchiveRecord created = store.create(
        "https://example.com/local",
        "Web",
        "Local",
        null,
        null,
        null,
        null,
        null,
        Duration.ofDays(1),
        null);

    assertThat(localMetadataDir.resolve(created.getId() + ".json")).exists();
    assertThat(mediaDir.resolve("url-metadata").resolve(created.getId() + ".json")).doesNotExist();
    assertThat(store.listActive()).extracting(UrlArchiveListItem::id).containsExactly(created.getId());
  }

  @Test
  void explicitDirectoryReadsLegacyRecordsWithoutDualWriting() throws Exception {
    JsonMapper mapper = JsonMapper.builder().findAndAddModules().build();
    Path mediaDir = tempDir.resolve("media");
    Path localMetadataDir = tempDir.resolve("local-metadata");
    UrlArchiveStore legacyStore = new UrlArchiveStore(mediaDir, mapper, Clock.systemUTC());
    UrlArchiveRecord legacy = legacyStore.create(
        "https://example.com/legacy", "Web", "Legacy", null, null, null, null, null,
        Duration.ofDays(1), null);
    UrlArchiveStore localStore = new UrlArchiveStore(mediaDir, localMetadataDir, mapper);

    assertThat(localStore.listActive())
        .extracting(UrlArchiveListItem::id)
        .containsExactly(legacy.getId());

    UrlArchiveRecord local = localStore.create(
        "https://example.com/local", "Web", "Local", null, null, null, null, null,
        Duration.ofDays(1), null);

    assertThat(localMetadataDir.resolve(local.getId() + ".json")).exists();
    assertThat(mediaDir.resolve("url-metadata").resolve(local.getId() + ".json")).doesNotExist();
    assertThat(localStore.listActive())
        .extracting(UrlArchiveListItem::id)
        .containsExactlyInAnyOrder(local.getId(), legacy.getId());
  }

  @Test
  void migrationReadsBothLocationsWithoutDuplicates() throws Exception {
    JsonMapper mapper = JsonMapper.builder().findAndAddModules().build();
    Instant base = Instant.parse("2026-01-01T12:00:00Z");
    Clock clock = Clock.fixed(base, ZoneOffset.UTC);
    Path mediaDir = tempDir.resolve("media");
    Path localMetadataDir = tempDir.resolve("local-metadata");
    Path legacyMetadataDir = mediaDir.resolve("url-metadata");
    UrlArchiveStore migrationStore = new UrlArchiveStore(
        mediaDir, localMetadataDir, legacyMetadataDir, mapper, clock);
    UrlArchiveStore legacyStore = new UrlArchiveStore(mediaDir, mapper, clock);

    UrlArchiveRecord local = migrationStore.create(
        "https://example.com/local", "Web", "Local", null, null, null, null, null,
        Duration.ofDays(1), null);
    UrlArchiveRecord legacy = legacyStore.create(
        "https://example.com/legacy", "Web", "Legacy", null, null, null, null, null,
        Duration.ofDays(1), null);

    assertThat(localMetadataDir.resolve(local.getId() + ".json")).exists();
    assertThat(legacyMetadataDir.resolve(local.getId() + ".json")).exists();
    assertThat(migrationStore.listActive())
        .extracting(UrlArchiveListItem::id)
        .containsExactlyInAnyOrder(local.getId(), legacy.getId())
        .hasSize(2);
  }

  @Test
  void migrationExpiryRemovesBothCopies() throws Exception {
    JsonMapper mapper = JsonMapper.builder().findAndAddModules().build();
    Instant base = Instant.parse("2026-01-01T12:00:00Z");
    Path mediaDir = tempDir.resolve("media");
    Path localMetadataDir = tempDir.resolve("local-metadata");
    Path legacyMetadataDir = mediaDir.resolve("url-metadata");
    UrlArchiveStore creator = new UrlArchiveStore(
        mediaDir, localMetadataDir, legacyMetadataDir, mapper, Clock.fixed(base, ZoneOffset.UTC));
    UrlArchiveRecord created = creator.create(
        "https://example.com/expiring", "Web", "Expiring", null, null, null, null, null,
        Duration.ofMinutes(1), null);

    UrlArchiveStore reader = new UrlArchiveStore(
        mediaDir, localMetadataDir, legacyMetadataDir, mapper,
        Clock.fixed(base.plus(Duration.ofMinutes(2)), ZoneOffset.UTC));

    assertThat(reader.listActive()).isEmpty();
    assertThat(localMetadataDir.resolve(created.getId() + ".json")).doesNotExist();
    assertThat(legacyMetadataDir.resolve(created.getId() + ".json")).doesNotExist();
  }
}
