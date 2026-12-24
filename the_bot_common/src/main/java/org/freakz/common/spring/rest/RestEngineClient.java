package org.freakz.common.spring.rest;

import org.freakz.common.model.engine.system.SystemSettings;
import org.freakz.common.model.stats.LiveCountsSnapshot;

import org.freakz.common.model.engine.EngineRequest;
import org.freakz.common.model.engine.EngineResponse;
import org.freakz.common.model.engine.mcp.McpCommandRequest;
import org.freakz.common.model.engine.mcp.McpToolRequest;
import org.freakz.common.model.engine.aicommand.AiCommandConfigResponse;
import org.freakz.common.model.engine.commands.GetCommandsResponse;
import org.freakz.common.model.engine.console.ConsoleEventsResponse;
import org.freakz.common.model.engine.livechannel.LiveChannelEventsResponse;
import org.freakz.common.model.engine.livechannel.LiveChannelSendRequest;
import org.freakz.common.model.engine.livechannel.LiveChannelSendResponse;
import org.freakz.common.model.engine.system.HermesSettingsRequest;
import org.freakz.common.model.engine.system.HermesSettingsResponse;
import org.freakz.common.model.engine.system.HermesFallbackModelsResponse;
import org.freakz.common.model.engine.system.HermesFallbackSettingsResponse;
import org.freakz.common.model.engine.system.HermesFallbackUpdateRequest;
import org.freakz.common.model.engine.system.HermesBackendConfigResponse;
import org.freakz.common.model.engine.system.HermesBackendConfigUpdateRequest;
import org.freakz.common.model.engine.system.MediaStorageSettingsResponse;
import org.freakz.common.model.engine.system.MediaStorageUpdateRequest;
import org.freakz.common.model.engine.system.WebUiLinksSettings;
import org.freakz.common.model.engine.system.WebUiLinksUpdateRequest;
import org.freakz.common.model.engine.notify.UserNotifyRule;
import org.freakz.common.model.engine.notify.UserNotifyRuleListResponse;
import org.freakz.common.model.connectionmanager.IrcOperatorReconcileResponse;
import org.freakz.common.model.connectionmanager.IrcTopicEventRequest;
import org.freakz.common.model.connectionmanager.IrcTopicEventResponse;
import org.freakz.common.model.connectionmanager.IrcTopicSetResponse;
import org.freakz.common.model.connectionmanager.IrcTopicWebSetRequest;
import org.freakz.common.model.connectionmanager.IrcModeEventRequest;
import org.freakz.common.model.connectionmanager.IrcModeEventResponse;
import org.freakz.common.model.connectionmanager.IrcModeSetResponse;
import org.freakz.common.model.connectionmanager.IrcModeWebSetRequest;
import org.freakz.common.model.security.WebLoginFailedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.client.RestTemplate;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

@Component
public class RestEngineClient {

  public ResponseEntity<String> refreshWatchWater(String username) {
    return longRunningRestTemplate.postForEntity(baseUrl + "/internal/system/settings/water-refresh", username, String.class);
  }

  public ResponseEntity<SystemSettings> getSystemSettings() {
    return restTemplate.getForEntity(baseUrl + "/internal/system/settings", SystemSettings.class);
  }

  public ResponseEntity<SystemSettings> updateSystemSettings(
      SystemSettings request) {
    return restTemplate.exchange(baseUrl + "/internal/system/settings", HttpMethod.PUT,
        new org.springframework.http.HttpEntity<>(request), SystemSettings.class);
  }

  public ResponseEntity<WebUiLinksSettings> getWebUiLinks() {
    return restTemplate.getForEntity(baseUrl + "/internal/system/webui-links", WebUiLinksSettings.class);
  }

  public ResponseEntity<WebUiLinksSettings> updateWebUiLinks(WebUiLinksUpdateRequest request) {
    return restTemplate.exchange(baseUrl + "/internal/system/webui-links", HttpMethod.PUT,
        new org.springframework.http.HttpEntity<>(request), WebUiLinksSettings.class);
  }


