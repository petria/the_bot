package org.freakz.web.mcp;

import org.freakz.common.enums.TopCountsEnum;
import org.freakz.common.model.connectionmanager.IrcModeWebSetRequest;
import org.freakz.common.model.connectionmanager.IrcTopicWebSetRequest;
import org.freakz.common.model.connectionmanager.SendMessageByEchoToAliasRequest;
import org.freakz.common.model.engine.aicommand.AiCommandConfig;
import org.freakz.common.model.engine.mcp.McpCommandRequest;
import org.freakz.common.model.engine.mcp.McpToolRequest;
import org.freakz.common.model.engine.notify.UserNotifyRule;
import org.freakz.common.model.engine.system.HermesBackendConfigUpdateRequest;
import org.freakz.common.model.engine.system.HermesFallbackUpdateRequest;
import org.freakz.common.model.engine.system.HermesSettingsRequest;
import org.freakz.common.model.engine.system.MediaStorageUpdateRequest;
import org.freakz.common.model.stats.LiveCountsSnapshot;
import org.freakz.common.spring.rest.RestConnectionManagerClient;
import org.freakz.common.spring.rest.RestEngineClient;
import org.freakz.common.spring.rest.RestMessageSendClient;
import org.freakz.web.config.AdminAiCommandConfigService;
import org.freakz.web.config.AdminConnectionConfigService;
import org.freakz.web.controller.AdminUsersController.AdminUserResponse;
import org.freakz.web.controller.SystemController;
import org.freakz.web.security.UsersJsonUserDetailsService;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
public class McpToolExecutor {

  private static final Logger log = LoggerFactory.getLogger(McpToolExecutor.class);
  private static final Set<String> AI_TOOLS = Set.of(
      "weather.current", "weather.compare", "users.search", "users.get",
      "dataValues.query", "dataValues.aggregate", "dataValues.stats",
      "logs.read", "logs.search", "image.analyze");

  private final McpToolCatalog catalog;
  private final McpAuditService audit;
  private final RestEngineClient engineClient;
  private final RestConnectionManagerClient connectionManagerClient;
  private final RestMessageSendClient messageSendClient;
  private final UsersJsonUserDetailsService usersService;
  private final AdminConnectionConfigService connectionConfigService;
  private final AdminAiCommandConfigService aiCommandConfigService;
  private final SystemController systemController;
  private final JsonMapper jsonMapper;
  private final McpMediaService mediaService;
  private final McpActionStore actionStore;

  public McpToolExecutor(
      McpToolCatalog catalog,
      McpAuditService audit,
      RestEngineClient engineClient,
      RestConnectionManagerClient connectionManagerClient,
      RestMessageSendClient messageSendClient,
      UsersJsonUserDetailsService usersService,
      AdminConnectionConfigService connectionConfigService,
      AdminAiCommandConfigService aiCommandConfigService,
      SystemController systemController,
      JsonMapper jsonMapper,
      McpMediaService mediaService,
      McpActionStore actionStore) {
    this.catalog = catalog;
    this.audit = audit;
    this.engineClient = engineClient;
    this.connectionManagerClient = connectionManagerClient;
    this.messageSendClient = messageSendClient;
    this.usersService = usersService;
    this.connectionConfigService = connectionConfigService;
    this.aiCommandConfigService = aiCommandConfigService;
    this.systemController = systemController;
    this.jsonMapper = jsonMapper;
    this.mediaService = mediaService;
    this.actionStore = actionStore;
  }

  public String execute(String toolName, Map<String, Object> arguments, McpAgent agent) {
    return execute(toolName, arguments, agent, null);
  }

