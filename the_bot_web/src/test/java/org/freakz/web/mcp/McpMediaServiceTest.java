package org.freakz.web.mcp;

import java.nio.file.Path;
import java.time.Instant;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.freakz.common.media.MediaStore;
import org.freakz.common.model.engine.system.MediaStorageSettingsResponse;
import org.freakz.common.spring.rest.*;
import org.freakz.web.channels.ChannelAccessService;
import org.freakz.web.controller.MediaController;
import org.freakz.web.livechannels.LiveChannelCatalogService;
import org.freakz.web.livechannels.LiveChannelCatalogService.LiveChannelCatalogItem;
import org.freakz.web.media.MediaMetadataService;
import org.freakz.web.media.MediaUploadService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class McpMediaServiceTest {
  @TempDir Path directory;
  final JsonMapper mapper = JsonMapper.builder().findAndAddModules().build();
  final RestEngineClient engine = mock(RestEngineClient.class);
  final RestMessageSendClient messages = mock(RestMessageSendClient.class);
  final LiveChannelCatalogService channels = mock(LiveChannelCatalogService.class);
  final MediaMetadataService metadata = mock(MediaMetadataService.class);
  McpMediaService service;

  @BeforeEach
  void setup() {
    settings(true, "https://bot.test/media");
    var uploads = new MediaUploadService(engine, messages, mapper, "1KB", metadata,
        mock(RestBotWebSystemClient.class));
    service = new McpMediaService(uploads, channels, new ChannelAccessService());
    when(channels.findPublicChannel("IRC-HOKANTHEBOT")).thenReturn(Optional.of(
        new LiveChannelCatalogItem("IRC-HOKANTHEBOT", "#HokanTheBot", "IRC_CONNECTION", "IRCNet", "channel")));
  }

  void settings(boolean enabled, String prefix) {
    when(engine.getMediaStorageSettings()).thenReturn(ResponseEntity.ok(new MediaStorageSettingsResponse(
        enabled, directory.toString(), prefix, 1, 7, true, true, "OK")));
  }

  McpAgent agent(McpTokenScope scope) {
    return new McpAgent("test", Set.of(scope), McpTokenService.permissionsFor(Set.of(scope)));
  }

  @Test
  void servesExactUnicodeAndHtmlAsInlinePlainTextWithConfiguredExpiry() throws Exception {
    String text = "  ää雪\n<script>alert(1)</script>\n ";
    Instant before = Instant.now();
    var result = service.createText(Map.of("filename", "../notes.txt", "text", text), agent(McpTokenScope.COMMAND));
    String code = result.url().substring(result.url().lastIndexOf('/') + 1);
    var response = new MediaController(engine, mapper).getShortMedia(code);
    assertThat(response.getStatusCode().value()).isEqualTo(200);
    assertThat(response.getHeaders().getContentType().toString()).isEqualTo("text/plain;charset=UTF-8");
    assertThat(response.getHeaders().getContentDisposition().getType()).isEqualTo("inline");
    assertThat(response.getHeaders().getContentDisposition().getFilename()).isEqualTo(".._notes.txt");
    assertThat(((FileSystemResource) response.getBody()).getContentAsString(java.nio.charset.StandardCharsets.UTF_8)).isEqualTo(text);
    assertThat(result.expiresAt()).isBetween(before.plus(Duration.ofDays(7)), Instant.now().plus(Duration.ofDays(7)));
    assertThat(result.announcement()).isEqualTo("not_requested");
    verifyNoInteractions(messages);
    verify(metadata).invalidate();
  }

  @Test
  void announcesAsScopedAgentAndKeepsFileAfterAnnouncementFailure() throws Exception {
    var args = Map.<String, Object>of("filename", "notes.txt", "text", "hello", "announceToChannel", "IRC-HOKANTHEBOT", "caption", "test");
    var sent = service.createText(args, agent(McpTokenScope.ADMIN));
    assertThat(sent.announcement()).isEqualTo("sent");
    verify(messages).sendCapturedMediaAnnouncement(argThat(r -> r.username().equals("mcp-agent")
        && r.echoToAlias().equals("IRC-HOKANTHEBOT") && r.caption().equals("test") && r.publicUrl().equals(sent.url())));
    doThrow(new RestClientException("offline")).when(messages).sendCapturedMediaAnnouncement(any());
    var failed = service.createText(args, agent(McpTokenScope.COMMAND));
    assertThat(failed.announcement()).isEqualTo("failed");
    String code = failed.url().substring(failed.url().lastIndexOf('/') + 1);
    assertThat(new MediaStore(directory, mapper).readPublicByShortCode(code)).isPresent();
  }

  @Test
  void rejectsReadScopeAndInvalidChannelBeforeCreatingFile() {
    var args = Map.<String, Object>of("filename", "notes.txt", "text", "hello");
    assertThatThrownBy(() -> service.createText(args, agent(McpTokenScope.READ))).isInstanceOf(SecurityException.class);
    assertThatThrownBy(() -> service.createText(Map.of("filename", "notes.txt", "text", "hello", "announceToChannel", "missing"), agent(McpTokenScope.COMMAND))).hasMessageContaining("unavailable");
    var restricted = new McpAgent("restricted", Set.of(McpTokenScope.COMMAND), java.util.List.of());
    assertThatThrownBy(() -> service.createText(Map.of("filename", "notes.txt", "text", "hello", "announceToChannel", "IRC-HOKANTHEBOT"), restricted)).hasMessageContaining("permission");
    assertThat(directory.resolve("files")).doesNotExist();
  }

  @Test
  void validatesTextSettingsAndUtf8ByteLimitBeforeWriting() {
    for (var args : java.util.List.of(Map.of("filename", "x.html", "text", "hello"),
        Map.of("filename", "x.txt", "text", ""), Map.of("filename", "x.txt", "text", "雪".repeat(400)),
        Map.of("filename", "x.txt", "text", "hello", "caption", "x".repeat(1001)))) {
      assertThatThrownBy(() -> service.createText(Map.copyOf(args), agent(McpTokenScope.COMMAND))).isInstanceOf(RuntimeException.class);
    }
    settings(false, "https://bot.test/media");
    assertThatThrownBy(() -> service.createText(Map.of("filename", "x.txt", "text", "hello"), agent(McpTokenScope.COMMAND))).hasMessageContaining("disabled");
    settings(true, "");
    assertThatThrownBy(() -> service.createText(Map.of("filename", "x.txt", "text", "hello"), agent(McpTokenScope.COMMAND))).hasMessageContaining("not configured");
    assertThat(directory.resolve("files")).doesNotExist();
  }
}
