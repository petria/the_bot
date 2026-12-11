package org.freakz.web.controller;

import java.util.List;
import java.util.Map;

import org.freakz.common.model.engine.system.MediaStorageSettingsResponse;
import org.freakz.common.users.ChannelPermissionUtil;
import org.freakz.web.channels.ChannelAccessService;
import org.freakz.web.livechannels.LiveChannelCatalogService;
import org.freakz.web.livechannels.LiveChannelCatalogService.LiveChannelCatalogItem;
import org.freakz.web.media.MediaUploadService;
import org.freakz.web.media.MediaUploadService.UploadResult;
import org.freakz.web.security.BotUserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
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

@RestController
@RequestMapping("/api/web/media-uploads")
public class MediaUploadController {

  private final LiveChannelCatalogService catalog;
  private final ChannelAccessService access;
  private final MediaUploadService mediaUpload;

  public MediaUploadController(LiveChannelCatalogService catalog,
      ChannelAccessService access, MediaUploadService mediaUpload) {
    this.catalog = catalog;
    this.access = access;
    this.mediaUpload = mediaUpload;
  }

  @GetMapping("/options")
  public Options options(@AuthenticationPrincipal BotUserPrincipal principal) {
    MediaStorageSettingsResponse settings = mediaUpload.activeSettings();
    long maxBytes = mediaUpload.maxFileSize(settings);
    if (!Boolean.TRUE.equals(settings.enabled())) {
      return new Options(false, maxBytes, false, List.of());
    }

    try {
      return new Options(true, maxBytes, true, catalog.publicChannels().stream()
          .filter(this::supportedChannel)
          .filter(channel -> access.canSend(principal, channel.connectionType(), channel.echoToAlias()))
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
    if (files.size() != 1) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose one non-empty file.");
    }
    LiveChannelCatalogItem channel = alias.isBlank() ? null : requireChannel(principal, alias);
    return mediaUpload.storeAndAnnounce(principal, channel, files.getFirst(), caption);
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

  @ExceptionHandler(ResponseStatusException.class)
  public ResponseEntity<Map<String, String>> uploadError(ResponseStatusException error) {
    return ResponseEntity.status(error.getStatusCode()).body(Map.of("message", error.getReason()));
  }

  public record ChannelOption(String alias, String label) {}
  public record Options(boolean enabled, long maxBytes, boolean channelsAvailable, List<ChannelOption> channels) {}
}
