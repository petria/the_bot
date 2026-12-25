package org.freakz.web.media;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;

import org.apache.tika.Tika;
import org.freakz.common.media.MediaStore;
import org.freakz.common.media.MediaStoreCreated;
import org.freakz.common.media.MediaStoreSource;
import org.freakz.common.model.connectionmanager.SendCapturedMediaAnnouncementRequest;
import org.freakz.common.model.engine.system.MediaStorageSettingsResponse;
import org.freakz.common.model.media.MediaStorageChangedEvent;
import org.freakz.common.spring.rest.RestEngineClient;
import org.freakz.common.spring.rest.RestMessageSendClient;
import org.freakz.common.spring.rest.RestBotWebSystemClient;
import org.freakz.common.users.ChannelPermissionUtil;
import org.freakz.web.livechannels.LiveChannelCatalogService.LiveChannelCatalogItem;
import org.freakz.web.security.BotUserPrincipal;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.unit.DataSize;
import org.springframework.web.client.RestClientException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

@Service
public class MediaUploadService {
  public static final int CAPTION_LIMIT = 1000;

  private final RestEngineClient engineClient;
  private final RestMessageSendClient messageClient;
  private final JsonMapper mapper;
  private final MediaMetadataService metadataService;
  private final RestBotWebSystemClient botWebClient;
  private final long multipartLimit;
  private final Tika detector = new Tika();

  public MediaUploadService(RestEngineClient engineClient, RestMessageSendClient messageClient,
      @Qualifier("jsonMapper") JsonMapper mapper,
      @Value("${spring.servlet.multipart.max-file-size:100MB}") String multipartLimit,
      MediaMetadataService metadataService,
      RestBotWebSystemClient botWebClient) {
    this.engineClient = engineClient;
    this.messageClient = messageClient;
    this.mapper = mapper;
    this.multipartLimit = DataSize.parse(multipartLimit).toBytes();
    this.metadataService = metadataService;
    this.botWebClient = botWebClient;
  }