  private static final Logger log = LoggerFactory.getLogger(RestEngineClient.class);
  private final RestTemplate restTemplate;
  private final RestTemplate longRunningRestTemplate;
  private final String baseUrl;
  private final String internalApiToken;

  @Autowired
  public RestEngineClient(
      RestTemplate restTemplate,
      @Value("${the.bot.rest.bot-engine-base-url:http://bot-engine:8100}") String botEngineBaseUrl,
      @Value("${the.bot.internal-api-token:}") String internalApiToken) {
    this.restTemplate = InternalRestTemplate.withToken(restTemplate, internalApiToken);
    this.internalApiToken = internalApiToken == null ? "" : internalApiToken.trim();
    SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
    requestFactory.setConnectTimeout(Duration.ofSeconds(3));
    requestFactory.setReadTimeout(Duration.ofMinutes(5));
    this.longRunningRestTemplate = new RestTemplate(requestFactory);
    this.longRunningRestTemplate.setInterceptors(this.restTemplate.getInterceptors());
    this.baseUrl = trimTrailingSlash(botEngineBaseUrl) + "/api/hokan/engine";
  }

  public RestEngineClient(RestTemplate restTemplate, String botEngineBaseUrl) {
    this(restTemplate, botEngineBaseUrl, "");
  }

  public java.net.http.HttpRequest.Builder internalRequest(java.net.http.HttpRequest.Builder builder) {
    if (internalApiToken.isBlank()) {
      throw new IllegalStateException("Internal API token is not configured");
    }
    return builder.header(InternalApiTokenInterceptor.HEADER, internalApiToken);
  }


  //  @PostMapping("/handle_request")
  public ResponseEntity<EngineResponse> handleEngineRequest(@RequestBody EngineRequest request) {
    String url = baseUrl + "/handle_request";
    try {
      return restTemplate.postForEntity(url, request, EngineResponse.class);
    } catch (Exception e) {
      log.error("Error sending handleEngineRequest message: {}", e.getMessage());
      return ResponseEntity.internalServerError().body(new EngineResponse());
    }
  }

  public ResponseEntity<EngineResponse> executeMcpCommand(McpCommandRequest request) {
    return restTemplate.postForEntity(baseUrl + "/internal/mcp/command", request, EngineResponse.class);
  }

  public ResponseEntity<String> executeMcpTool(McpToolRequest request) {
    return restTemplate.postForEntity(baseUrl + "/internal/mcp/tools", request, String.class);
  }

  public ResponseEntity<Void> reloadUsers() {
    String url = baseUrl + "/internal/users/reload";
    return restTemplate.exchange(url, HttpMethod.POST, null, Void.class);
  }

  public ResponseEntity<ConsoleEventsResponse> getConsoleEvents(String sessionKey, long afterId) {
    URI uri = UriComponentsBuilder
        .fromUriString(baseUrl + "/internal/console/events")
        .queryParam("sessionKey", sessionKey)
        .queryParam("afterId", afterId)
        .build()
        .toUri();
    return restTemplate.getForEntity(uri, ConsoleEventsResponse.class);
  }

  public URI consoleEventStreamUri(String sessionKey, long afterId) {
    return UriComponentsBuilder
        .fromUriString(baseUrl + "/internal/console/stream")
        .queryParam("sessionKey", sessionKey)
        .queryParam("afterId", afterId)
        .build()
        .toUri();
  }

  public ResponseEntity<LiveChannelEventsResponse> getLiveChannelEvents(String echoToAlias, long afterId) {
    URI uri = UriComponentsBuilder
        .fromUriString(baseUrl + "/internal/live-channels/events")
        .queryParam("echoToAlias", echoToAlias)
        .queryParam("afterId", afterId)
        .build()
        .toUri();
    return restTemplate.getForEntity(uri, LiveChannelEventsResponse.class);
  }

  public URI liveChannelEventStreamUri(String echoToAlias, long afterId) {
    return UriComponentsBuilder
        .fromUriString(baseUrl + "/internal/live-channels/stream")
        .queryParam("echoToAlias", echoToAlias)
        .queryParam("afterId", afterId)
        .build()
        .toUri();
  }

