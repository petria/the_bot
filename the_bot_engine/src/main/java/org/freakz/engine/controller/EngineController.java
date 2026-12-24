package org.freakz.engine.controller;

import org.freakz.common.enums.TopCountsEnum;
import org.freakz.common.model.connectionmanager.SendMessageByEchoToAliasResponse;
import org.freakz.common.model.stats.LiveCountsSnapshot;
import org.freakz.common.model.engine.EngineRequest;
import org.freakz.common.model.engine.EngineResponse;
import org.freakz.common.model.engine.mcp.McpCommandRequest;
import org.freakz.common.model.engine.mcp.McpToolRequest;
import org.freakz.common.model.engine.aicommand.AiCommandConfigResponse;
import org.freakz.common.model.engine.livechannel.LiveChannelSendRequest;
import org.freakz.common.model.engine.livechannel.LiveChannelSendResponse;
import org.freakz.common.model.engine.notify.UserNotifyRule;
import org.freakz.common.model.engine.notify.UserNotifyRuleListResponse;
import org.freakz.common.model.engine.system.HermesSettingsRequest;
import org.freakz.common.model.engine.system.HermesSettingsResponse;
import org.freakz.common.model.engine.system.HermesFallbackModelsResponse;
import org.freakz.common.model.engine.system.HermesFallbackSettingsResponse;
import org.freakz.common.model.engine.system.HermesModelDiscoveryRequest;
import org.freakz.common.model.engine.system.HermesFallbackUpdateRequest;
import org.freakz.common.model.engine.system.HermesBackendConfigResponse;
import org.freakz.common.model.engine.system.HermesBackendConfigUpdateRequest;
import org.freakz.common.model.engine.system.MediaStorageSettingsResponse;
import org.freakz.common.model.engine.system.MediaStorageUpdateRequest;
import org.freakz.common.model.connectionmanager.IrcTopicEventRequest;
import org.freakz.common.model.connectionmanager.IrcTopicEventResponse;
import org.freakz.common.model.connectionmanager.IrcTopicSetResponse;
import org.freakz.common.model.connectionmanager.IrcTopicWebSetRequest;
import org.freakz.common.model.connectionmanager.IrcModeEventRequest;
import org.freakz.common.model.connectionmanager.IrcModeEventResponse;
import org.freakz.common.model.connectionmanager.IrcModeSetResponse;
import org.freakz.common.model.connectionmanager.IrcModeWebSetRequest;
import org.freakz.common.model.security.WebLoginFailedEvent;
import org.freakz.common.model.users.GetUsersResponse;
import org.freakz.common.model.users.User;
import org.freakz.engine.commands.BotEngine;
import org.freakz.engine.commands.CommandCatalogService;
import org.freakz.engine.commands.ai.AiCommandRegistryService;
import org.freakz.engine.commands.util.UserAndReply;
import org.freakz.engine.config.ConfigService;
import org.freakz.engine.data.service.UsersService;
import org.freakz.engine.services.ai.commands.AiCommandToolRegistry;
import org.freakz.engine.services.connections.ConnectionManagerService;
import org.freakz.engine.services.ai.hermes.HermesSettingsService;
import org.freakz.engine.services.ai.hermes.HermesFallbackManagerService;
import org.freakz.engine.services.howto.HowtoIndexService;
import org.freakz.engine.services.console.ConsoleOutputService;
import org.freakz.engine.services.livechannel.LiveChannelEventService;
import org.freakz.engine.services.media.MediaStorageSettingsService;
import org.freakz.engine.services.irc.IrcOperatorManagementService;
import org.freakz.engine.services.irc.IrcTopicManagementService;
import org.freakz.engine.services.irc.IrcModeManagementService;
import org.freakz.engine.services.notifications.PrivateChatAlertService;
import org.freakz.engine.services.notifications.WebLoginSecurityAlertService;
import org.freakz.engine.services.notifications.UserNotifyRuleService;
import org.freakz.engine.services.topcounter.LiveCountEventService;
import org.freakz.engine.services.topcounter.TopCountService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