  public String execute(
      String toolName, Map<String, Object> arguments, McpAgent agent, String idempotencyKey) {
    McpToolDefinition definition = catalog.find(toolName)
        .orElseThrow(() -> new IllegalArgumentException("Unknown MCP tool: " + toolName));
    if (!agent.hasScope(definition.requiredScope())) {
      audit.record("tool.denied", agent.tokenId(), toolName, "scope_required",
          definition.requiredScope().name());
      throw new SecurityException("MCP token scope does not allow " + toolName);
    }
    Map<String, Object> args = arguments == null ? Map.of() : arguments;
    if (requiresIdempotency(definition)) {
      return executeMutating(definition, args, agent, idempotencyKey);
    }
    try {
      String result = executeAction(toolName, args, agent);
      audit.record("tool.called", agent.tokenId(), toolName, "success", null);
      return result;
    } catch (RuntimeException e) {
      audit.record("tool.called", agent.tokenId(), toolName, "error", safeMessage(e));
      throw e;
    }
  }

  private boolean requiresIdempotency(McpToolDefinition definition) {
    return definition.requiredScope() == McpTokenScope.COMMAND
        || definition.requiredScope() == McpTokenScope.ADMIN;
  }

  private String executeMutating(
      McpToolDefinition definition, Map<String, Object> args, McpAgent agent, String idempotencyKey) {
    String toolName = definition.name();
    String key = requireIdempotencyKey(idempotencyKey);
    String fingerprint = fingerprint(toolName, args);
    McpActionStore.BeginResult begin = actionStore.begin(agent.tokenId(), toolName, key, fingerprint);
    if (!begin.created()) {
      McpActionStore.ActionRecord existing = begin.record();
      if (existing.state() == McpActionStore.State.COMPLETED) {
        if (existing.error() != null) {
          throw new IllegalStateException(existing.error());
        }
        return sanitizeActionResult(existing.result(), agent);
      }
      throw new IllegalStateException("MCP action is already in progress; reconcile it before retrying");
    }

    String result;
    try {
      result = executeAction(toolName, args, agent);
    } catch (RuntimeException actionError) {
      try {
        actionStore.complete(agent.tokenId(), toolName, key, fingerprint, null, safeMessage(actionError));
      } catch (RuntimeException completionError) {
        completionError.addSuppressed(actionError);
        throw new IllegalStateException(
            "MCP action error could not be persisted; retry is blocked pending reconciliation", completionError);
      }
      recordAuditSafely("tool.called", agent.tokenId(), toolName, "error", safeMessage(actionError));
      throw actionError;
    }

    McpActionStore.ActionRecord completed;
    try {
      completed = actionStore.complete(agent.tokenId(), toolName, key, fingerprint,
          sanitizeActionResult(result, agent), null);
    } catch (RuntimeException completionError) {
      throw new IllegalStateException(
          "MCP action result could not be persisted; retry is blocked pending reconciliation", completionError);
    }
    recordAuditSafely("tool.called", agent.tokenId(), toolName, "success", null);
    return sanitizeActionResult(completed.result(), agent);
  }

  private String requireIdempotencyKey(String idempotencyKey) {
    if (idempotencyKey == null || idempotencyKey.isBlank()) {
      throw new IllegalArgumentException("MCP idempotency key is required for this tool");
    }
    String normalized = idempotencyKey.trim();
    if (normalized.length() > 200) {
      throw new IllegalArgumentException("MCP idempotency key must not exceed 200 characters");
    }
    return normalized;
  }

  private String fingerprint(String toolName, Map<String, Object> args) {
    try {
      return sha256(toolName + "\n" + jsonMapper.writeValueAsString(args));
    } catch (RuntimeException e) {
      throw new IllegalArgumentException("Could not fingerprint MCP action", e);
    }
  }

