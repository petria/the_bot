package org.freakz.web.controller;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.apache.tika.Tika;
import org.freakz.common.media.MediaStore;
import org.freakz.common.media.MediaStoreCreated;
import org.freakz.common.media.MediaStoreSource;
import org.freakz.common.model.connectionmanager.SendCapturedMediaAnnouncementRequest;
import org.freakz.common.model.engine.system.MediaStorageSettingsResponse;
import org.freakz.common.spring.rest.RestEngineClient;
import org.freakz.common.spring.rest.RestMessageSendClient;
import org.freakz.common.users.ChannelPermissionUtil;
import org.freakz.web.channels.ChannelAccessService;
import org.freakz.web.livechannels.LiveChannelCatalogService;
import org.freakz.web.livechannels.LiveChannelCatalogService.LiveChannelCatalogItem;
import org.freakz.web.security.BotUserPrincipal;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.unit.DataSize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClientException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

@RestController
@RequestMapping("/api/web/media-uploads")
public class MediaUploadController {

  private static final String WEB_SOURCE = "web";
  private static final int CAPTION_LIMIT = 1000;

  private final RestEngineClient engineClient;
  private final RestMessageSendClient messageClient;
  private final LiveChannelCatalogService catalog;
  private final ChannelAccessService access;
  private final JsonMapper mapper;
  private final long multipartLimit;
  private final Tika detector = new Tika();

  public MediaUploadController(RestEngineClient engineClient, RestMessageSendClient messageClient,
      LiveChannelCatalogService catalog, ChannelAccessService access, @Qualifier("jsonMapper") JsonMapper mapper,
      @Value("${spring.servlet.multipart.max-file-size:100MB}") String multipartLimit) {
    this.engineClient = engineClient;
    this.messageClient = messageClient;
    this.catalog = catalog;
    this.access = access;
    this.mapper = mapper;
    this.multipartLimit = DataSize.parse(multipartLimit).toBytes();
  }

  @GetMapping("/options")
  public Options options(@AuthenticationPrincipal BotUserPrincipal principal) {
    MediaStorageSettingsResponse settings = settings();
    long maxBytes = maxFileSize(settings);
    if (!Boolean.TRUE.equals(settings.enabled())) {
      return new Options(false, maxBytes, false, List.of());
    }

    try {
      return new Options(true, maxBytes, true, catalog.publicChannels().stream()
          .filter(channel -> supportedChannel(channel) && access.canSend(principal, channel.connectionType(), channel.echoToAlias()))
          .map(channel -> new ChannelOption(channel.echoToAlias(), channel.label()))
          .toList());
    } catch (RestClientException e) {
      return new Options(true, maxBytes, false, List.of());
    }
  }

  @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @ResponseStatus(HttpStatus.CREATED)
  public UploadResult upload(@AuthenticationPrincipal BotUserPrincipal principal,
      @RequestParam("file") List<MultipartFile> files,
      @RequestParam(name = "channel", defaultValue = "") String alias,
      @RequestParam(defaultValue = "") String caption) {
    if (files.size() != 1 || files.getFirst().isEmpty()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose one non-empty file.");
    }
    if (caption.length() > CAPTION_LIMIT) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Image captions may be at most 1,000 characters.");
    }
    LiveChannelCatalogItem channel = alias.isBlank() ? null : requireChannel(principal, alias);
    MediaStorageSettingsResponse settings = settings();
    if (!Boolean.TRUE.equals(settings.enabled())) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Media storage is disabled.");
    }

    MultipartFile file = files.getFirst();
    long maxBytes = maxFileSize(settings);
    if (file.getSize() > maxBytes) {
      throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "The file exceeds the upload size limit.");
    }

    String prefix = publicUrlPrefix(settings);
    MediaStoreCreated created;
    try {
      byte[] content = file.getBytes();
      String type = detectedMediaType(content, file.getContentType());
      if (type == null) {
        throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "This file is not a supported image, video, audio file, or PDF.");
      }
      var store = new MediaStore(Path.of(settings.storageDir()), mapper);
      created = store.create(content, type, file.getOriginalFilename(),
          Duration.ofDays(settings.retentionDays() == null ? 30 : settings.retentionDays()),
          new MediaStoreSource(channel == null ? WEB_SOURCE : ChannelPermissionUtil.connectionKey(channel.connectionType()),
              channel == null ? null : channel.network(), channel == null ? null : channel.echoToAlias(),
              channel == null ? null : channel.label(), principal.getUsername()));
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

  private MediaStorageSettingsResponse settings() {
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

  private long maxFileSize(MediaStorageSettingsResponse settings) {
    int mediaLimit = settings.maxFileSizeMb() == null ? 25 : settings.maxFileSizeMb();
    return Math.min(multipartLimit, DataSize.ofMegabytes(mediaLimit).toBytes());
  }

  private boolean supportedChannel(LiveChannelCatalogItem channel) {
    return ChannelPermissionUtil.isSupportedConnectionKey(channel.connectionType());
  }

  private LiveChannelCatalogItem requireChannel(BotUserPrincipal principal, String alias) {
    try {
      var channel = catalog.findPublicChannel(alias).filter(this::supportedChannel)
          .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "The selected channel is unavailable."));
      access.requireSend(principal, channel.connectionType(), channel.echoToAlias());
      return channel;
    } catch (RestClientException e) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Could not verify the selected channel.", e);
    }
  }

  private String publicUrlPrefix(MediaStorageSettingsResponse settings) {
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
    return MediaStore.normalizeContentType(canonical, null);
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

  @ExceptionHandler(ResponseStatusException.class)
  public ResponseEntity<Map<String, String>> uploadError(ResponseStatusException error) {
    return ResponseEntity.status(error.getStatusCode()).body(Map.of("message", error.getReason()));
  }

  public record ChannelOption(String alias, String label) {}
  public record Options(boolean enabled, long maxBytes, boolean channelsAvailable, List<ChannelOption> channels) {}
  public record UploadResult(String url, Instant expiresAt, String announcement) {}
}