@RestController
@RequestMapping("/api/hokan/engine")
public class EngineController {

  private static final Logger log = LoggerFactory.getLogger(EngineController.class);
  private static final ScheduledExecutorService liveChannelSseHeartbeatExecutor =
      Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "live-channel-sse-heartbeat");
        thread.setDaemon(true);
        return thread;
      });

  @ExceptionHandler(RestClientResponseException.class)
  public ResponseEntity<String> upstreamRestError(RestClientResponseException e) {
    String body = e.getResponseBodyAsString();
    if (body == null || body.isBlank()) {
      body = "{\"message\":\"Upstream service request failed\"}";
    }
    return ResponseEntity.status(e.getStatusCode())
        .contentType(MediaType.APPLICATION_JSON)
        .body(body);
  }

  @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
  public ResponseEntity<ErrorResponse> badRequest(RuntimeException e) {
    Throwable cause = e.getCause();
    return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage(), cause == null ? null : cause.getMessage()));
  }

  @ExceptionHandler(SecurityException.class)
  public ResponseEntity<ErrorResponse> forbidden(SecurityException e) {
    return ResponseEntity.status(HttpStatus.FORBIDDEN).body(new ErrorResponse(e.getMessage(), null));
  }

  private final BotEngine botEngine;
  private final TopCountService countService;
  private final LiveCountEventService liveCountEventService;
  private final JsonMapper jsonMapper;

  private final UsersService usersService;

  private final ConnectionManagerService connectionManagerService;
  private final ConfigService configService;
  private final WebLoginSecurityAlertService webLoginSecurityAlertService;
  private final CommandCatalogService commandCatalogService;
  private final HermesSettingsService hermesSettingsService;
  private final HermesFallbackManagerService hermesFallbackManagerService;
  private final AiCommandRegistryService aiCommandRegistryService;
  private final AiCommandToolRegistry aiCommandToolRegistry;
  private final UserNotifyRuleService userNotifyRuleService;
  private final HowtoIndexService howtoIndexService;
  private final ConsoleOutputService consoleOutputService;
  private final LiveChannelEventService liveChannelEventService;
  private final PrivateChatAlertService privateChatAlertService;
  private final MediaStorageSettingsService mediaStorageSettingsService;
  private final IrcOperatorManagementService ircOperatorManagementService;
  private final IrcTopicManagementService ircTopicManagementService;
  @org.springframework.beans.factory.annotation.Autowired(required = false)
  private IrcModeManagementService ircModeManagementService;

  public EngineController(
      BotEngine botEngine,
      TopCountService countService,
      UsersService usersService,
      ConnectionManagerService connectionManagerService,
      ConfigService configService,
      WebLoginSecurityAlertService webLoginSecurityAlertService,
      CommandCatalogService commandCatalogService,
      HermesSettingsService hermesSettingsService,
      HermesFallbackManagerService hermesFallbackManagerService,
      AiCommandRegistryService aiCommandRegistryService,
      AiCommandToolRegistry aiCommandToolRegistry,
      UserNotifyRuleService userNotifyRuleService,
      HowtoIndexService howtoIndexService,
      ConsoleOutputService consoleOutputService,
      LiveChannelEventService liveChannelEventService,
      PrivateChatAlertService privateChatAlertService,
      MediaStorageSettingsService mediaStorageSettingsService,
      IrcOperatorManagementService ircOperatorManagementService,
      IrcTopicManagementService ircTopicManagementService,
      LiveCountEventService liveCountEventService,
      JsonMapper jsonMapper) {
    this.botEngine = botEngine;
    this.countService = countService;
    this.liveCountEventService = liveCountEventService;
    this.usersService = usersService;
    this.connectionManagerService = connectionManagerService;
    this.configService = configService;
    this.webLoginSecurityAlertService = webLoginSecurityAlertService;
    this.commandCatalogService = commandCatalogService;
    this.hermesSettingsService = hermesSettingsService;
    this.hermesFallbackManagerService = hermesFallbackManagerService;
    this.aiCommandRegistryService = aiCommandRegistryService;
    this.aiCommandToolRegistry = aiCommandToolRegistry;
    this.userNotifyRuleService = userNotifyRuleService;
    this.howtoIndexService = howtoIndexService;
    this.consoleOutputService = consoleOutputService;
    this.liveChannelEventService = liveChannelEventService;
    this.privateChatAlertService = privateChatAlertService;
    this.mediaStorageSettingsService = mediaStorageSettingsService;
    this.ircOperatorManagementService = ircOperatorManagementService;
    this.ircTopicManagementService = ircTopicManagementService;
    this.jsonMapper = jsonMapper;
  }

  @PostMapping("/handle_request")
  public ResponseEntity<?> handleEngineRequest(@RequestBody EngineRequest request) throws Exception {
//        log.debug("request: {}", request);
//        log.debug(">>> Start handle");
    this.liveChannelEventService.recordInbound(request);
    this.userNotifyRuleService.processInboundMessage(request);
    this.countService.calculateTopCounters(request);
    UserAndReply reply = this.botEngine.handleEngineRequest(request, true);
    EngineResponse response
        = EngineResponse.builder()
        .message(reply.getReplyMessage())
        .user(reply.getUser())
        .build();
//        log.debug("<<<< handle done");
    return ResponseEntity.ok(response);
  }

  @PostMapping("/internal/mcp/command")
  public ResponseEntity<EngineResponse> handleMcpCommand(@RequestBody McpCommandRequest request) throws Exception {
    if (request == null) {
      throw new IllegalArgumentException("MCP command request is required");
    }
    EngineRequest engineRequest = mcpRequest(
        request.username(), request.command(), request.echoToAlias(), request.fromConnectionId());
    UserAndReply reply = botEngine.handleMcpCommand(engineRequest, request.scopes(), request.network());
    return ResponseEntity.ok(EngineResponse.builder()
        .message(reply.getReplyMessage())
        .user(reply.getUser())
        .build());
  }

  @PostMapping("/internal/mcp/tools")
  public ResponseEntity<String> handleMcpTool(@RequestBody McpToolRequest request) {
    if (request == null) {
      throw new IllegalArgumentException("MCP tool request is required");
    }
    EngineRequest engineRequest = mcpRequest(
        request.username(), "", request.echoToAlias(), request.fromConnectionId());
    User user = botEngine.resolveMcpUser(engineRequest, request.scopes(), false);
    engineRequest.setUser(user);
    if (request.network() != null && !request.network().isBlank()) {
      engineRequest.setNetwork(request.network().trim());
    }
    String result = aiCommandToolRegistry.execute(
        request.tool(), jsonMapper.valueToTree(request.arguments()), engineRequest);
    return ResponseEntity.ok(result);
  }

  private EngineRequest mcpRequest(
      String username, String command, String echoToAlias, Integer fromConnectionId) {
    return EngineRequest.builder()
        .timestamp(System.currentTimeMillis())
        .command(command == null ? "" : command)
        .network("BOT_MCP_CLIENT")
        .chatProtocol("mcp")
        .chatType("channel")
        .fromSender(username)
        .fromSenderId("MCP:" + (username == null ? "" : username))
        .fromConnectionId(fromConnectionId == null ? -1 : fromConnectionId)
        .echoToAlias(echoToAlias)
        .replyTo(echoToAlias)
        .isPrivateChannel(true)
        .build();
  }


  @GetMapping("/get_users")
  public ResponseEntity<?> handleGetUsers() {
    List<User> all = (List<User>) usersService.findAll();
    GetUsersResponse response = new GetUsersResponse(all);
    return ResponseEntity.ok(response);
  }

  @GetMapping("/commands")
  public ResponseEntity<?> getCommands() {
    return ResponseEntity.ok(commandCatalogService.getCommands());
  }

  @PostMapping("/internal/irc/operators/reconcile")
  public ResponseEntity<?> reconcileIrcOperators(@RequestParam String echoToAlias) {
    return ResponseEntity.ok(ircOperatorManagementService.reconcile(echoToAlias));
  }

  @PostMapping("/internal/irc/operators/reconcile-all")
  public ResponseEntity<?> reconcileAllIrcOperators() {
    return ResponseEntity.ok(ircOperatorManagementService.reconcileAll());
  }

  @GetMapping("/howto/index")
  public ResponseEntity<?> getHowtoIndex() {
    return ResponseEntity.ok(howtoIndexService.summary());
  }

  @GetMapping("/howto/search")
  public ResponseEntity<?> searchHowtoIndex(
      @RequestParam String q,
      @RequestParam(defaultValue = "5") int limit) {
    return ResponseEntity.ok(howtoIndexService.search(q, limit));
  }

  @GetMapping("/internal/console/events")
  public ResponseEntity<?> getConsoleEvents(
      @RequestParam String sessionKey,
      @RequestParam(defaultValue = "0") long afterId) {
    return ResponseEntity.ok(consoleOutputService.eventsAfter(sessionKey, afterId));
  }

  @GetMapping(value = "/internal/console/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  public SseEmitter streamConsoleEvents(
      @RequestParam String sessionKey,
      @RequestParam(defaultValue = "0") long afterId) {
    String key = trim(sessionKey);
    if (key.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Session key is required");
    }
    SseEmitter emitter = new SseEmitter(0L);
    try {
      emitter.send(SseEmitter.event().comment("connected"));
    } catch (IOException e) {
      emitter.completeWithError(e);
      return emitter;
    }
    ConsoleOutputService.ConsoleSubscription subscription = consoleOutputService.subscribe(key, afterId, event -> {
      try {
        emitter.send(SseEmitter.event()
            .id(String.valueOf(event.id()))
            .name("message")
            .data(event));
      } catch (IOException | IllegalStateException e) {
        emitter.completeWithError(e);
      }
    });
    ScheduledFuture<?> heartbeat = liveChannelSseHeartbeatExecutor.scheduleAtFixedRate(() -> {
      try {
        emitter.send(SseEmitter.event().comment("heartbeat"));
      } catch (IOException | IllegalStateException e) {
        emitter.completeWithError(e);
      }
    }, 25, 25, TimeUnit.SECONDS);
    Runnable cleanup = () -> {
      heartbeat.cancel(true);
      subscription.close();
    };
    emitter.onCompletion(cleanup);
    emitter.onTimeout(cleanup);
    emitter.onError(error -> cleanup.run());
    return emitter;
  }

  @GetMapping("/internal/live-channels/events")
  public ResponseEntity<?> getLiveChannelEvents(
      @RequestParam String echoToAlias,
      @RequestParam(defaultValue = "0") long afterId) {
    return ResponseEntity.ok(liveChannelEventService.eventsAfter(echoToAlias, afterId));
  }

  @GetMapping(value = "/internal/live-channels/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  public SseEmitter streamLiveChannelEvents(
      @RequestParam String echoToAlias,
      @RequestParam(defaultValue = "0") long afterId) {
    String alias = trim(echoToAlias);
    if (alias.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Channel alias is required");
    }
    SseEmitter emitter = new SseEmitter(0L);
    try {
      emitter.send(SseEmitter.event().comment("connected"));
    } catch (IOException e) {
      emitter.completeWithError(e);
      return emitter;
    }
    LiveChannelEventService.LiveChannelSubscription subscription = liveChannelEventService.subscribe(alias, afterId, event -> {
      try {
        emitter.send(SseEmitter.event()
            .id(String.valueOf(event.id()))
            .name("message")
            .data(event));
      } catch (IOException | IllegalStateException e) {
        emitter.completeWithError(e);
      }
    });
    ScheduledFuture<?> heartbeat = liveChannelSseHeartbeatExecutor.scheduleAtFixedRate(() -> {
      try {
        emitter.send(SseEmitter.event().comment("heartbeat"));
      } catch (IOException | IllegalStateException e) {
        emitter.completeWithError(e);
      }
    }, 25, 25, TimeUnit.SECONDS);
    Runnable cleanup = () -> {
      heartbeat.cancel(true);
      subscription.close();
    };
    emitter.onCompletion(cleanup);
    emitter.onTimeout(cleanup);
    emitter.onError(error -> cleanup.run());
    return emitter;
  }

  @GetMapping("/internal/live-counts")
  public ResponseEntity<LiveCountsSnapshot> getLiveCounts(
      @RequestParam String network,
      @RequestParam String counterKey) {
    TopCountsEnum counter = liveCountCounter(counterKey);
    return ResponseEntity.ok(liveCountEventService.getSnapshot(
        liveCountPart(network, "Network"),
        counter));
  }

  @GetMapping(value = "/internal/live-counts/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  public SseEmitter streamLiveCounts(
      @RequestParam String network,
      @RequestParam String counterKey) {
    String normalizedNetwork = liveCountPart(network, "Network");
    TopCountsEnum counter = liveCountCounter(counterKey);
    SseEmitter emitter = new SseEmitter(0L);
    try {
      emitter.send(SseEmitter.event().comment("connected"));
    } catch (IOException e) {
      emitter.completeWithError(e);
      return emitter;
    }
    LiveCountEventService.LiveCountSubscription subscription = liveCountEventService.subscribe(
        normalizedNetwork,
        counter,
        event -> {
          try {
            emitter.send(SseEmitter.event().name("snapshot").data(event));
          } catch (IOException | IllegalStateException e) {
            emitter.completeWithError(e);
          }
        });
    ScheduledFuture<?> heartbeat = liveChannelSseHeartbeatExecutor.scheduleAtFixedRate(() -> {
      try {
        emitter.send(SseEmitter.event().comment("heartbeat"));
      } catch (IOException | IllegalStateException e) {
        emitter.completeWithError(e);
      }
    }, 25, 25, TimeUnit.SECONDS);
    Runnable cleanup = () -> {
      heartbeat.cancel(true);
      subscription.close();
    };
    emitter.onCompletion(cleanup);
    emitter.onTimeout(cleanup);
    emitter.onError(error -> cleanup.run());
    return emitter;
  }

  @PostMapping("/internal/live-channels/send")
  public ResponseEntity<?> sendLiveChannelMessage(@RequestBody LiveChannelSendRequest request) {
    String echoToAlias = trim(request == null ? null : request.echoToAlias());
    String webUsername = trim(request == null ? null : request.webUsername());
    String message = trim(request == null ? null : request.message());
    if (echoToAlias.isBlank() || webUsername.isBlank() || message.isBlank()) {
      return ResponseEntity.badRequest().body(new LiveChannelSendResponse(false, null, "Missing target or message"));
    }

    String formattedMessage = "<" + webUsername + "@web-ui>: " + message;
    SendMessageByEchoToAliasResponse response =
        connectionManagerService.sendMessageByEchoToAlias(formattedMessage, echoToAlias);
    if (response == null || response.getSentTo() == null) {
      return ResponseEntity.internalServerError().body(new LiveChannelSendResponse(false, null, "send failed"));
    }
    if (response.getSentTo().startsWith("NOK:")) {
      return ResponseEntity.badRequest().body(new LiveChannelSendResponse(false, response.getSentTo(), response.getSentTo()));
    }

    liveChannelEventService.recordWebOutbound(echoToAlias, webUsername, formattedMessage);
    return ResponseEntity.ok(new LiveChannelSendResponse(true, response.getSentTo(), formattedMessage));
  }

  @PostMapping("/internal/users/reload")
  public ResponseEntity<Void> reloadUsers() {
    usersService.reloadUsers();
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/internal/config/reload")
  public ResponseEntity<String> reloadConfig() {
    try {
      configService.reloadConfig();
      return ResponseEntity.ok("OK");
    } catch (Exception e) {
      log.error("Config reload failed: {}", e.getMessage(), e);
      return ResponseEntity.internalServerError().body(e.getMessage());
    }
  }

  @PostMapping("/internal/irc/topic-event")
  public ResponseEntity<IrcTopicEventResponse> handleIrcTopicEvent(
      @RequestBody IrcTopicEventRequest request) {
    return ResponseEntity.ok(ircTopicManagementService.handleTopicEvent(request));
  }

  @PostMapping("/internal/irc/topic")
  public ResponseEntity<IrcTopicSetResponse> setIrcTopicFromWeb(
      @RequestBody IrcTopicWebSetRequest request) {
    User user = ircTopicManagementService.findUser(request == null ? null : request.username());
    String echoToAlias = request == null ? null : request.echoToAlias();
    if (!ircTopicManagementService.canSetTopic(echoToAlias, user)) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
    }
    IrcTopicSetResponse response = ircTopicManagementService.setTopic(
        echoToAlias,
        request.topic(),
        EngineRequest.builder().user(user).build());
    if (response.error() != null) {
      return ResponseEntity.badRequest().body(response);
    }
    return ResponseEntity.ok(response);
  }

  @PostMapping("/internal/irc/mode-event")
  public ResponseEntity<IrcModeEventResponse> handleIrcModeEvent(
      @RequestBody IrcModeEventRequest request) {
    return ResponseEntity.ok(ircModeManagementService.handleModeEvent(request));
  }

  @PostMapping("/internal/irc/modes")
  public ResponseEntity<IrcModeSetResponse> setIrcModesFromWeb(
      @RequestBody IrcModeWebSetRequest request) {
    User user = ircModeManagementService.findUser(request == null ? null : request.username());
    String echoToAlias = request == null ? null : request.echoToAlias();
    if (!ircModeManagementService.canSetMode(echoToAlias, user)) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
    }
    IrcModeSetResponse response = ircModeManagementService.setModes(
        echoToAlias,
        request.modes(),
        EngineRequest.builder().user(user).build());
    if (response.error() != null) {
      return ResponseEntity.badRequest().body(response);
    }
    return ResponseEntity.ok(response);
  }

  private String trim(String value) {
    return value == null ? "" : value.trim();
  }

  private TopCountsEnum liveCountCounter(String counterKey) {
    TopCountsEnum counter = TopCountsEnum.getByKeyOrPrettyName(trim(counterKey));
    if (counter == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown live count counter");
    }
    return counter;
  }

  private String liveCountPart(String value, String label) {
    String trimmed = trim(value);
    if (trimmed.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, label + " is required");
    }
    return trimmed;
  }

  @GetMapping("/internal/ai-commands")
  public ResponseEntity<AiCommandConfigResponse> getAiCommands() {
    return ResponseEntity.ok(new AiCommandConfigResponse(
        aiCommandRegistryService.configFile().getAbsolutePath(),
        aiCommandRegistryService.currentConfig(),
        aiCommandToolRegistry.availableToolNames()));
  }

  @PostMapping("/internal/ai-commands/reload")
  public ResponseEntity<AiCommandConfigResponse> reloadAiCommands() {
    return ResponseEntity.ok(new AiCommandConfigResponse(
        aiCommandRegistryService.configFile().getAbsolutePath(),
        aiCommandRegistryService.reload(),
        aiCommandToolRegistry.availableToolNames()));
  }

  @GetMapping("/internal/system/hermes")
  public ResponseEntity<HermesSettingsResponse> getHermesSettings() {
    return ResponseEntity.ok(hermesSettingsService.getSettings());
  }

  @PostMapping("/internal/system/hermes")
  public ResponseEntity<HermesSettingsResponse> updateHermesSettings(@RequestBody HermesSettingsRequest request) {
    return ResponseEntity.ok(hermesSettingsService.selectProfile(request));
  }

  @GetMapping("/internal/system/hermes/fallback")
  public ResponseEntity<HermesFallbackSettingsResponse> getHermesFallback() {
    return ResponseEntity.ok(hermesFallbackManagerService.getSettings());
  }

  @PostMapping("/internal/system/hermes/fallback/models")
  public ResponseEntity<HermesFallbackModelsResponse> getHermesFallbackModels(
      @RequestBody HermesModelDiscoveryRequest request) {
    return ResponseEntity.ok(hermesFallbackManagerService.getModels(request));
  }

  @PutMapping("/internal/system/hermes/fallback")
  public ResponseEntity<HermesFallbackSettingsResponse> updateHermesFallback(
      @RequestBody HermesFallbackUpdateRequest request) {
    return ResponseEntity.ok(hermesFallbackManagerService.update(request));
  }

  @GetMapping("/internal/system/hermes/backends")
  public ResponseEntity<HermesBackendConfigResponse> getHermesBackendConfig() {
    return ResponseEntity.ok(hermesFallbackManagerService.getBackendConfig());
  }

  @PutMapping("/internal/system/hermes/backends")
  public ResponseEntity<HermesBackendConfigResponse> updateHermesBackendConfig(
      @RequestBody HermesBackendConfigUpdateRequest request) {
    HermesBackendConfigResponse before = hermesFallbackManagerService.getBackendConfig();
    HermesBackendConfigResponse after = hermesFallbackManagerService.updateBackendConfig(request);
    notifyAiSystemModeChanged(before, after, request);
    return ResponseEntity.ok(after);
  }

  @GetMapping("/internal/system/media-storage")
  public ResponseEntity<MediaStorageSettingsResponse> getMediaStorageSettings() {
    return ResponseEntity.ok(mediaStorageSettingsService.getSettings());
  }

  @PutMapping("/internal/system/media-storage")
  public ResponseEntity<MediaStorageSettingsResponse> updateMediaStorageSettings(
      @RequestBody MediaStorageUpdateRequest request) {
    return ResponseEntity.ok(mediaStorageSettingsService.update(request));
  }

  private void notifyAiSystemModeChanged(
      HermesBackendConfigResponse before,
      HermesBackendConfigResponse after,
      HermesBackendConfigUpdateRequest request) {
    String beforeMode = normalizeAiSystemMode(before == null ? null : before.systemMode());
    String afterMode = normalizeAiSystemMode(after == null ? null : after.systemMode());
    if (beforeMode.equals(afterMode)) {
      return;
    }
    String actor = request == null || request.requestedBy() == null || request.requestedBy().isBlank()
        ? "unknown"
        : request.requestedBy().trim();
    if ("off".equals(afterMode)) {
      privateChatAlertService.sendAlertToConfiguredTargets(
          "ALERT: AI system disabled by %s. AI commands and AI chat are unavailable.".formatted(actor));
    } else {
      privateChatAlertService.sendAlertToConfiguredTargets(
          "ALERT: AI system enabled by %s. AI routes are active again.".formatted(actor));
    }
  }

  private String normalizeAiSystemMode(String value) {
    return value == null || value.isBlank() ? "enabled" : value.trim().toLowerCase();
  }

  public record ErrorResponse(String message, String detail) {
  }

  @PostMapping("/internal/security/web-login-failed")
  public ResponseEntity<Void> webLoginFailed(@RequestBody WebLoginFailedEvent event) {
    webLoginSecurityAlertService.notifyFailedLogin(event);
    return ResponseEntity.noContent().build();
  }

  @GetMapping("/internal/user-notify-rules")
  public ResponseEntity<UserNotifyRuleListResponse> getUserNotifyRules(@RequestParam String username) {
    return ResponseEntity.ok(userNotifyRuleService.list(username));
  }

  @PostMapping("/internal/user-notify-rules")
  public ResponseEntity<UserNotifyRule> createUserNotifyRule(
      @RequestParam String username,
      @RequestBody UserNotifyRule rule) {
    return ResponseEntity.ok(userNotifyRuleService.create(username, rule));
  }

  @PutMapping("/internal/user-notify-rules/{id}")
  public ResponseEntity<UserNotifyRule> updateUserNotifyRule(
      @RequestParam String username,
      @PathVariable String id,
      @RequestBody UserNotifyRule rule) {
    return ResponseEntity.ok(userNotifyRuleService.update(username, id, rule));
  }

  @DeleteMapping("/internal/user-notify-rules/{id}")
  public ResponseEntity<Void> deleteUserNotifyRule(
      @RequestParam String username,
      @PathVariable String id) {
    userNotifyRuleService.delete(username, id);
    return ResponseEntity.noContent().build();
  }

}