  private static String sha256(String value) {
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256")
          .digest(value.getBytes(StandardCharsets.UTF_8));
      return java.util.HexFormat.of().formatHex(digest);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private void recordAuditSafely(
      String event, String tokenId, String tool, String outcome, String detail) {
    try {
      audit.record(event, tokenId, tool, outcome, detail);
    } catch (RuntimeException e) {
      log.warn("Could not write MCP audit entry for tool " + tool + " with outcome " + outcome, e);
    }
  }

  private String executeAction(String toolName, Map<String, Object> args, McpAgent agent) {
    if (AI_TOOLS.contains(toolName)) {
      return aiTool(toolName, args, agent);
    }
    return switch (toolName) {
      case "bot.status" -> json(systemController.getStatus());
      case "bot.commands.list" -> json(requiredBody(engineClient.getCommands()));
      case "bot.connections.list" -> json(connectionManagerClient.getConnectionMapRequired());
      case "bot.connections.activity" -> json(connectionManagerClient.getChannelActivityRequired());
      case "topCounts.list" -> topCountsList(args);
      case "topCounts.get" -> topCountGet(args);
      case "bot.command.execute" -> commandExecute(args, agent);
      case "bot.message.send" -> messageSend(args);
      case "bot.channel.topic.set" -> channelTopic(args, agent);
      case "bot.channel.mode.set" -> channelMode(args, agent);
      case "bot.channel.settings.update" -> channelSettings(args);
      case "bot.users.create" -> json(AdminUserResponse.from(usersService.createUser(
          convert(args, UsersJsonUserDetailsService.AdminUserCreate.class))));
      case "bot.users.update" -> userUpdate(args);
      case "bot.users.delete" -> json(AdminUserResponse.from(usersService.deleteUser(requiredLong(args, "id"))));
      case "bot.config.get" -> json(connectionConfigService.readConfig());
      case "bot.config.update" -> json(connectionConfigService.saveConfig(configPayload(args)));
      case "bot.config.apply" -> json(connectionConfigService.saveAndApplyConfig(configPayload(args)));
      case "bot.hermes.get" -> json(requiredBody(engineClient.getHermesSettings()));
      case "bot.hermes.update" -> json(requiredBody(engineClient.updateHermesSettings(
          convert(args, HermesSettingsRequest.class))));
      case "bot.hermes.fallback.update" -> json(requiredBody(engineClient.updateHermesFallback(
          convert(args, HermesFallbackUpdateRequest.class))));
      case "bot.hermes.backends.update" -> json(requiredBody(engineClient.updateHermesBackendConfig(
          convert(args, HermesBackendConfigUpdateRequest.class)
              .withRequestedBy(McpTokenService.AGENT_USERNAME))));
      case "bot.media.text.create" -> json(mediaService.createText(args, agent));
      case "bot.media.get" -> json(requiredBody(engineClient.getMediaStorageSettings()));
      case "bot.media.update" -> json(requiredBody(engineClient.updateMediaStorageSettings(
          convert(args, MediaStorageUpdateRequest.class))));
      case "bot.aiCommands.get" -> json(aiCommandConfigService.readConfig());
      case "bot.aiCommands.update" -> json(aiCommandConfigService.saveConfig(aiCommandConfig(args)));
      case "bot.aiCommands.reload" -> json(requiredBody(engineClient.reloadAiCommands()));
      case "bot.notifications.list" -> json(requiredBody(
          engineClient.getUserNotifyRules(McpTokenService.AGENT_USERNAME)));
      case "bot.notifications.create" -> json(requiredBody(engineClient.createUserNotifyRule(
          McpTokenService.AGENT_USERNAME, notificationRule(args))));
      case "bot.notifications.update" -> json(requiredBody(engineClient.updateUserNotifyRule(
          McpTokenService.AGENT_USERNAME, requiredText(args, "id"), notificationRule(args))));
      case "bot.notifications.delete" -> {
        requireSuccess(engineClient.deleteUserNotifyRule(
            McpTokenService.AGENT_USERNAME, requiredText(args, "id")));
        yield json(Map.of("deleted", requiredText(args, "id")));
      }
      default -> throw new IllegalArgumentException("Unsupported MCP tool: " + toolName);
    };
  }

  private String aiTool(String toolName, Map<String, Object> args, McpAgent agent) {
    ResponseEntity<String> response = engineClient.executeMcpTool(new McpToolRequest(
        McpTokenService.AGENT_USERNAME,
        toolName,
        args,
        text(args, "network"),
        text(args, "echoToAlias"),
        integer(args, "fromConnectionId"),
        scopeNames(agent)));
    return requiredBody(response);
  }

  private String topCountsList(Map<String, Object> args) {
    String network = requiredText(args, "network");
    List<LiveCountsSnapshot> snapshots = new ArrayList<>();
    for (TopCountsEnum counter : TopCountsEnum.values()) {
      snapshots.add(requiredBody(engineClient.getLiveCounts(network, counter.getKeyName())));
    }
    return json(snapshots);
  }

  private String topCountGet(Map<String, Object> args) {
    String network = requiredText(args, "network");
    String key = requiredText(args, "counterKey");
    TopCountsEnum counter = TopCountsEnum.getByKeyOrPrettyName(key);
    if (counter == null) {
      throw new IllegalArgumentException("Unknown top counter: " + key);
    }
    return json(requiredBody(engineClient.getLiveCounts(network, counter.getKeyName())));
  }

  private String commandExecute(Map<String, Object> args, McpAgent agent) {
    return json(requiredBody(engineClient.executeMcpCommand(new McpCommandRequest(
        McpTokenService.AGENT_USERNAME,
        requiredText(args, "command"),
        text(args, "network"),
        text(args, "echoToAlias"),
        integer(args, "fromConnectionId"),
        scopeNames(agent)))));
  }

  private List<String> scopeNames(McpAgent agent) {
    return agent.scopes().stream().map(Enum::name).toList();
  }

  private String messageSend(Map<String, Object> args) {
    ResponseEntity<?> response = messageSendClient.sendMessageByEchoToAlias(
        new SendMessageByEchoToAliasRequest(
            requiredText(args, "message"), requiredText(args, "echoToAlias")));
    requireSuccess(response);
    return json(response.getBody());
  }

  private String channelTopic(Map<String, Object> args, McpAgent agent) {
    Object response = engineClient.setIrcTopicFromWeb(new IrcTopicWebSetRequest(
        requiredText(args, "echoToAlias"), requiredText(args, "topic"),
        McpTokenService.AGENT_USERNAME));
    if (response == null) {
      throw new IllegalStateException("bot-engine returned an empty topic response");
    }
    return json(response);
  }

  private String channelMode(Map<String, Object> args, McpAgent agent) {
    Object response = engineClient.setIrcModesFromWeb(new IrcModeWebSetRequest(
        requiredText(args, "echoToAlias"), requiredText(args, "modes"),
        McpTokenService.AGENT_USERNAME));
    if (response == null) {
      throw new IllegalStateException("bot-engine returned an empty mode response");
    }
    return json(response);
  }

  private String channelSettings(Map<String, Object> args) {
    AdminConnectionConfigService.LiveChannelSettingsDto settings = convert(
        requiredMap(args, "settings"), AdminConnectionConfigService.LiveChannelSettingsDto.class);
    return json(connectionConfigService.saveAndApplyChannelSettings(
        requiredText(args, "connectionType"), requiredText(args, "network"),
        requiredText(args, "echoToAlias"), settings));
  }

  private String userUpdate(Map<String, Object> args) {
    long id = requiredLong(args, "id");
    Map<String, Object> updateArgs = new LinkedHashMap<>(args);
    updateArgs.remove("id");
    return json(AdminUserResponse.from(usersService.updateUser(id,
        convert(updateArgs, UsersJsonUserDetailsService.AdminUserUpdate.class))));
  }

  private AdminConnectionConfigService.AdminConnectionConfigPayload configPayload(Map<String, Object> args) {
    return convert(args.containsKey("payload") ? requiredMap(args, "payload") : args,
        AdminConnectionConfigService.AdminConnectionConfigPayload.class);
  }

  private AiCommandConfig aiCommandConfig(Map<String, Object> args) {
    return convert(args.containsKey("config") ? requiredMap(args, "config") : args, AiCommandConfig.class);
  }

  private UserNotifyRule notificationRule(Map<String, Object> args) {
    if (args.containsKey("rule")) {
      return convert(requiredMap(args, "rule"), UserNotifyRule.class);
    }
    Map<String, Object> ruleArgs = new LinkedHashMap<>(args);
    ruleArgs.remove("id");
    return convert(ruleArgs, UserNotifyRule.class);
  }

  private String json(Object value) {
    return jsonMapper.writeValueAsString(value);
  }

  private String sanitizeActionResult(String result, McpAgent agent) {
    try {
      JsonNode parsed = jsonMapper.readTree(result);
      if (parsed == null) {
        return jsonMapper.writeValueAsString(Map.of("message", "MCP action completed"));
      }
      return jsonMapper.writeValueAsString(sanitizeNode(parsed, agent.hasScope(McpTokenScope.ADMIN)));
    } catch (RuntimeException e) {
      return jsonMapper.writeValueAsString(Map.of("message", "MCP action completed"));
    }
  }

  private JsonNode sanitizeNode(JsonNode node, boolean admin) {
    if (node == null || node.isNull() || node.isValueNode()) {
      return node;
    }
    if (node.isObject()) {
      ObjectNode sanitized = jsonMapper.createObjectNode();
      for (String field : node.propertyNames()) {
        if (isSecretField(field) || !admin && isSensitiveUserField(field)) {
          sanitized.put(field, "[redacted]");
        } else {
          sanitized.set(field, sanitizeNode(node.get(field), admin));
        }
      }
      return sanitized;
    }
    if (node.isArray()) {
      ArrayNode sanitized = jsonMapper.createArrayNode();
      for (JsonNode item : node) {
        sanitized.add(sanitizeNode(item, admin));
      }
      return sanitized;
    }
    return node;
  }

  private boolean isSecretField(String field) {
    String normalized = field.toLowerCase(Locale.ROOT).replace("-", "").replace("_", "");
    if (normalized.equals("tokenid")) {
      return false;
    }
    return normalized.contains("password") || normalized.contains("token")
        || normalized.contains("apikey") || normalized.contains("secret")
        || normalized.contains("authorization") || normalized.contains("cookie")
        || normalized.contains("privatekey") || normalized.contains("signingkey")
        || normalized.contains("credential");
  }

  private boolean isSensitiveUserField(String field) {
    String normalized = field.toLowerCase(Locale.ROOT).replace("-", "").replace("_", "");
    return switch (normalized) {
      case "email", "chatidentities", "ircnick", "telegramid", "discordid", "whatsappid",
          "identitykey", "linkedat", "linkedby" -> true;
      default -> false;
    };
  }

  private <T> T requiredBody(ResponseEntity<T> response) {
    requireSuccess(response);
    if (response.getBody() == null) {
      throw new IllegalStateException("Upstream service returned an empty response");
    }
    return response.getBody();
  }

  private void requireSuccess(ResponseEntity<?> response) {
    if (response == null || !response.getStatusCode().is2xxSuccessful()) {
      throw new IllegalStateException("Upstream service request failed");
    }
  }

  private <T> T convert(Object value, Class<T> type) {
    return jsonMapper.convertValue(value, type);
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> requiredMap(Map<String, Object> args, String key) {
    Object value = args.get(key);
    if (!(value instanceof Map)) {
      throw new IllegalArgumentException("Missing object argument: " + key);
    }
    return (Map<String, Object>) value;
  }

  private String requiredText(Map<String, Object> args, String key) {
    String value = text(args, key);
    if (value.isBlank()) {
      throw new IllegalArgumentException("Missing required argument: " + key);
    }
    return value;
  }

  private long requiredLong(Map<String, Object> args, String key) {
    Object value = args.get(key);
    if (!(value instanceof Number number)) {
      throw new IllegalArgumentException("Missing required numeric argument: " + key);
    }
    return number.longValue();
  }

  private String text(Map<String, Object> args, String key) {
    Object value = args.get(key);
    return value == null ? "" : value.toString().trim();
  }

  private Integer integer(Map<String, Object> args, String key) {
    Object value = args.get(key);
    return value instanceof Number number ? number.intValue() : null;
  }

  private String safeMessage(RuntimeException error) {
    String message = error.getMessage();
    if (message == null || message.isBlank()) {
      message = error.getClass().getSimpleName();
    }
    return message.length() > 300 ? message.substring(0, 300) : message;
  }
}
