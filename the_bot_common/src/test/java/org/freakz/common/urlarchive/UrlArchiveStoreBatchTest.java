package org.freakz.common.urlarchive;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import tools.jackson.databind.json.JsonMapper;

class UrlArchiveStoreBatchTest {

  @TempDir
  Path tempDir;

  @Test
  void mergesLocalAndLegacyRecordsWithoutDuplicatesInBatches() throws Exception {
    JsonMapper mapper = JsonMapper.builder().findAndAddModules().build();
    Path mediaDir = tempDir.resolve("media");
    Path localMetadataDir = tempDir.resolve("local-metadata");
    Path legacyMetadataDir = mediaDir.resolve("url-metadata");
    UrlArchiveStore legacyStore = new UrlArchiveStore(mediaDir, mapper);
    UrlArchiveStore migrationStore = new UrlArchiveStore(
        mediaDir, localMetadataDir, legacyMetadataDir, mapper, java.time.Clock.systemUTC());
    UrlArchiveRecord legacy = legacyStore.create(
        "https://example.test/legacy", "Web", "Legacy", null, null, null, null, null,
        Duration.ofDays(1), null);
    UrlArchiveRecord local = migrationStore.create(
        "https://example.test/local", "Web", "Local", null, null, null, null, null,
        Duration.ofDays(1), null);

    List<UrlArchiveListItem> streamed = new ArrayList<>();
    List<Integer> batchSizes = new ArrayList<>();
    migrationStore.forEachActive(1, batch -> {
      batchSizes.add(batch.size());
      streamed.addAll(batch);
    });

    assertThat(batchSizes).containsOnly(1);
    assertThat(streamed).extracting(UrlArchiveListItem::id)
        .containsExactlyInAnyOrder(legacy.getId(), local.getId());
    assertThat(migrationStore.listActive()).extracting(UrlArchiveListItem::id)
        .containsExactlyInAnyOrder(legacy.getId(), local.getId());
  }
}
