package org.freakz.web.controller;

import org.freakz.common.model.connectionmanager.ChannelUser;
import org.freakz.common.model.connectionmanager.ChannelUsersByEchoToAliasRequest;
import org.freakz.common.model.connectionmanager.ChannelUsersByEchoToAliasResponse;
import org.freakz.common.model.connectionmanager.IrcOperatorModeRequest;
import org.freakz.common.model.connectionmanager.IrcOperatorModeResponse;
import org.freakz.common.model.connectionmanager.IrcTopicSetResponse;
import org.freakz.common.model.connectionmanager.IrcTopicStateResponse;
import org.freakz.common.model.connectionmanager.IrcTopicWebSetRequest;
import org.freakz.common.model.connectionmanager.IrcModeStateResponse;
import org.freakz.common.model.connectionmanager.IrcModeSetResponse;
import org.freakz.common.model.connectionmanager.IrcModeWebSetRequest;
import org.freakz.common.model.engine.livechannel.LiveChannelEvent;
import org.freakz.common.model.engine.livechannel.LiveChannelEventsResponse;
import org.freakz.common.model.engine.livechannel.LiveChannelSendRequest;
import org.freakz.common.model.engine.livechannel.LiveChannelSendResponse;
import org.freakz.common.model.users.User;
import org.freakz.common.spring.rest.RestConnectionManagerClient;
import org.freakz.common.spring.rest.RestEngineClient;
import org.freakz.common.users.BotPermission;
import org.freakz.common.users.ChannelPermissionUtil;
import org.freakz.web.channels.ChannelAccessService;
import org.freakz.web.config.AdminConnectionConfigService;
import org.freakz.web.config.AdminConnectionConfigService.LiveChannelSettingsDto;
import org.freakz.web.livechannels.LiveChannelCatalogService;
import org.freakz.web.media.MediaUploadService;
import org.freakz.web.security.BotUserPrincipal;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AdminLiveChannelsControllerTest {

  @Test
  void eventsFetchesChannelEventsFromEngine() {
    RestEngineClient engineClient = mock(RestEngineClient.class);
    LiveChannelEventsResponse events = new LiveChannelEventsResponse(
        List.of(new LiveChannelEvent(1, 10, 20, "IRC-HOKANDEV", "petria", "id", "hello", "irc", "IRCNet", "channel", "chat", null)));
    when(engineClient.getLiveChannelEvents("IRC-HOKANDEV", 5)).thenReturn(ResponseEntity.ok(events));
    AdminLiveChannelsController controller = controller(engineClient);

    LiveChannelEventsResponse response = controller.events(principal("petria"), "IRC-HOKANDEV", 5);

    assertThat(response.events()).hasSize(1);
    verify(engineClient).getLiveChannelEvents("IRC-HOKANDEV", 5);
  }

  @Test
  void streamReturnsSseResponseForValidAlias() {
    RestEngineClient engineClient = mock(RestEngineClient.class);
    when(engineClient.liveChannelEventStreamUri("IRC-HOKANDEV", 5))
        .thenReturn(URI.create("http://bot-engine:8100/api/hokan/engine/internal/live-channels/stream?echoToAlias=IRC-HOKANDEV&afterId=5"));
    when(engineClient.internalRequest(org.mockito.ArgumentMatchers.any())).thenAnswer(invocation -> invocation.getArgument(0));
    AdminLiveChannelsController controller = controller(engineClient);

    ResponseEntity<SseEmitter> response = controller.stream(principal("petria"), "IRC-HOKANDEV", 5);

    assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
    assertThat(response.getHeaders().getContentType().toString()).isEqualTo("text/event-stream");
    assertThat(response.getHeaders().getFirst("X-Accel-Buffering")).isEqualTo("no");
    assertThat(response.getBody()).isNotNull();
    verify(engineClient).liveChannelEventStreamUri("IRC-HOKANDEV", 5);
  }

  @Test
  void streamRequiresTargetAlias() {
    AdminLiveChannelsController controller = controller(mock(RestEngineClient.class));

    assertThatThrownBy(() -> controller.stream(principal("petria"), " ", 0))
        .isInstanceOf(ResponseStatusException.class)
        .extracting("statusCode.value")
        .isEqualTo(400);
  }

  @Test
  void eventsRequiresViewPermission() {
    AdminLiveChannelsController controller = controller(mock(RestEngineClient.class));

    assertThatThrownBy(() -> controller.events(principal("viewer", BotPermission.WEB_USER), "IRC-HOKANDEV", 0))
        .isInstanceOf(ResponseStatusException.class)
        .extracting("statusCode.value")
        .isEqualTo(403);
  }


  @Test
  void sendUsesAuthenticatedUsernameAndIgnoresRequestUsername() {
    RestEngineClient engineClient = mock(RestEngineClient.class);
    when(engineClient.sendLiveChannelMessage(org.mockito.ArgumentMatchers.any()))
        .thenReturn(ResponseEntity.ok(new LiveChannelSendResponse(true, "IRC-HOKANDEV", "petria@web-ui>: hello")));
    AdminLiveChannelsController controller = controller(engineClient);

    LiveChannelSendResponse response = controller.send(
        principal("petria"),
        new LiveChannelSendRequest("IRC-HOKANDEV", "spoofed", "hello"));

    assertThat(response.sent()).isTrue();
    ArgumentCaptor<LiveChannelSendRequest> captor = ArgumentCaptor.forClass(LiveChannelSendRequest.class);
    verify(engineClient).sendLiveChannelMessage(captor.capture());
    assertThat(captor.getValue().echoToAlias()).isEqualTo("IRC-HOKANDEV");
    assertThat(captor.getValue().webUsername()).isEqualTo("petria");
    assertThat(captor.getValue().message()).isEqualTo("hello");
  }

  @Test
  void sendRequiresTargetAndMessage() {
    AdminLiveChannelsController controller = controller(mock(RestEngineClient.class));

    assertThatThrownBy(() -> controller.send(principal("petria"), new LiveChannelSendRequest(" ", null, "hello")))
        .isInstanceOf(ResponseStatusException.class)
        .extracting("statusCode.value")
        .isEqualTo(400);

    assertThatThrownBy(() -> controller.send(principal("petria"), new LiveChannelSendRequest("IRC-HOKANDEV", null, " ")))
        .isInstanceOf(ResponseStatusException.class)
        .extracting("statusCode.value")
        .isEqualTo(400);
  }

  @Test
  void sendRequiresSendPermission() {
    AdminLiveChannelsController controller = controller(mock(RestEngineClient.class));

    assertThatThrownBy(() -> controller.send(
        principal("viewer", BotPermission.WEB_USER, "live-channels.view.irc-hokandev"),
        new LiveChannelSendRequest("IRC-HOKANDEV", null, "hello")))
        .isInstanceOf(ResponseStatusException.class)
        .extracting("statusCode.value")
        .isEqualTo(403);
  }

  @Test
  void usersFetchesChannelUsersFromConnectionManager() {
    RestConnectionManagerClient connectionManagerClient = mock(RestConnectionManagerClient.class);
    ChannelUsersByEchoToAliasResponse users = new ChannelUsersByEchoToAliasResponse(
        List.of(ChannelUser.builder().nick("petria").account("petria").build()));
    when(connectionManagerClient.getChannelUsersByEchoToAlias(new ChannelUsersByEchoToAliasRequest("IRC-HOKANDEV")))
        .thenReturn(ResponseEntity.ok(users));
    AdminLiveChannelsController controller = new AdminLiveChannelsController(
        mock(RestEngineClient.class),
        connectionManagerClient,
        new ChannelAccessService(),
        mock(LiveChannelCatalogService.class),
        mock(AdminConnectionConfigService.class),
        mock(MediaUploadService.class));

    ChannelUsersByEchoToAliasResponse response = controller.users(principal("petria"), "IRC-HOKANDEV");

    assertThat(response.getChannelUsers()).hasSize(1);
    verify(connectionManagerClient).getChannelUsersByEchoToAlias(new ChannelUsersByEchoToAliasRequest("IRC-HOKANDEV"));
  }

  @Test
  void ircOperatorModeUpdatesSelectedUsers() {
    RestConnectionManagerClient connectionManagerClient = mock(RestConnectionManagerClient.class);
    IrcOperatorModeResponse result = new IrcOperatorModeResponse(
        "IRC-HOKANDEV", true, true, List.of("petria"), List.of(), null);
    when(connectionManagerClient.setIrcOperatorMode(new IrcOperatorModeRequest(
        "IRC-HOKANDEV", List.of("petria"), true))).thenReturn(result);
    LiveChannelCatalogService catalogService = mock(LiveChannelCatalogService.class);
    when(catalogService.findPublicChannel("IRC-HOKANDEV")).thenReturn(Optional.of(
        new LiveChannelCatalogService.LiveChannelCatalogItem(
            "IRC-HOKANDEV", "#hokandev", "IRC_CONNECTION", "IRCNet", "channel")));
    AdminLiveChannelsController controller = new AdminLiveChannelsController(
        mock(RestEngineClient.class),
        connectionManagerClient,
        new ChannelAccessService(),
        catalogService,
        mock(AdminConnectionConfigService.class),
        mock(MediaUploadService.class));

    IrcOperatorModeResponse response = controller.setIrcOperatorMode(
        principal("petria", "channel.mode.irc.irc-hokandev"),
        new AdminLiveChannelsController.IrcOperatorModeUpdateRequest("IRC-HOKANDEV", List.of("petria"), true));

    assertThat(response.changed()).containsExactly("petria");
    verify(connectionManagerClient).setIrcOperatorMode(new IrcOperatorModeRequest(
        "IRC-HOKANDEV", List.of("petria"), true));
  }

  @Test
  void ircOperatorModeRequiresModePermission() {
    LiveChannelCatalogService catalogService = mock(LiveChannelCatalogService.class);
    when(catalogService.findPublicChannel("IRC-HOKANDEV")).thenReturn(Optional.of(
        new LiveChannelCatalogService.LiveChannelCatalogItem(
            "IRC-HOKANDEV", "#hokandev", "IRC_CONNECTION", "IRCNet", "channel")));
    AdminLiveChannelsController controller = new AdminLiveChannelsController(
        mock(RestEngineClient.class),
        mock(RestConnectionManagerClient.class),
        new ChannelAccessService(),
        catalogService,
        mock(AdminConnectionConfigService.class),
        mock(MediaUploadService.class));

    assertThatThrownBy(() -> controller.setIrcOperatorMode(
        principal("viewer", BotPermission.WEB_USER, "channels.view.irc.irc-hokandev"),
        new AdminLiveChannelsController.IrcOperatorModeUpdateRequest("IRC-HOKANDEV", List.of("petria"), false)))
        .isInstanceOf(ResponseStatusException.class)
        .extracting("statusCode.value")
        .isEqualTo(403);
  }

  @Test
  void topicReturnsLiveStateAndEditabilityForChannelAdmin() {
    RestConnectionManagerClient connectionManagerClient = mock(RestConnectionManagerClient.class);
    when(connectionManagerClient.getIrcTopicStates()).thenReturn(List.of(
        new IrcTopicStateResponse("IRC-HOKANDEV", "#hokandev", true,
            "saved topic", "live topic", true, true, false)));
    LiveChannelCatalogService catalogService = ircCatalog();
    AdminLiveChannelsController controller = new AdminLiveChannelsController(
        mock(RestEngineClient.class),
        connectionManagerClient,
        new ChannelAccessService(),
        catalogService,
        mock(AdminConnectionConfigService.class),
        mock(MediaUploadService.class));

    AdminLiveChannelsController.LiveChannelTopicResponse response = controller.topic(
        principal("petria"), "IRC-HOKANDEV");

    assertThat(response.currentTopic()).isEqualTo("live topic");
    assertThat(response.configuredTopic()).isEqualTo("saved topic");
    assertThat(response.editable()).isTrue();
  }

  @Test
  void topicIsReadOnlyForViewerWithoutChannelAdminPermission() {
    RestConnectionManagerClient connectionManagerClient = mock(RestConnectionManagerClient.class);
    when(connectionManagerClient.getIrcTopicStates()).thenReturn(List.of(
        new IrcTopicStateResponse("IRC-HOKANDEV", "#hokandev", true,
            "saved topic", "live topic", true, true, false)));
    AdminLiveChannelsController controller = new AdminLiveChannelsController(
        mock(RestEngineClient.class),
        connectionManagerClient,
        new ChannelAccessService(),
        ircCatalog(),
        mock(AdminConnectionConfigService.class),
        mock(MediaUploadService.class));

    AdminLiveChannelsController.LiveChannelTopicResponse response = controller.topic(
        principal("viewer", BotPermission.WEB_USER, "channels.view.irc.irc-hokandev"),
        "IRC-HOKANDEV");

    assertThat(response.editable()).isFalse();
  }

  @Test
  void topicSaveUsesAuthenticatedUsernameAndEnginePolicy() {
    RestEngineClient engineClient = mock(RestEngineClient.class);
    when(engineClient.setIrcTopicFromWeb(new IrcTopicWebSetRequest(
        "IRC-HOKANDEV", "updated topic", "petria"))).thenReturn(
        new IrcTopicSetResponse("IRC-HOKANDEV", "#hokandev", true, false, "updated topic", null));
    AdminLiveChannelsController controller = new AdminLiveChannelsController(
        engineClient,
        mock(RestConnectionManagerClient.class),
        new ChannelAccessService(),
        ircCatalog(),
        mock(AdminConnectionConfigService.class),
        mock(MediaUploadService.class));

    IrcTopicSetResponse response = controller.saveTopic(
        principal("petria"),
        new AdminLiveChannelsController.IrcTopicUpdateRequest("IRC-HOKANDEV", "updated topic"));

    assertThat(response.topic()).isEqualTo("updated topic");
    verify(engineClient).setIrcTopicFromWeb(new IrcTopicWebSetRequest(
        "IRC-HOKANDEV", "updated topic", "petria"));
  }

  @Test
  void topicActionsRejectNonIrcChannels() {
    LiveChannelCatalogService catalogService = mock(LiveChannelCatalogService.class);
    when(catalogService.findPublicChannel("DISCORD-TEST")).thenReturn(Optional.of(
        new LiveChannelCatalogService.LiveChannelCatalogItem(
            "DISCORD-TEST", "Discord test", "DISCORD_CONNECTION", "DiscordNetwork", "channel")));
    AdminLiveChannelsController controller = new AdminLiveChannelsController(
        mock(RestEngineClient.class),
        mock(RestConnectionManagerClient.class),
        new ChannelAccessService(),
        catalogService,
        mock(AdminConnectionConfigService.class),
        mock(MediaUploadService.class));

    assertThatThrownBy(() -> controller.topic(principal("petria"), "DISCORD-TEST"))
        .isInstanceOf(ResponseStatusException.class)
        .extracting("statusCode.value")
        .isEqualTo(400);
  }

  @Test
  void modeReturnsLiveStateAndAllowsChannelAdminEdit() {
    RestConnectionManagerClient connectionManagerClient = mock(RestConnectionManagerClient.class);
    when(connectionManagerClient.getIrcModeStates()).thenReturn(List.of(
        new IrcModeStateResponse("IRC-HOKANDEV", "#hokandev", true,
            "+st", "+st", true, true, false)));
    RestEngineClient engineClient = mock(RestEngineClient.class);
    when(engineClient.setIrcModesFromWeb(new IrcModeWebSetRequest(
        "IRC-HOKANDEV", "+nst", "petria"))).thenReturn(
        new IrcModeSetResponse("IRC-HOKANDEV", "#hokandev", true, "+nst", null));
    AdminLiveChannelsController controller = new AdminLiveChannelsController(
        engineClient, connectionManagerClient, new ChannelAccessService(), ircCatalog(),
        mock(AdminConnectionConfigService.class),
        mock(MediaUploadService.class));

    AdminLiveChannelsController.LiveChannelModeResponse state = controller.mode(
        principal("petria"), "IRC-HOKANDEV");
    IrcModeSetResponse response = controller.saveMode(
        principal("petria"), new AdminLiveChannelsController.IrcModeUpdateRequest("IRC-HOKANDEV", "+nst"));

    assertThat(state.currentModes()).isEqualTo("+st");
    assertThat(state.editable()).isTrue();
    assertThat(response.modes()).isEqualTo("+nst");
    verify(engineClient).setIrcModesFromWeb(new IrcModeWebSetRequest("IRC-HOKANDEV", "+nst", "petria"));
  }

  @Test
  void channelsExposeConfiguredMediaUploadFlag() {
    LiveChannelCatalogService catalogService = mock(LiveChannelCatalogService.class);
    when(catalogService.publicChannels()).thenReturn(List.of(
        new LiveChannelCatalogService.LiveChannelCatalogItem(
            "IRC-HOKANDEV", "#hokandev", "IRC_CONNECTION", "IRCNet", "channel")));
    AdminConnectionConfigService configService = mock(AdminConnectionConfigService.class);
    when(configService.readChannelSettingsOrNull("IRC_CONNECTION", "IRCNet", "IRC-HOKANDEV"))
        .thenReturn(new LiveChannelSettingsDto(false, false, false, false, false, false, true));
    AdminLiveChannelsController controller = new AdminLiveChannelsController(
        mock(RestEngineClient.class),
        mock(RestConnectionManagerClient.class),
        new ChannelAccessService(),
        catalogService,
        configService,
        mock(MediaUploadService.class));

    AdminLiveChannelsController.LiveChannelsResponse response = controller.channels(principal("petria"));

    assertThat(response.channels()).singleElement()
        .satisfies(channel -> assertThat(channel.mediaUploadEnabled()).isTrue());
  }

  @Test
  void settingsSavePersistsMediaUploadFlag() {
    AdminConnectionConfigService configService = mock(AdminConnectionConfigService.class);
    AdminLiveChannelsController controller = new AdminLiveChannelsController(
        mock(RestEngineClient.class),
        mock(RestConnectionManagerClient.class),
        new ChannelAccessService(),
        ircCatalog(),
        configService,
        mock(MediaUploadService.class));

    controller.saveSettings(principal("petria"),
        new AdminLiveChannelsController.LiveChannelSettingsUpdateRequest(
            "IRC-HOKANDEV", true, false, false, false, false, false, true));

    ArgumentCaptor<LiveChannelSettingsDto> captor = ArgumentCaptor.forClass(LiveChannelSettingsDto.class);
    verify(configService).saveAndApplyChannelSettings(
        eq("IRC_CONNECTION"), eq("IRCNet"), eq("IRC-HOKANDEV"), captor.capture());
    assertThat(captor.getValue().mediaUploadEnabled()).isTrue();
  }

  @Test
  void mediaUploadRequiresEnabledToggleAndSendPermission() {
    AdminConnectionConfigService configService = mock(AdminConnectionConfigService.class);
    when(configService.readChannelSettingsOrNull("IRC_CONNECTION", "IRCNet", "IRC-HOKANDEV"))
        .thenReturn(new LiveChannelSettingsDto(false, false, false, false, false, false, false));
    MediaUploadService mediaUploadService = mock(MediaUploadService.class);
    AdminLiveChannelsController controller = new AdminLiveChannelsController(
        mock(RestEngineClient.class),
        mock(RestConnectionManagerClient.class),
        new ChannelAccessService(),
        ircCatalog(),
        configService,
        mediaUploadService);

    assertThatThrownBy(() -> controller.uploadMedia(principal("petria"), "IRC-HOKANDEV", photo(), ""))
        .isInstanceOf(ResponseStatusException.class)
        .extracting("statusCode.value")
        .isEqualTo(403);
    assertThatThrownBy(() -> controller.uploadMedia(
        principal("viewer", BotPermission.WEB_USER,
            ChannelPermissionUtil.viewPermission("irc", "IRC-HOKANDEV")),
        "IRC-HOKANDEV", photo(), ""))
        .isInstanceOf(ResponseStatusException.class)
        .extracting("statusCode.value")
        .isEqualTo(403);
    verifyNoInteractions(mediaUploadService);
  }

  @Test
  void mediaUploadStoresAndAnnouncesWhenChannelToggleEnabled() {
    AdminConnectionConfigService configService = mock(AdminConnectionConfigService.class);
    when(configService.readChannelSettingsOrNull("IRC_CONNECTION", "IRCNet", "IRC-HOKANDEV"))
        .thenReturn(new LiveChannelSettingsDto(false, false, false, false, false, false, true));
    MediaUploadService mediaUploadService = mock(MediaUploadService.class);
    when(mediaUploadService.storeAndAnnounce(any(), any(), any(), any()))
        .thenReturn(new MediaUploadService.UploadResult("https://bot.test/m/abc123", Instant.now(), "sent"));
    AdminLiveChannelsController controller = new AdminLiveChannelsController(
        mock(RestEngineClient.class),
        mock(RestConnectionManagerClient.class),
        new ChannelAccessService(),
        ircCatalog(),
        configService,
        mediaUploadService);
    MockMultipartFile file = photo();

    MediaUploadService.UploadResult response = controller.uploadMedia(principal("petria"), "IRC-HOKANDEV", file, "look");

    assertThat(response.announcement()).isEqualTo("sent");
    verify(mediaUploadService).storeAndAnnounce(any(BotUserPrincipal.class), any(), same(file), eq("look"));
  }

  private MockMultipartFile photo() {
    return new MockMultipartFile("file", "example.png", "image/png", new byte[] {1, 2, 3});
  }

  private LiveChannelCatalogService ircCatalog() {
    LiveChannelCatalogService catalogService = mock(LiveChannelCatalogService.class);
    when(catalogService.findPublicChannel("IRC-HOKANDEV")).thenReturn(Optional.of(
        new LiveChannelCatalogService.LiveChannelCatalogItem(
            "IRC-HOKANDEV", "#hokandev", "IRC_CONNECTION", "IRCNet", "channel")));
    return catalogService;
  }

  private AdminLiveChannelsController controller(RestEngineClient engineClient) {
    return new AdminLiveChannelsController(
        engineClient,
        mock(RestConnectionManagerClient.class),
        new ChannelAccessService(),
        mock(LiveChannelCatalogService.class),
        mock(AdminConnectionConfigService.class),
        mock(MediaUploadService.class));
  }

  private BotUserPrincipal principal(String username) {
    return principal(username, BotPermission.ALL);
  }

  private BotUserPrincipal principal(String username, String... permissions) {
    User user = User.builder()
        .username(username)
        .password("$2a$10$abcdefghijklmnopqrstuv")
        .permissions(List.of(permissions))
        .build();
    user.setId(7L);
    return BotUserPrincipal.from(user, List.of(permissions).stream()
        .map(SimpleGrantedAuthority::new)
        .map(GrantedAuthority.class::cast)
        .toList());
  }
}
