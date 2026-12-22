package org.freakz.web.controller;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.Locale;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.freakz.common.media.MediaStore;
import org.freakz.common.media.MediaStoreListItem;
import org.freakz.common.model.engine.system.MediaStorageSettingsResponse;
import org.freakz.common.spring.rest.RestEngineClient;
import org.freakz.common.urlarchive.UrlArchiveListItem;
import org.freakz.web.channels.ChannelAccessService;
import org.freakz.web.media.MediaMetadataService;
import org.freakz.web.media.MediaMetadataStreamService;
import org.freakz.web.media.MediaMetadataStreamService.MetadataStreamComplete;
import org.freakz.web.media.MediaMetadataStreamService.MetadataStreamMeta;
import org.freakz.web.security.BotUserPrincipal;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import tools.jackson.databind.json.JsonMapper;

@RestController
@RequestMapping("/api/web/live-media")
public class LiveMediaController {

  private final RestEngineClient engineClient;
  private final ChannelAccessService accessService;
  private final MediaMetadataService metadataService;
  private final MediaMetadataStreamService streamService;

  public LiveMediaController(
      RestEngineClient engineClient,
      JsonMapper jsonMapper,
      ChannelAccessService accessService) {
    this(engineClient, jsonMapper, accessService, new MediaMetadataService(jsonMapper),
        new MediaMetadataStreamService());
  }

  public LiveMediaController(
      RestEngineClient engineClient,
      JsonMapper jsonMapper,
      ChannelAccessService accessService,
      MediaMetadataService metadataService) {
    this(engineClient, jsonMapper, accessService, metadataService, new MediaMetadataStreamService());
  }

  @Autowired
  public LiveMediaController(
      RestEngineClient engineClient,
      JsonMapper jsonMapper,
      ChannelAccessService accessService,
      MediaMetadataService metadataService,
      MediaMetadataStreamService streamService) {
    this.engineClient = engineClient;
    this.accessService = accessService;
    this.metadataService = metadataService;
    this.streamService = streamService;
  }

  @GetMapping
  public LiveMediaResponse getLiveMedia(
      @AuthenticationPrincipal BotUserPrincipal principal,
      @RequestParam(required = false) Integer page,
      @RequestParam(required = false) Integer pageSize,
      @RequestParam(required = false) String channel,
      @RequestParam(required = false) String type,
      @RequestParam(required = false) String query) {
    Pagination.PageRequest pageRequest = Pagination.request(page, pageSize);
    try {
      ResponseEntity<MediaStorageSettingsResponse> response = engineClient.getMediaStorageSettings();
      MediaStorageSettingsResponse settings = response.getBody();
      if (!response.getStatusCode().is2xxSuccessful() || settings == null) {
        return LiveMediaResponse.unavailable("Could not load media storage settings");
      }
      if (!Boolean.TRUE.equals(settings.enabled())) {
        return LiveMediaResponse.from(settings, List.of(), "Media storage is disabled");
      }
      if (settings.storageDir() == null || settings.storageDir().isBlank()) {
        return LiveMediaResponse.from(settings, List.of(), "Media storage directory is not configured");
      }

      List<LiveMediaItem> mediaItems = metadataService.mediaSnapshot(settings).items().stream()
          .filter(item -> !"whatsapp-auth".equalsIgnoreCase(item.sourceProtocol()))
          .filter(item -> canView(principal, item.sourceProtocol(), item.sourceChannelAlias()))
          .map(LiveMediaItem::fromMedia)
          .toList();
      List<LiveMediaItem> urlItems = metadataService.urlSnapshot(settings).items().stream()
          .filter(item -> canView(principal, item.sourceProtocol(), item.sourceChannelAlias()))
          .map(LiveMediaItem::fromUrl)
          .toList();
      List<LiveMediaItem> accessibleItems = Stream.concat(mediaItems.stream(), urlItems.stream())
          .sorted(Comparator
              .comparing(LiveMediaItem::createdAt, Comparator.nullsLast(Comparator.reverseOrder()))
              .thenComparing(LiveMediaItem::type, Comparator.nullsLast(Comparator.naturalOrder()))
              .thenComparing(LiveMediaItem::id, Comparator.nullsLast(Comparator.naturalOrder())))
          .toList();
      int accessibleCount = accessibleItems.size();
      List<String> channels = accessibleItems.stream()
          .map(LiveMediaItem::sourceChannelAlias)
          .filter(alias -> alias != null && !alias.isBlank())
          .distinct()
          .sorted()
          .toList();
      List<LiveMediaItem> filteredItems = accessibleItems.stream()
          .filter(item -> matchesFilters(item, channel, type, query))
          .toList();
      Pagination.PageResult<LiveMediaItem> pageResult = Pagination.paginate(filteredItems, pageRequest);
      return LiveMediaResponse.from(
          settings, pageResult, accessibleCount, channels, pageRequest, settings.detail());
    } catch (Exception e) {
      return LiveMediaResponse.unavailable(e.getMessage());
    }
  }

