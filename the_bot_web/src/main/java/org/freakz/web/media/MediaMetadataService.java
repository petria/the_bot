package org.freakz.web.media;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import org.freakz.common.media.MediaStore;
import org.freakz.common.media.MediaStoreListItem;
import org.freakz.common.model.engine.system.MediaStorageSettingsResponse;
import org.freakz.common.urlarchive.UrlArchiveListItem;
import org.freakz.common.urlarchive.UrlArchiveStore;
import org.freakz.common.util.BatchConsumer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

@Service
public class MediaMetadataService {

  public static final String MEDIA_CACHE = "mediaMetadata";
  public static final String URL_CACHE = "urlMetadata";
  public static final int STREAM_BATCH_SIZE = 100;

  private final CacheManager cacheManager;
  private final JsonMapper jsonMapper;
  private final Clock clock;
  private final ConcurrentHashMap<SnapshotKey, InFlightLoad> inFlight = new ConcurrentHashMap<>();
  private final AtomicLong generation = new AtomicLong();
  private final Object cacheLock = new Object();

  @Autowired
  public MediaMetadataService(CacheManager cacheManager, @Qualifier("jsonMapper") JsonMapper jsonMapper) {
    this(cacheManager, jsonMapper, Clock.systemUTC());
  }

  public MediaMetadataService(JsonMapper jsonMapper) {
    this(new ConcurrentMapCacheManager(MEDIA_CACHE, URL_CACHE), jsonMapper, Clock.systemUTC());
  }

  public MediaMetadataService(CacheManager cacheManager, JsonMapper jsonMapper, Clock clock) {
    this.cacheManager = cacheManager;
    this.jsonMapper = jsonMapper;
    this.clock = clock;
  }

  public SnapshotResult<MediaStoreListItem> mediaSnapshot(MediaStorageSettingsResponse settings) throws IOException {
    SnapshotKey key = mediaKey(settings);
    return load(key, MEDIA_CACHE, Integer.MAX_VALUE,
        consumer -> mediaStore(settings).forEachActive(Integer.MAX_VALUE, consumer), null);
  }

  public SnapshotResult<MediaStoreListItem> streamMedia(
      MediaStorageSettingsResponse settings,
      BatchConsumer<MediaStoreListItem> consumer) throws IOException {
    SnapshotKey key = mediaKey(settings);
    return load(key, MEDIA_CACHE, STREAM_BATCH_SIZE,
        batchConsumer -> mediaStore(settings).forEachActive(STREAM_BATCH_SIZE, batchConsumer), consumer);
  }

  public SnapshotResult<UrlArchiveListItem> urlSnapshot(MediaStorageSettingsResponse settings) throws IOException {
    SnapshotKey key = urlKey(settings);
    return load(key, URL_CACHE, Integer.MAX_VALUE,
        consumer -> urlStore(settings).forEachActive(Integer.MAX_VALUE, consumer), null);
  }

  public SnapshotResult<UrlArchiveListItem> streamUrls(
      MediaStorageSettingsResponse settings,
      BatchConsumer<UrlArchiveListItem> consumer) throws IOException {
    SnapshotKey key = urlKey(settings);
    return load(key, URL_CACHE, STREAM_BATCH_SIZE,
        batchConsumer -> urlStore(settings).forEachActive(STREAM_BATCH_SIZE, batchConsumer), consumer);
  }

  public void invalidate() {
    synchronized (cacheLock) {
      generation.incrementAndGet();
      inFlight.clear();
      for (String cacheName : List.of(MEDIA_CACHE, URL_CACHE)) {
        Cache cache = cacheManager.getCache(cacheName);
        if (cache != null) {
          cache.clear();
        }
      }
    }
  }

  private <T> SnapshotResult<T> load(
      SnapshotKey key,
      String cacheName,
      int batchSize,
      BatchReader<T> reader,
      BatchConsumer<T> consumer) throws IOException {
    Cache cache = cacheManager.getCache(cacheName);
    if (cache == null) {
      throw new IllegalStateException("Cache is not configured: " + cacheName);
    }
    while (true) {
      Snapshot<?> cached = cached(cache, key);
      if (cached != null) {
        return cachedResult(cached, batchSize, consumer, true);
      }

      long loadGeneration = generation.get();
      InFlightLoad existing = inFlight.get(key);
      if (existing != null) {
        Snapshot<?> snapshot = await(existing.future());
        if (existing.generation() == generation.get()) {
          return cachedResult(snapshot, batchSize, consumer, true);
        }
        continue;
      }

      CompletableFuture<Snapshot<?>> future = new CompletableFuture<>();
      InFlightLoad load = new InFlightLoad(future, loadGeneration);
      InFlightLoad raced = inFlight.putIfAbsent(key, load);
      if (raced != null) {
        Snapshot<?> snapshot = await(raced.future());
        if (raced.generation() == generation.get()) {
          return cachedResult(snapshot, batchSize, consumer, true);
        }
        continue;
      }

      List<T> items = new ArrayList<>();
      // Isolate client write failures from the shared snapshot load.
      AtomicReference<Throwable> consumerFailure = new AtomicReference<>();
      boolean snapshotPublished = false;
      try {
        reader.read(batch -> {
          items.addAll(batch);
          if (consumer != null && consumerFailure.get() == null) {
            try {
              consumer.accept(batch);
            } catch (IOException | RuntimeException e) {
              consumerFailure.compareAndSet(null, e);
            }
          }
        });
        Snapshot<T> snapshot = new Snapshot<>(key, List.copyOf(items), Instant.now(clock));
        synchronized (cacheLock) {
          if (loadGeneration == generation.get()) {
            cache.put(key, snapshot);
          }
        }
        future.complete(snapshot);
        snapshotPublished = true;
        Throwable failure = consumerFailure.get();
        if (failure instanceof IOException ioException) {
          throw ioException;
        }
        if (failure instanceof RuntimeException runtimeException) {
          throw runtimeException;
        }
        return new SnapshotResult<>(activeItems(snapshot.items()), false);
      } catch (IOException | RuntimeException e) {
        if (!snapshotPublished) {
          future.completeExceptionally(e);
        }
        throw e;
      } finally {
        inFlight.remove(key, load);
      }
    }
  }