  public ResponseEntity<LiveCountsSnapshot> getLiveCounts(
      String network, String counterKey) {
    URI uri = UriComponentsBuilder
        .fromUriString(baseUrl + "/internal/live-counts")
        .queryParam("network", network)
        .queryParam("counterKey", counterKey)
        .build()
        .encode()
        .toUri();
    return restTemplate.getForEntity(uri, LiveCountsSnapshot.class);
  }

  public URI liveCountStreamUri(String network, String counterKey) {
    return UriComponentsBuilder
        .fromUriString(baseUrl + "/internal/live-counts/stream")
        .queryParam("network", network)
        .queryParam("counterKey", counterKey)
        .build()
        .encode()
        .toUri();
  }

  public ResponseEntity<LiveChannelSendResponse> sendLiveChannelMessage(LiveChannelSendRequest request) {
    return restTemplate.postForEntity(
        baseUrl + "/internal/live-channels/send",
        request,
        LiveChannelSendResponse.class);
  }

  public ResponseEntity<GetCommandsResponse> getCommands() {
    String url = baseUrl + "/commands";
    return restTemplate.getForEntity(url, GetCommandsResponse.class);
  }

  public ResponseEntity<IrcOperatorReconcileResponse> reconcileIrcOperators(String echoToAlias) {
    URI uri = UriComponentsBuilder
        .fromUriString(baseUrl + "/internal/irc/operators/reconcile")
        .queryParam("echoToAlias", echoToAlias)
        .build()
        .toUri();
    return restTemplate.postForEntity(uri, null, IrcOperatorReconcileResponse.class);
  }

  public IrcTopicEventResponse handleIrcTopicEvent(IrcTopicEventRequest request) {
    return restTemplate.postForObject(baseUrl + "/internal/irc/topic-event", request, IrcTopicEventResponse.class);
  }

  public IrcTopicSetResponse setIrcTopicFromWeb(IrcTopicWebSetRequest request) {
    return restTemplate.postForObject(baseUrl + "/internal/irc/topic", request, IrcTopicSetResponse.class);
  }

  public IrcModeEventResponse handleIrcModeEvent(IrcModeEventRequest request) {
    return restTemplate.postForObject(baseUrl + "/internal/irc/mode-event", request, IrcModeEventResponse.class);
  }

  public IrcModeSetResponse setIrcModesFromWeb(IrcModeWebSetRequest request) {
    return restTemplate.postForObject(baseUrl + "/internal/irc/modes", request, IrcModeSetResponse.class);
  }

  public ResponseEntity<IrcOperatorReconcileResponse[]> reconcileAllIrcOperators() {
    return restTemplate.postForEntity(
        baseUrl + "/internal/irc/operators/reconcile-all",
        null,
        IrcOperatorReconcileResponse[].class);
  }

  public ResponseEntity<AiCommandConfigResponse> getAiCommands() {
    String url = baseUrl + "/internal/ai-commands";
    return restTemplate.getForEntity(url, AiCommandConfigResponse.class);
  }

  public ResponseEntity<AiCommandConfigResponse> reloadAiCommands() {
    String url = baseUrl + "/internal/ai-commands/reload";
    return restTemplate.exchange(url, HttpMethod.POST, null, AiCommandConfigResponse.class);
  }

  public ResponseEntity<HermesSettingsResponse> getHermesSettings() {
    String url = baseUrl + "/internal/system/hermes";
    return restTemplate.getForEntity(url, HermesSettingsResponse.class);
  }

  public ResponseEntity<HermesSettingsResponse> updateHermesSettings(HermesSettingsRequest request) {
    String url = baseUrl + "/internal/system/hermes";
    return restTemplate.postForEntity(url, request, HermesSettingsResponse.class);
  }

  public ResponseEntity<HermesFallbackSettingsResponse> getHermesFallback() {
    return restTemplate.getForEntity(baseUrl + "/internal/system/hermes/fallback", HermesFallbackSettingsResponse.class);
  }