  public LiveMediaResponse getLiveMedia(BotUserPrincipal principal) {
    return getLiveMedia(principal, null, null, null, null, null);
  }

  @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  public ResponseEntity<SseEmitter> stream(@AuthenticationPrincipal BotUserPrincipal principal) {
    return streamResponse(streamService.start(emitter -> writeStream(principal, emitter)));
  }

  private void writeStream(BotUserPrincipal principal, SseEmitter emitter) throws Exception {
    ResponseEntity<MediaStorageSettingsResponse> response = engineClient.getMediaStorageSettings();
    MediaStorageSettingsResponse settings = response.getBody();
    if (!response.getStatusCode().is2xxSuccessful() || settings == null) {
      throw new IllegalStateException("Could not load media storage settings");
    }
    if (!Boolean.TRUE.equals(settings.enabled())) {
      sendMeta(emitter, settings, "Media storage is disabled");
      sendComplete(emitter, 0, false);
      return;
    }
    if (settings.storageDir() == null || settings.storageDir().isBlank()) {
      sendMeta(emitter, settings, "Media storage directory is not configured");
      sendComplete(emitter, 0, false);
      return;
    }

    sendMeta(emitter, settings, settings.detail());
    AtomicInteger receivedItems = new AtomicInteger();
    AtomicBoolean cacheHit = new AtomicBoolean(true);
    MediaMetadataService.SnapshotResult<MediaStoreListItem> mediaResult = metadataService.streamMedia(
        settings,
        batch -> {
          List<LiveMediaItem> items = batch.stream()
              .filter(item -> !"whatsapp-auth".equalsIgnoreCase(item.sourceProtocol()))
              .filter(item -> canView(principal, item.sourceProtocol(), item.sourceChannelAlias()))
              .map(LiveMediaItem::fromMedia)
              .toList();
          if (!items.isEmpty()) {
            receivedItems.addAndGet(items.size());
            emitter.send(SseEmitter.event().name("batch").data(items));
          }
        });
    cacheHit.set(cacheHit.get() && mediaResult.cacheHit());
    MediaMetadataService.SnapshotResult<UrlArchiveListItem> urlResult = metadataService.streamUrls(
        settings,
        batch -> {
          List<LiveMediaItem> items = batch.stream()
              .filter(item -> canView(principal, item.sourceProtocol(), item.sourceChannelAlias()))
              .map(LiveMediaItem::fromUrl)
              .toList();
          if (!items.isEmpty()) {
            receivedItems.addAndGet(items.size());
            emitter.send(SseEmitter.event().name("batch").data(items));
          }
        });
    cacheHit.set(cacheHit.get() && urlResult.cacheHit());
    sendComplete(emitter, receivedItems.get(), cacheHit.get());
  }

  private void sendMeta(SseEmitter emitter, MediaStorageSettingsResponse settings, String detail) throws Exception {
    emitter.send(SseEmitter.event().name("meta").data(new MetadataStreamMeta(
        Boolean.TRUE.equals(settings.enabled()), settings.storageDir(), settings.publicUrlPrefix(), detail)));
  }

  private void sendComplete(SseEmitter emitter, int receivedItems, boolean cacheHit) throws Exception {
    emitter.send(SseEmitter.event().name("complete")
        .data(new MetadataStreamComplete(receivedItems, cacheHit)));
  }

