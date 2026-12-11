package org.freakz.web.controller;

import java.io.ByteArrayOutputStream;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import javax.imageio.ImageIO;

import io.micrometer.core.instrument.MeterRegistry;
import org.freakz.common.media.MediaStore;
import org.freakz.common.model.connectionmanager.SendCapturedMediaAnnouncementRequest;
import org.freakz.common.model.engine.system.MediaStorageSettingsResponse;
import org.freakz.common.spring.rest.RestEngineClient;
import org.freakz.common.spring.rest.RestMessageSendClient;
import org.freakz.common.users.BotPermission;
import org.freakz.common.users.ChannelPermissionUtil;
import org.freakz.web.channels.ChannelAccessService;
import org.freakz.web.livechannels.LiveChannelCatalogService;
import org.freakz.web.livechannels.LiveChannelCatalogService.LiveChannelCatalogItem;
import org.freakz.web.media.MediaUploadService;
import org.freakz.web.security.BotUserPrincipal;
import org.freakz.web.security.SecurityConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.ResourceAccessException;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {MediaUploadController.class, MediaController.class})
@Import({SecurityConfig.class, ChannelAccessService.class, MediaUploadService.class})
class MediaUploadControllerTest {
  private static final String API = "/api/web/media-uploads";
  private static final LiveChannelCatalogItem IRC = new LiveChannelCatalogItem("IRC-TEST", "IRC · #test",
      "IRC_CONNECTION", "IRCnet", "channel");
  private static final LiveChannelCatalogItem VIEW_ONLY = new LiveChannelCatalogItem("IRC-VIEW", "IRC · #read",
      "IRC_CONNECTION", "IRCnet", "channel");

  private final BotUserPrincipal uploader = new BotUserPrincipal(7L, "alice", "", "Alice", "", "AliceIRC",
      null, null, null,
      List.of(BotPermission.WEB_USER,
          ChannelPermissionUtil.viewPermission("irc", IRC.echoToAlias()),
          ChannelPermissionUtil.sendPermission("irc", IRC.echoToAlias()),
          ChannelPermissionUtil.viewPermission("irc", VIEW_ONLY.echoToAlias())),
      List.of(new SimpleGrantedAuthority(BotPermission.WEB_USER)));

  @TempDir Path storage;
  @Autowired MockMvc mvc;
  @Autowired @Qualifier("jsonMapper") JsonMapper mapper;
  @MockitoBean RestEngineClient engine;
  @MockitoBean RestMessageSendClient messages;
  @MockitoBean LiveChannelCatalogService catalog;
  @MockitoBean MeterRegistry meterRegistry;
  private byte[] image;

