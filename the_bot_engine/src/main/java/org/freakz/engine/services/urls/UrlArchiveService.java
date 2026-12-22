package org.freakz.engine.services.urls;

import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;

import org.freakz.common.chat.ChatIdentityUtil;
import org.freakz.common.model.media.MediaStorageChangedEvent;
import org.freakz.common.model.botconfig.Channel;
import org.freakz.common.model.engine.EngineRequest;
import org.freakz.common.model.engine.system.MediaStorageSettingsResponse;
import org.freakz.common.spring.rest.RestBotWebSystemClient;
import org.freakz.common.urlarchive.UrlArchiveSource;
import org.freakz.common.urlarchive.UrlArchiveStore;
import org.freakz.engine.services.media.MediaStorageSettingsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import tools.jackson.databind.json.JsonMapper;

@Service
public class UrlArchiveService {

  private static final Logger log = LoggerFactory.getLogger(UrlArchiveService.class);

  private final MediaStorageSettingsService mediaStorageSettingsService;
  private final JsonMapper jsonMapper;
  private final RestBotWebSystemClient botWebClient;

  public UrlArchiveService(MediaStorageSettingsService mediaStorageSettingsService, JsonMapper jsonMapper) {
    this(mediaStorageSettingsService, jsonMapper, null);
  }

  @Autowired
  public UrlArchiveService(
      MediaStorageSettingsService mediaStorageSettingsService,
      JsonMapper jsonMapper,
      RestBotWebSystemClient botWebClient) {
    this.mediaStorageSettingsService = mediaStorageSettingsService;
    this.jsonMapper = jsonMapper;
    this.botWebClient = botWebClient;
  }

  public void archive(UrlResolution resolution, EngineRequest request, Channel channel) {
    if (resolution == null) {
      return;
    }
    archive(resolution.url(), resolution, request, channel);
  }

  public void archive(URI url, UrlResolution resolution, EngineRequest request, Channel channel) {
    if (url == null) {
      return;
    }
    try {
      MediaStorageSettingsResponse settings = mediaStorageSettingsService.getSettings();
      if (settings == null || !Boolean.TRUE.equals(settings.enabled()) || settings.storageDir() == null || settings.storageDir().isBlank()) {
        return;
      }
      int retentionDays = settings.retentionDays() == null ? 30 : settings.retentionDays();
      urlArchiveStore(settings).create(
          url.toString(),
          resolution == null ? null : resolution.provider(),
          resolution == null ? null : resolution.title(),
          resolution == null ? null : resolution.author(),
          resolution == null ? null : resolution.description(),
          resolution == null ? null : resolution.duration(),
          resolution == null ? null : resolution.publishedAt(),
          resolution == null ? null : resolution.viewCount(),
          resolution == null ? java.util.Map.of() : resolution.attributes(),
          Duration.ofDays(retentionDays),
          new UrlArchiveSource(
              ChatIdentityUtil.sanitize(request.getChatProtocol(), ChatIdentityUtil.resolveProtocol(request.getNetwork())),
              request.getNetwork(),
              request.getEchoToAlias(),
              channel == null ? null : channel.getName(),
              request.getFromSender()));
      notifyStorageChanged(settings);
    } catch (Exception e) {
      log.warn("Unable to archive URL {}: {}", url, e.getMessage());
      log.debug("URL archive failure", e);
    }
  }

  private void notifyStorageChanged(MediaStorageSettingsResponse settings) {
    if (botWebClient == null) {
      return;
    }
    try {
      botWebClient.publishMediaStorageChangedAsync(new MediaStorageChangedEvent(
          settings.storageDir(), settings.urlMetadataDir(), settings.urlMetadataMigration()));
    } catch (RuntimeException e) {
      log.debug("Unable to publish media storage change: {}", e.getMessage());
    }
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
}
