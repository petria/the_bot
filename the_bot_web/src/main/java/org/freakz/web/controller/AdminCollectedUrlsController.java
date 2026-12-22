package org.freakz.web.controller;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import org.freakz.common.model.engine.system.MediaStorageSettingsResponse;
import org.freakz.common.spring.rest.RestEngineClient;
import org.freakz.common.urlarchive.UrlArchiveListItem;
import org.freakz.common.urlarchive.UrlArchiveStore;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import tools.jackson.databind.json.JsonMapper;

@RestController
@RequestMapping("/api/web/admin/collected-urls")
public class AdminCollectedUrlsController {

  private final RestEngineClient engineClient;
  private final JsonMapper jsonMapper;

  public AdminCollectedUrlsController(RestEngineClient engineClient, JsonMapper jsonMapper) {
    this.engineClient = engineClient;
    this.jsonMapper = jsonMapper;
  }

  @GetMapping
  public CollectedUrlsResponse getCollectedUrls(
      @RequestParam(required = false) Integer page,
      @RequestParam(required = false) Integer pageSize,
      @RequestParam(required = false) String provider,
      @RequestParam(required = false) String query) {
    Pagination.PageRequest pageRequest = Pagination.request(page, pageSize);
    try {
      ResponseEntity<MediaStorageSettingsResponse> response = engineClient.getMediaStorageSettings();
      MediaStorageSettingsResponse settings = response.getBody();
      if (!response.getStatusCode().is2xxSuccessful() || settings == null) {
        return CollectedUrlsResponse.unavailable("Could not load media storage settings");
      }
      if (!Boolean.TRUE.equals(settings.enabled())) {
        return CollectedUrlsResponse.from(settings, List.of(), "Media storage is disabled");
      }
      if (settings.storageDir() == null || settings.storageDir().isBlank()) {
        return CollectedUrlsResponse.from(settings, List.of(), "Media storage directory is not configured");
      }
      List<UrlArchiveListItem> accessibleItems = urlArchiveStore(settings).listActive();
      int accessibleCount = accessibleItems.size();
      List<String> providers = accessibleItems.stream()
          .map(item -> item.provider() == null || item.provider().isBlank() ? "Web" : item.provider())
          .distinct()
          .sorted()
          .toList();
      List<UrlArchiveListItem> filteredItems = accessibleItems.stream()
          .filter(item -> matchesFilters(item, provider, query))
          .toList();
      Pagination.PageResult<UrlArchiveListItem> pageResult = Pagination.paginate(filteredItems, pageRequest);
      return CollectedUrlsResponse.from(
          settings, pageResult, accessibleCount, providers, pageRequest, settings.detail());
    } catch (Exception e) {
      return CollectedUrlsResponse.unavailable(e.getMessage());
    }
  }

  public CollectedUrlsResponse getCollectedUrls() {
    return getCollectedUrls(null, null, null, null);
  }

  private UrlArchiveStore urlArchiveStore(MediaStorageSettingsResponse settings) {
    Path storageDir = Path.of(settings.storageDir());
    Path metadataDir = settings.urlMetadataDir() == null || settings.urlMetadataDir().isBlank()
        ? storageDir.resolve("url-metadata")
        : Path.of(settings.urlMetadataDir());
    if (Boolean.TRUE.equals(settings.urlMetadataMigration())) {
      return new UrlArchiveStore(
          storageDir, metadataDir, storageDir.resolve("url-metadata"), jsonMapper, Clock.systemUTC());
    }
    return new UrlArchiveStore(storageDir, metadataDir, jsonMapper);
  }

  private boolean matchesFilters(UrlArchiveListItem item, String provider, String query) {
    String itemProvider = item.provider() == null || item.provider().isBlank() ? "Web" : item.provider();
    if (provider != null && !provider.isBlank() && !provider.equals("all") && !provider.equals(itemProvider)) {
      return false;
    }
    if (query == null || query.isBlank()) {
      return true;
    }
    String normalizedQuery = query.trim().toLowerCase(Locale.ROOT);
    return Stream.of(
            item.url(),
            item.title(),
            item.description(),
            item.author(),
            item.sourceSender(),
            item.sourceChannelAlias(),
            item.sourceChannelName(),
            item.sourceNetwork(),
            item.sourceProtocol(),
            item.provider())
        .filter(value -> value != null)
        .map(value -> value.toLowerCase(Locale.ROOT))
        .anyMatch(value -> value.contains(normalizedQuery));
  }

  public record CollectedUrlsResponse(
      boolean enabled,
      String storageDir,
      String detail,
      List<UrlArchiveListItem> items,
      Integer page,
      Integer pageSize,
      Integer totalItems,
      Integer accessibleItems,
      Boolean hasMore,
      List<String> providers) {

    static CollectedUrlsResponse from(
        MediaStorageSettingsResponse settings,
        List<UrlArchiveListItem> items,
        String detail) {
      return new CollectedUrlsResponse(
          Boolean.TRUE.equals(settings.enabled()),
          settings.storageDir(),
          detail,
          items == null ? List.of() : items,
          null,
          null,
          null,
          null,
          null,
          null);
    }

    static CollectedUrlsResponse from(
        MediaStorageSettingsResponse settings,
        Pagination.PageResult<UrlArchiveListItem> result,
        int accessibleCount,
        List<String> providers,
        Pagination.PageRequest request,
        String detail) {
      boolean paginated = request.paginated();
      return new CollectedUrlsResponse(
          Boolean.TRUE.equals(settings.enabled()),
          settings.storageDir(),
          detail,
          result.items(),
          paginated ? result.page() : null,
          paginated ? result.pageSize() : null,
          paginated ? result.totalItems() : null,
          paginated ? accessibleCount : null,
          paginated ? result.hasMore() : null,
          paginated ? providers : null);
    }

    static CollectedUrlsResponse unavailable(String detail) {
      return new CollectedUrlsResponse(
          false, null, detail, List.of(), null, null, null, null, null, null);
    }
  }
}