  public MediaStorageSettingsResponse activeSettings() {
    try {
      var response = engineClient.getMediaStorageSettings();
      if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
        return response.getBody();
      }
    } catch (RestClientException ignored) {
      // The upload requires the engine's active media storage settings.
    }
    throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Could not load media storage settings.");
  }

  public long maxFileSize(MediaStorageSettingsResponse settings) {
    int mediaLimit = settings.maxFileSizeMb() == null ? 25 : settings.maxFileSizeMb();
    return Math.min(multipartLimit, DataSize.ofMegabytes(mediaLimit).toBytes());
  }

  public String publicUrlPrefix(MediaStorageSettingsResponse settings) {
    try {
      String prefix = settings.publicUrlPrefix();
      URI uri = URI.create(prefix == null ? "" : prefix);
      if (uri.getHost() != null && ("https".equals(uri.getScheme()) || "http".equals(uri.getScheme()))
          && uri.getRawUserInfo() == null && uri.getRawQuery() == null && uri.getRawFragment() == null
          && settings.storageDir() != null && !settings.storageDir().isBlank()) {
        return prefix;
      }
    } catch (IllegalArgumentException ignored) {
      // A shareable link requires a configured public base URL.
    }
    throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Media storage or its public URL is not configured.");
  }

  public UploadResult storeAndAnnounce(BotUserPrincipal principal, LiveChannelCatalogItem channel,
      MultipartFile file, String caption) {
    if (file == null || file.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose one non-empty file.");
    }
    if (caption.length() > CAPTION_LIMIT) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Image captions may be at most 1,000 characters.");
    }
    MediaStorageSettingsResponse settings = activeSettings();
    if (!Boolean.TRUE.equals(settings.enabled())) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Media storage is disabled.");
    }
    long maxBytes = maxFileSize(settings);
    if (file.getSize() > maxBytes) {
      throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "The file exceeds the upload size limit.");
    }

    try {
      byte[] content = file.getBytes();
      String type = detectedMediaType(content, file.getContentType());
      if (type == null) {
        throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "This file is not a supported image, video, audio file, or PDF.");
      }
      return saveAndAnnounce(principal, channel, content, type, file.getOriginalFilename(), caption, settings);
    } catch (IOException e) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The file could not be saved.", e);
    }
  }

  public UploadResult storeTextAndAnnounce(BotUserPrincipal principal, LiveChannelCatalogItem channel,
      String filename, String text, String caption) {
    if (filename == null || !filename.toLowerCase(java.util.Locale.ROOT).endsWith(".txt")) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A .txt filename is required.");
    }
    if (text == null || text.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Non-empty text is required.");
    }
    if (caption.length() > CAPTION_LIMIT) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Captions may be at most 1,000 characters.");
    }
    MediaStorageSettingsResponse settings = activeSettings();
    if (!Boolean.TRUE.equals(settings.enabled())) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Media storage is disabled.");
    }
    byte[] content = text.getBytes(StandardCharsets.UTF_8);
    if (content.length > maxFileSize(settings)) {
      throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "The file exceeds the upload size limit.");
    }
    return saveAndAnnounce(principal, channel, content, "text/plain", filename, caption, settings);
  }

  private UploadResult saveAndAnnounce(BotUserPrincipal principal, LiveChannelCatalogItem channel,
      byte[] content, String type, String filename, String caption, MediaStorageSettingsResponse settings) {
    String prefix = publicUrlPrefix(settings);
    MediaStoreCreated created;
    try {
      var store = new MediaStore(Path.of(settings.storageDir()), mapper);
      created = store.create(content, type, filename,
          Duration.ofDays(settings.retentionDays() == null ? 30 : settings.retentionDays()),
          new MediaStoreSource(channel == null ? "web" : ChannelPermissionUtil.connectionKey(channel.connectionType()),
              channel == null ? null : channel.network(), channel == null ? null : channel.echoToAlias(),
              channel == null ? null : channel.label(), principal.getUsername()));
      metadataService.invalidate();
      notifyStorageChanged(settings);
    } catch (IOException e) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The file could not be saved.", e);
    }

    String url = created.publicUrl(prefix);
    String announcement = "not_requested";
    if (channel != null) {
      try {
        messageClient.sendCapturedMediaAnnouncement(new SendCapturedMediaAnnouncementRequest(channel.echoToAlias(),
            channel.connectionType(), channel.network(), principal.getUsername(), principal.getIrcNick(),
            MediaStore.mediaTypeLabel(created.contentType()), caption, url));
        announcement = "sent";
      } catch (RestClientException e) {
        announcement = "failed";
      }
    }
    return new UploadResult(url, created.expiresAt(), announcement);
  }

  private void notifyStorageChanged(MediaStorageSettingsResponse settings) {
    try {
      botWebClient.publishMediaStorageChangedAsync(new MediaStorageChangedEvent(
          settings.storageDir(), settings.urlMetadataDir(), settings.urlMetadataMigration()));
    } catch (RuntimeException e) {
      // The local cache has already been invalidated. A TTL remains as a fallback.
    }
  }

  private String detectedMediaType(byte[] content, String declaredType) {
    String detected = detector.detect(content);
    String canonical = switch (detected) {
      case "audio/vnd.wave", "audio/x-wav" -> "audio/wav";
      case "audio/vorbis", "audio/x-oggflac", "audio/x-oggpcm" -> "audio/ogg";
      case "application/ogg" -> content.length > 26 && matches(content, 27 + Byte.toUnsignedInt(content[26]), "OpusHead")
          ? "audio/opus" : null;
      case "application/mp4" -> "audio/mp4".equals(declaredType) ? "audio/mp4" : "video/mp4";
      case "video/x-m4v" -> "video/mp4";
      case "video/quicktime" -> matches(content, 4, "ftyp") && !matches(content, 8, "qt  ") ? "video/mp4" : detected;
      case "application/x-matroska", "video/x-matroska" -> hasWebmHeader(content) ? webmType(declaredType) : null;
      case "video/webm" -> webmType(declaredType);
      default -> detected;
    };
    return "text/plain".equals(canonical) ? null : MediaStore.normalizeContentType(canonical, null);
  }

  private String webmType(String declaredType) {
    return "audio/webm".equals(declaredType) ? "audio/webm" : "video/webm";
  }

  private boolean hasWebmHeader(byte[] content) {
    // Tika's signature identifies the EBML family. The header's DocType distinguishes WebM.
    return new String(content, 0, Math.min(256, content.length), StandardCharsets.ISO_8859_1)
        .contains("B\u0082\u0084webm");
  }

  private boolean matches(byte[] content, int offset, String ascii) {
    byte[] signature = ascii.getBytes(StandardCharsets.US_ASCII);
    return offset + signature.length <= content.length
        && Arrays.equals(content, offset, offset + signature.length, signature, 0, signature.length);
  }

  public record UploadResult(String url, Instant expiresAt, String announcement) {}
}
