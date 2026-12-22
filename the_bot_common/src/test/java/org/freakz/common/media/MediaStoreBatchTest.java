package org.freakz.common.media;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import tools.jackson.databind.json.JsonMapper;

class MediaStoreBatchTest {

  @TempDir
  Path tempDir;

  @Test
  void emitsBatchesWithoutChangingTheSortedCompatibilityApi() throws Exception {
    JsonMapper mapper = JsonMapper.builder().findAndAddModules().build();
    MediaStore store = new MediaStore(tempDir, mapper);
    for (int index = 0; index < 5; index++) {
      store.create(
          new byte[] {(byte) index}, "image/png", "image-" + index + ".png",
          Duration.ofDays(1), null);
    }

    List<List<MediaStoreListItem>> batches = new ArrayList<>();
    store.forEachActive(2, batch -> batches.add(batch));

    assertThat(batches).extracting(List::size).containsExactly(2, 2, 1);
    assertThat(batches.stream().flatMap(List::stream).map(MediaStoreListItem::id).toList())
        .containsExactlyInAnyOrderElementsOf(
            store.listActive().stream().map(MediaStoreListItem::id).toList());
  }
}