  private <T> SnapshotResult<T> cachedResult(
      Snapshot<?> snapshot,
      int batchSize,
      BatchConsumer<T> consumer,
      boolean cacheHit) throws IOException {
    @SuppressWarnings("unchecked")
    List<T> items = activeItems((List<T>) snapshot.items());
    if (consumer != null) {
      emit(items, batchSize, consumer);
    }
    return new SnapshotResult<>(List.copyOf(items), cacheHit);
  }

  private <T> List<T> activeItems(List<T> items) {
    Instant now = Instant.now(clock);
    return items.stream()
        .filter(item -> {
          Instant expiresAt = item instanceof MediaStoreListItem media ? media.expiresAt()
              : item instanceof UrlArchiveListItem url ? url.expiresAt()
              : null;
          return expiresAt != null && expiresAt.isAfter(now);
        })
        .toList();
  }

  private Snapshot<?> cached(Cache cache, SnapshotKey key) {
    Cache.ValueWrapper value = cache.get(key);
    return value == null ? null : (Snapshot<?>) value.get();
  }

  private Snapshot<?> await(CompletableFuture<Snapshot<?>> future) throws IOException {
    try {
      return future.join();
    } catch (CompletionException e) {
      Throwable cause = e.getCause();
      if (cause instanceof IOException ioException) {
        throw ioException;
      }
      if (cause instanceof RuntimeException runtimeException) {
        throw runtimeException;
      }
      throw new IOException("Metadata loading failed", cause);
    }
  }

  private <T> void emit(List<T> items, int batchSize, BatchConsumer<T> consumer) throws IOException {
    int from = 0;
    while (from < items.size()) {
      int to = (int) Math.min((long) items.size(), (long) from + batchSize);
      consumer.accept(List.copyOf(items.subList(from, to)));
      from = to;
    }
  }

  private MediaStore mediaStore(MediaStorageSettingsResponse settings) {
    return new MediaStore(Path.of(settings.storageDir()), jsonMapper, clock);
  }

  private UrlArchiveStore urlStore(MediaStorageSettingsResponse settings) {
    Path storageDir = Path.of(settings.storageDir());
    Path metadataDir = settings.urlMetadataDir() == null || settings.urlMetadataDir().isBlank()
        ? storageDir.resolve("url-metadata")
        : Path.of(settings.urlMetadataDir());
    if (Boolean.TRUE.equals(settings.urlMetadataMigration())) {
      return new UrlArchiveStore(storageDir, metadataDir, storageDir.resolve("url-metadata"), jsonMapper, clock);
    }
    return new UrlArchiveStore(storageDir, metadataDir, jsonMapper);
  }

  private SnapshotKey mediaKey(MediaStorageSettingsResponse settings) {
    String storageDir = settings.storageDir();
    return new SnapshotKey("media", storageDir, Path.of(storageDir).resolve("metadata").toString(), false);
  }

  private SnapshotKey urlKey(MediaStorageSettingsResponse settings) {
    Path storageDir = Path.of(settings.storageDir());
    Path metadataDir = settings.urlMetadataDir() == null || settings.urlMetadataDir().isBlank()
        ? storageDir.resolve("url-metadata")
        : Path.of(settings.urlMetadataDir());
    return new SnapshotKey("urls", settings.storageDir(), metadataDir.toString(),
        Boolean.TRUE.equals(settings.urlMetadataMigration()));
  }

  public record SnapshotKey(String kind, String storageDir, String metadataDir, boolean migration) {
  }

  public record SnapshotResult<T>(List<T> items, boolean cacheHit) {
  }

  private record Snapshot<T>(SnapshotKey key, List<T> items, Instant loadedAt) {
  }

  private record InFlightLoad(CompletableFuture<Snapshot<?>> future, long generation) {
  }

  @FunctionalInterface
  private interface BatchReader<T> {
    void read(BatchConsumer<T> consumer) throws IOException;
  }
}