  public ResponseEntity<HermesFallbackModelsResponse> getHermesFallbackModels(
      org.freakz.common.model.engine.system.HermesModelDiscoveryRequest request) {
    return longRunningRestTemplate.postForEntity(
        baseUrl + "/internal/system/hermes/fallback/models",
        request,
        HermesFallbackModelsResponse.class);
  }

  public ResponseEntity<HermesFallbackSettingsResponse> updateHermesFallback(HermesFallbackUpdateRequest request) {
    return longRunningRestTemplate.exchange(
        baseUrl + "/internal/system/hermes/fallback",
        HttpMethod.PUT,
        new org.springframework.http.HttpEntity<>(request),
        HermesFallbackSettingsResponse.class);
  }

  public ResponseEntity<HermesBackendConfigResponse> getHermesBackendConfig() {
    return restTemplate.getForEntity(baseUrl + "/internal/system/hermes/backends", HermesBackendConfigResponse.class);
  }

  public ResponseEntity<HermesBackendConfigResponse> updateHermesBackendConfig(HermesBackendConfigUpdateRequest request) {
    return longRunningRestTemplate.exchange(
        baseUrl + "/internal/system/hermes/backends",
        HttpMethod.PUT,
        new org.springframework.http.HttpEntity<>(request),
        HermesBackendConfigResponse.class);
  }

  public ResponseEntity<MediaStorageSettingsResponse> getMediaStorageSettings() {
    return restTemplate.getForEntity(baseUrl + "/internal/system/media-storage", MediaStorageSettingsResponse.class);
  }

  public ResponseEntity<MediaStorageSettingsResponse> updateMediaStorageSettings(MediaStorageUpdateRequest request) {
    return restTemplate.exchange(
        baseUrl + "/internal/system/media-storage",
        HttpMethod.PUT,
        new org.springframework.http.HttpEntity<>(request),
        MediaStorageSettingsResponse.class);
  }

  public ResponseEntity<String> reloadConfig() {
    String url = baseUrl + "/internal/config/reload";
    try {
      return restTemplate.exchange(url, HttpMethod.POST, null, String.class);
    } catch (Exception e) {
      log.error("Error reloading bot-engine config: {}", e.getMessage());
      return ResponseEntity.internalServerError().body(e.getMessage());
    }
  }

  public ResponseEntity<Void> reportWebLoginFailed(WebLoginFailedEvent event) {
    String url = baseUrl + "/internal/security/web-login-failed";
    try {
      return restTemplate.postForEntity(url, event, Void.class);
    } catch (Exception e) {
      log.error("Error reporting failed web login to bot-engine: {}", e.getMessage());
      return ResponseEntity.internalServerError().build();
    }
  }

  public ResponseEntity<UserNotifyRuleListResponse> getUserNotifyRules(String username) {
    return restTemplate.getForEntity(
        baseUrl + "/internal/user-notify-rules?username=" + encode(username),
        UserNotifyRuleListResponse.class);
  }

  public ResponseEntity<UserNotifyRule> createUserNotifyRule(String username, UserNotifyRule rule) {
    return restTemplate.postForEntity(
        baseUrl + "/internal/user-notify-rules?username=" + encode(username),
        rule,
        UserNotifyRule.class);
  }

  public ResponseEntity<UserNotifyRule> updateUserNotifyRule(String username, String id, UserNotifyRule rule) {
    return restTemplate.exchange(
        baseUrl + "/internal/user-notify-rules/" + encode(id) + "?username=" + encode(username),
        HttpMethod.PUT,
        new org.springframework.http.HttpEntity<>(rule),
        UserNotifyRule.class);
  }

  public ResponseEntity<Void> deleteUserNotifyRule(String username, String id) {
    return restTemplate.exchange(
        baseUrl + "/internal/user-notify-rules/" + encode(id) + "?username=" + encode(username),
        HttpMethod.DELETE,
        null,
        Void.class);
  }

  private String trimTrailingSlash(String value) {
    return value == null ? "" : value.replaceFirst("/+$", "");
  }

  private String encode(String value) {
    return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
  }
}