  @BeforeEach
  void setUp() throws Exception {
    var output = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB), "png", output);
    image = output.toByteArray();
    when(engine.getMediaStorageSettings()).thenReturn(ResponseEntity.ok(settings(true)));
    when(catalog.publicChannels()).thenReturn(List.of(IRC, VIEW_ONLY));
    when(catalog.findPublicChannel("irc-test")).thenReturn(Optional.of(IRC));
    when(catalog.findPublicChannel(VIEW_ONLY.echoToAlias())).thenReturn(Optional.of(VIEW_ONLY));
  }

  @Test
  void requiresAuthenticationAndCsrfAndFiltersPostingTargets() throws Exception {
    mvc.perform(get(API + "/options")).andExpect(status().isUnauthorized());
    mvc.perform(multipart(API).file(photo()).with(user(uploader))).andExpect(status().isForbidden());
    mvc.perform(get(API + "/options").with(user(uploader)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.maxBytes").value(1024 * 1024))
        .andExpect(jsonPath("$.channels.length()").value(1))
        .andExpect(jsonPath("$.channels[0].alias").value(IRC.echoToAlias()));
    assertThat(new MediaStore(storage, mapper).listActive()).isEmpty();
    verifyNoInteractions(messages);
  }

  @Test
  void persistsUploadWithRetentionAndServesTheSameBytesFromThePublicLink() throws Exception {
    when(catalog.publicChannels()).thenThrow(new ResourceAccessException("offline"));
    mvc.perform(get(API + "/options").with(user(uploader)))
        .andExpect(status().isOk()).andExpect(jsonPath("$.channelsAvailable").value(false));

    var response = mvc.perform(multipart(API).file(photo()).with(user(uploader)).with(csrf()))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.announcement").value("not_requested"))
        .andReturn().getResponse();
    String url = mapper.readTree(response.getContentAsByteArray()).get("url").asText();
    var stored = new MediaStore(storage, mapper).listActive().getFirst();
    assertThat(url).isEqualTo("https://bot.test/m/" + stored.shortCode());
    assertThat(stored.sourceProtocol()).isEqualTo("web");
    assertThat(stored.sourceSender()).isEqualTo("alice");
    assertThat(stored.sourceChannelAlias()).isNull();
    assertThat(stored.expiresAt()).isBetween(Instant.now().plusSeconds(172790), Instant.now().plusSeconds(172810));

    mvc.perform(get("/m/" + stored.shortCode()))
        .andExpect(status().isOk()).andExpect(content().contentType("image/png")).andExpect(content().bytes(image));
    verifyNoInteractions(messages);
  }

  @Test
  void checksPostingPermissionBeforeSavingAndUsesAuthenticatedIdentityForAnAnnouncement() throws Exception {
    mvc.perform(multipart(API).file(photo()).param("channel", VIEW_ONLY.echoToAlias())
            .with(user(uploader)).with(csrf()))
        .andExpect(status().isForbidden());
    assertThat(new MediaStore(storage, mapper).listActive()).isEmpty();
    verifyNoInteractions(messages);

    mvc.perform(multipart(API).file(photo()).param("channel", "irc-test").param("caption", "Hello")
            .param("username", "somebody-else").with(user(uploader)).with(csrf()))
        .andExpect(status().isCreated()).andExpect(jsonPath("$.announcement").value("sent"));
    var record = new MediaStore(storage, mapper).listActive().getFirst();
    assertThat(record.sourceChannelAlias()).isEqualTo(IRC.echoToAlias());
    assertThat(record.sourceProtocol()).isEqualTo("irc");
    var request = ArgumentCaptor.forClass(SendCapturedMediaAnnouncementRequest.class);
    verify(messages).sendCapturedMediaAnnouncement(request.capture());
    assertThat(request.getValue()).isEqualTo(new SendCapturedMediaAnnouncementRequest(
        "IRC-TEST", "IRC_CONNECTION", "IRCnet", "alice", "AliceIRC", "image", "Hello",
        "https://bot.test/m/" + record.shortCode()));
  }

  @Test
  void keepsTheShareableLinkIfTheAnnouncementFails() throws Exception {
    doThrow(new ResourceAccessException("offline")).when(messages).sendCapturedMediaAnnouncement(any());
    mvc.perform(multipart(API).file(photo()).param("channel", "irc-test").with(user(uploader)).with(csrf()))
        .andExpect(status().isCreated()).andExpect(jsonPath("$.announcement").value("failed"))
        .andExpect(jsonPath("$.url").isString());
    assertThat(new MediaStore(storage, mapper).listActive()).hasSize(1);
  }

  @Test
  void rejectsSpoofedEmptyOversizedAndMultipleFilesBeforeStorage() throws Exception {
    mvc.perform(multipart(API).file(new MockMultipartFile("file", "spoof.png", "image/png", "<html>example</html>".getBytes()))
            .with(user(uploader)).with(csrf())).andExpect(status().isUnsupportedMediaType());
    mvc.perform(multipart(API).file(new MockMultipartFile("file", "empty.png", "image/png", new byte[0]))
            .with(user(uploader)).with(csrf())).andExpect(status().isBadRequest());
    mvc.perform(multipart(API).file(new MockMultipartFile("file", "large.png", "image/png", new byte[1024 * 1024 + 1]))
            .with(user(uploader)).with(csrf())).andExpect(status().isPayloadTooLarge());
    mvc.perform(multipart(API).file(photo()).file(photo()).with(user(uploader)).with(csrf()))
        .andExpect(status().isBadRequest());
    assertThat(new MediaStore(storage, mapper).listActive()).isEmpty();
  }

  @Test
  void refusesUploadsWhenStorageIsDisabled() throws Exception {
    when(engine.getMediaStorageSettings()).thenReturn(ResponseEntity.ok(settings(false)));
    mvc.perform(multipart(API).file(photo()).with(user(uploader)).with(csrf()))
        .andExpect(status().isServiceUnavailable());
    verifyNoInteractions(messages);
  }

  @ParameterizedTest
  @CsvSource({
      "document.pdf, application/pdf, 255044462d312e370a, application/pdf",
      "movie.m4v, video/x-m4v, 00000018667479704d345620000002004d34562069736f6d, video/mp4",
      "movie.webm, video/webm, 1a45dfa39f4286810142f7810142f2810442f381084282847765626d4287810442858102, video/webm",
      "recording.opus, audio/opus, 4f67675300020000000000000000513f9dc4000000001c82b2bd01134f707573486561640101380180bb, audio/opus"
  })
  void recognizesSupportedNonImageFormats(String name, String declaredType, String hex, String storedType) throws Exception {
    var file = new MockMultipartFile("file", name, declaredType, HexFormat.of().parseHex(hex));
    mvc.perform(multipart(API).file(file).with(user(uploader)).with(csrf()))
        .andExpect(status().isCreated());

    assertThat(new MediaStore(storage, mapper).listActive()).singleElement()
        .satisfies(item -> assertThat(item.contentType()).isEqualTo(storedType));
  }

  private MediaStorageSettingsResponse settings(boolean enabled) {
    return new MediaStorageSettingsResponse(enabled, storage.toString(), "https://bot.test/media", 1, 2, true, true, null);
  }

  private MockMultipartFile photo() {
    return new MockMultipartFile("file", "example.png", "image/png", image);
  }
}
