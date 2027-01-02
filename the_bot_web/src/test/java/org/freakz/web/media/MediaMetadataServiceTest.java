package org.freakz.web.media;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.freakz.common.media.MediaStore;
import org.freakz.common.media.MediaStoreCreated;
import org.freakz.common.media.MediaStoreListItem;
import org.freakz.common.media.MediaStoreSource;
import org.freakz.common.model.engine.system.MediaStorageSettingsResponse;
import org.freakz.common.urlarchive.UrlArchiveListItem;
import org.freakz.common.urlarchive.UrlArchiveSource;
import org.freakz.common.urlarchive.UrlArchiveStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.cache.Cache;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;

import tools.jackson.databind.json.JsonMapper;

class MediaMetadataServiceTest {

  @TempDir
  Path tempDir;

  private JsonMapper mapper;
  private MediaMetadataService service;
  private MediaStorageSettingsResponse settings;
  private ConcurrentMapCacheManager cacheManager;

  @BeforeEach
  void setUp() {
    mapper = JsonMapper.builder().findAndAddModules().build();
    cacheManager = new ConcurrentMapCacheManager(
        MediaMetadataService.MEDIA_CACHE,
        MediaMetadataService.URL_CACHE,
        "unrelatedCache");
    service = new MediaMetadataService(cacheManager, mapper);
    settings = new MediaStorageSettingsResponse(
        true, tempDir.toString(), "https://example.test/media", 25, 30, true, true, null);
  }

  @Test
  void reusesMediaSnapshotUntilInvalidation() throws Exception {
    MediaStore store = new MediaStore(tempDir, mapper);
    MediaStoreCreated first = store.create(
        new byte[] {1}, "image/png", "first.png", Duration.ofDays(1),
        new MediaStoreSource("irc", "IRCNet", "IRC-TEST", "#test", "petria"));

    MediaMetadataService.SnapshotResult<MediaStoreListItem> initial = service.mediaSnapshot(settings);
    assertThat(initial.cacheHit()).isFalse();
    assertThat(initial.items()).extracting(MediaStoreListItem::id).containsExactly(first.id());

    MediaStoreCreated second = store.create(
        new byte[] {2}, "image/png", "second.png", Duration.ofDays(1), null);
    MediaMetadataService.SnapshotResult<MediaStoreListItem> cached = service.mediaSnapshot(settings);
    assertThat(cached.cacheHit()).isTrue();
    assertThat(cached.items()).extracting(MediaStoreListItem::id).containsExactly(first.id());

    service.invalidate();
    MediaMetadataService.SnapshotResult<MediaStoreListItem> refreshed = service.mediaSnapshot(settings);
    assertThat(refreshed.cacheHit()).isFalse();
    assertThat(refreshed.items()).extracting(MediaStoreListItem::id)
        .containsExactlyInAnyOrder(first.id(), second.id());
  }

  @Test
  void streamsUrlsFromTheSameCachedSnapshot() throws Exception {
    UrlArchiveStore store = new UrlArchiveStore(tempDir, mapper);
    for (int index = 0; index < 3; index++) {
      store.create(
          "https://example.test/" + index,
          "Web",
          "URL " + index,
          null,
          null,
          null,
          null,
          null,
          Duration.ofDays(1),
          new UrlArchiveSource("irc", "IRCNet", "IRC-TEST", "#test", "petria"));
    }

    List<UrlArchiveListItem> firstItems = new ArrayList<>();
    MediaMetadataService.SnapshotResult<UrlArchiveListItem> first = service.streamUrls(
        settings, batch -> firstItems.addAll(batch));
    assertThat(first.cacheHit()).isFalse();
    assertThat(firstItems).hasSize(3);

    List<UrlArchiveListItem> cachedItems = new ArrayList<>();
    MediaMetadataService.SnapshotResult<UrlArchiveListItem> cached = service.streamUrls(
        settings, batch -> cachedItems.addAll(batch));
    assertThat(cached.cacheHit()).isTrue();
    assertThat(cachedItems).hasSize(3);
    assertThat(cachedItems).extracting(UrlArchiveListItem::id)
        .containsExactlyInAnyOrderElementsOf(
            first.items().stream().map(UrlArchiveListItem::id).toList());

    service.invalidate();
    MediaMetadataService.SnapshotResult<UrlArchiveListItem> refreshed = service.streamUrls(
        settings, batch -> {
        });
    assertThat(refreshed.cacheHit()).isFalse();
  }

  @Test
  void invalidationDoesNotClearUnrelatedCaches() {
    Cache unrelated = cacheManager.getCache("unrelatedCache");
    unrelated.put("key", "value");

    service.invalidate();

    assertThat(unrelated.get("key")).isNotNull();
  }

  @Test
  void consumerFailureDoesNotPoisonSharedSnapshotForAnotherStream() throws Exception {
    UrlArchiveStore store = new UrlArchiveStore(tempDir, mapper);
    store.create(
        "https://example.test/shared",
        "Web",
        "Shared URL",
        null,
        null,
        null,
        null,
        null,
        Duration.ofDays(1),
        new UrlArchiveSource("irc", "IRCNet", "IRC-TEST", "#test", "petria"));

    CountDownLatch firstConsumerStarted = new CountDownLatch(1);
    CountDownLatch releaseFirstConsumer = new CountDownLatch(1);
    AtomicReference<Throwable> firstError = new AtomicReference<>();
    AtomicReference<Throwable> secondError = new AtomicReference<>();
    List<Object> secondItems = new ArrayList<>();
    Thread first = new Thread(() -> {
      try {
        service.streamUrls(settings, batch -> {
          firstConsumerStarted.countDown();
          try {
            releaseFirstConsumer.await();
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
          }
          throw new IllegalStateException("write failed");
        });
      } catch (Throwable error) {
        firstError.set(error);
      }
    });
    Thread second = new Thread(() -> {
      try {
        service.streamUrls(settings, batch -> secondItems.addAll(batch));
      } catch (Throwable error) {
        secondError.set(error);
      }
    });

    first.start();
    try {
      assertThat(firstConsumerStarted.await(5, TimeUnit.SECONDS)).isTrue();
      second.start();
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
      while (second.getState() != Thread.State.WAITING && System.nanoTime() < deadline) {
        Thread.sleep(10);
      }
      assertThat(second.getState()).isEqualTo(Thread.State.WAITING);
    } finally {
      releaseFirstConsumer.countDown();
      first.join(TimeUnit.SECONDS.toMillis(5));
      if (second.getState() != Thread.State.NEW) {
        second.join(TimeUnit.SECONDS.toMillis(5));
      }
    }

    assertThat(first.isAlive()).isFalse();
    assertThat(second.isAlive()).isFalse();
    assertThat(firstError.get()).isInstanceOf(IllegalStateException.class);
    assertThat(secondError.get()).isNull();
    assertThat(secondItems).hasSize(1);
  }
}