  private ResponseEntity<SseEmitter> streamResponse(SseEmitter emitter) {
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noCache())
        .header(HttpHeaders.CONNECTION, "keep-alive")
        .header("X-Accel-Buffering", "no")
        .contentType(MediaType.TEXT_EVENT_STREAM)
        .body(emitter);
  }

  private boolean matchesFilters(LiveMediaItem item, String channel, String type, String query) {
    if (channel != null && !channel.isBlank() && !channel.equals("all")
        && !channel.equals(item.sourceChannelAlias())) {
      return false;
    }
    if (type != null && !type.isBlank() && !type.equals("all") && !matchesType(item, type)) {
      return false;
    }
    if (query == null || query.isBlank()) {
      return true;
    }
    String normalizedQuery = query.trim().toLowerCase(Locale.ROOT);
    return Stream.of(
            item.originalFileName(),
            item.contentType(),
            item.url(),
            item.title(),
            item.description(),
            item.author(),
            item.provider(),
            item.sourceSender(),
            item.sourceChannelAlias(),
            item.sourceChannelName(),
            item.sourceNetwork(),
            item.sourceProtocol())
        .filter(value -> value != null)
        .map(value -> value.toLowerCase(Locale.ROOT))
        .anyMatch(value -> value.contains(normalizedQuery));
  }

  private boolean matchesType(LiveMediaItem item, String type) {
    return switch (type) {
      case "media", "url" -> item.type().equals(type);
      case "image", "video", "audio", "document" -> type.equals(item.mediaType());
      default -> false;
    };
  }

  private boolean canView(BotUserPrincipal principal, String sourceProtocol, String sourceChannelAlias) {
    return sourceChannelAlias != null
        && !sourceChannelAlias.isBlank()
        && accessService.canView(principal, sourceProtocol, sourceChannelAlias);
  }

  public record LiveMediaResponse(
      boolean enabled,
      String storageDir,
      String publicUrlPrefix,
      String detail,
      List<LiveMediaItem> items,
      Integer page,
      Integer pageSize,
      Integer totalItems,
      Integer accessibleItems,
      Boolean hasMore,
      List<String> channels) {

    static LiveMediaResponse from(
        MediaStorageSettingsResponse settings,
        List<LiveMediaItem> items,
        String detail) {
      return new LiveMediaResponse(
          Boolean.TRUE.equals(settings.enabled()),
          settings.storageDir(),
          settings.publicUrlPrefix(),
          detail,
          items == null ? List.of() : items,
          null,
          null,
          null,
          null,
          null,
          null);
    }

    static LiveMediaResponse from(
        MediaStorageSettingsResponse settings,
        Pagination.PageResult<LiveMediaItem> result,
        int accessibleCount,
        List<String> channels,
        Pagination.PageRequest request,
        String detail) {
      boolean paginated = request.paginated();
      return new LiveMediaResponse(
          Boolean.TRUE.equals(settings.enabled()),
          settings.storageDir(),
          settings.publicUrlPrefix(),
          detail,
          result.items(),
          paginated ? result.page() : null,
          paginated ? result.pageSize() : null,
          paginated ? result.totalItems() : null,
          paginated ? accessibleCount : null,
          paginated ? result.hasMore() : null,
          paginated ? channels : null);
    }

    static LiveMediaResponse unavailable(String detail) {
      return new LiveMediaResponse(
          false, null, null, detail, List.of(), null, null, null, null, null, null);
    }
  }

  public record LiveMediaItem(
      String type,
      String id,
      String shortCode,
      Instant createdAt,
      Instant expiresAt,
      String sourceProtocol,
      String sourceNetwork,
      String sourceChannelAlias,
      String sourceChannelName,
      String sourceSender,
      String contentType,
      String mediaType,
      String originalFileName,
      Long sizeBytes,
      String url,
      String provider,
      String title,
      String author,
      String description,
      Duration duration,
      Instant publishedAt,
      Long viewCount) {

    static LiveMediaItem fromMedia(MediaStoreListItem item) {
      return new LiveMediaItem(
          "media",
          item.id(),
          item.shortCode(),
          item.createdAt(),
          item.expiresAt(),
          item.sourceProtocol(),
          item.sourceNetwork(),
          item.sourceChannelAlias(),
          item.sourceChannelName(),
          item.sourceSender(),
          item.contentType(),
          item.mediaType(),
          item.originalFileName(),
          item.sizeBytes(),
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null);
    }

    static LiveMediaItem fromUrl(UrlArchiveListItem item) {
      return new LiveMediaItem(
          "url",
          item.id(),
          item.shortCode(),
          item.createdAt(),
          item.expiresAt(),
          item.sourceProtocol(),
          item.sourceNetwork(),
          item.sourceChannelAlias(),
          item.sourceChannelName(),
          item.sourceSender(),
          null,
          null,
          null,
          null,
          item.url(),
          item.provider(),
          item.title(),
          item.author(),
          item.description(),
          item.duration(),
          item.publishedAt(),
          item.viewCount());
    }
  }
}
