package org.freakz.web.mcp;

import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class McpToolCatalog {

  private final List<McpToolDefinition> definitions;

  public McpToolCatalog() {
    this.definitions = List.of(
        tool("weather.current", "Get current weather and forecast for one or more locations.", McpTokenScope.READ,
            schema(props("locations", array(), "location", string(), "verbose", bool(), "feelsLike", bool(), "astronomy", bool()))),
        tool("weather.compare", "Compare weather forecasts for at least two locations.", McpTokenScope.READ,
            schema(props("locations", array(), "sort", string()), "locations")),
        tool("users.search", "Search bot users by name or username. ADMIN tokens can also search email and linked identities.", McpTokenScope.READ,
            schema(props("query", string(), "limit", integer()))),
        tool("users.get", "Get one bot user by username or numeric id. ADMIN tokens can also see email and linked identities.", McpTokenScope.READ,
            schema(props("username", string(), "id", integer()))),
        tool("dataValues.query", "Query stored bot data values.", McpTokenScope.READ,
            schema(props("channel", string(), "network", string(), "key", string(), "nick", string(), "limit", integer()),
                "channel", "network", "key")),
        tool("dataValues.aggregate", "Read stored data values in ascending order.", McpTokenScope.READ,
            schema(props("channel", string(), "network", string(), "key", string(), "limit", integer()),
                "channel", "network", "key")),
        tool("dataValues.stats", "Get statistics for a stored data value.", McpTokenScope.READ,
            schema(props("nick", string(), "channel", string(), "network", string(), "key", string()),
                "nick", "channel", "network", "key")),
        tool("logs.read", "Read bot chat logs within the agent's log permissions.", McpTokenScope.READ,
            schema(props("scope", string(), "protocol", string(), "network", string(), "chatType", string(),
                "chatTarget", string(), "date", string(), "lines", integer(), "includeAvailableFiles", bool()))),
        tool("logs.search", "Search bot chat logs within the agent's log permissions.", McpTokenScope.READ,
            schema(props("scope", string(), "protocol", string(), "network", string(), "chatType", string(),
                "chatTarget", string(), "nick", string(), "query", string(), "anyTerms", array(), "allTerms", array(),
                "dateFrom", string(), "dateTo", string(), "maxDays", integer(), "maxMatches", integer(), "maxBytes", integer()))),
        tool("image.analyze", "Analyze an allowed image URL.", McpTokenScope.READ,
            schema(props("url", string(), "question", string()), "url")),
        tool("bot.status", "Get bot web, IO, engine, and Hermes status.", McpTokenScope.READ, schema(Map.of())),
        tool("bot.commands.list", "List commands registered by the bot engine.", McpTokenScope.READ, schema(Map.of())),
        tool("bot.connections.list", "List bot connections and channels.", McpTokenScope.READ, schema(Map.of())),
        tool("bot.connections.activity", "List channel activity known to bot IO.", McpTokenScope.READ, schema(Map.of())),
        tool("topCounts.list", "List all live top-counter snapshots for a network.", McpTokenScope.READ,
            schema(props("network", string()), "network")),
        tool("topCounts.get", "Get one live top-counter snapshot.", McpTokenScope.READ,
            schema(props("network", string(), "counterKey", string()), "network", "counterKey")),
        tool("bot.command.execute", "Execute a bot command as mcp-agent without automatic chat replies.", McpTokenScope.COMMAND,
            schema(props("command", string(), "network", string(), "echoToAlias", string(), "fromConnectionId", integer()), "command")),
        tool("bot.message.send", "Send a message to a configured channel alias.", McpTokenScope.COMMAND,
            schema(props("message", string(), "echoToAlias", string()), "message", "echoToAlias")),
        tool("bot.channel.topic.set", "Set the topic of an IRC channel.", McpTokenScope.ADMIN,
            schema(props("echoToAlias", string(), "topic", string()), "echoToAlias", "topic")),
        tool("bot.channel.mode.set", "Set the modes of an IRC channel.", McpTokenScope.ADMIN,
            schema(props("echoToAlias", string(), "modes", string()), "echoToAlias", "modes")),
        tool("bot.channel.settings.update", "Update and apply settings for a configured channel.", McpTokenScope.ADMIN,
            schema(props("connectionType", string(), "network", string(), "echoToAlias", string(), "settings", object()),
                "connectionType", "network", "echoToAlias", "settings")),
        tool("bot.users.create", "Create a bot user with a password and permissions.", McpTokenScope.ADMIN,
            schema(props("username", string(), "password", string(), "name", string(), "email", string(),
                "ircNick", string(), "telegramId", string(), "discordId", string(), "whatsappId", string(),
                "homeChannel", object(), "permissions", array()), "username", "password", "homeChannel")),
        tool("bot.users.update", "Update a bot user.", McpTokenScope.ADMIN,
            schema(props("id", integer(), "name", string(), "email", string(), "ircNick", string(),
                "telegramId", string(), "discordId", string(), "whatsappId", string(), "homeChannel", object(),
                "permissions", array()), "id", "homeChannel")),
        tool("bot.users.delete", "Delete a bot user.", McpTokenScope.ADMIN,
            schema(props("id", integer()), "id")),
        tool("bot.config.get", "Read the connection configuration.", McpTokenScope.READ, schema(Map.of())),
        tool("bot.config.update", "Save the connection configuration.", McpTokenScope.ADMIN,
            schema(props("payload", object()))),
        tool("bot.config.apply", "Save and apply the connection configuration.", McpTokenScope.ADMIN,
            schema(props("payload", object()))),
        tool("bot.hermes.get", "Read Hermes route settings.", McpTokenScope.READ, schema(Map.of())),
        tool("bot.hermes.update", "Update Hermes route settings.", McpTokenScope.ADMIN,
            schema(props("selectedProfileId", string()))),
        tool("bot.hermes.fallback.update", "Update Hermes fallback settings.", McpTokenScope.ADMIN,
            schema(props("provider", string(), "baseUrl", string(), "model", string(), "enabled", bool(),
                "contextWindow", integer(), "apiKey", string(), "clearApiKey", bool()))),
        tool("bot.hermes.backends.update", "Update Hermes backends, routes, profiles, and overrides.", McpTokenScope.ADMIN,
            schema(props("systemMode", string(), "backends", array(), "routes", array(), "profiles", array(),
                "fallback", object(), "globalOverride", object(), "purgeState", bool()))),
        tool("bot.media.text.create", "Create a UTF-8 text file and public link, optionally announcing it to a channel alias. Files expire using media retention. If announcement fails, resend the returned URL without recreating the file.", McpTokenScope.COMMAND,
            schema(props("filename", string(), "text", string(), "announceToChannel", string(), "caption", string()),
                "filename", "text")),
        tool("bot.media.get", "Read media storage settings.", McpTokenScope.READ, schema(Map.of())),
        tool("bot.media.update", "Update media storage settings.", McpTokenScope.ADMIN,
            schema(props("enabled", bool(), "storageDir", string(), "maxFileSizeMb", integer(), "retentionDays", integer()))),
        tool("bot.aiCommands.get", "Read dynamic AI command configuration.", McpTokenScope.READ, schema(Map.of())),
        tool("bot.aiCommands.update", "Save dynamic AI command configuration.", McpTokenScope.ADMIN,
            schema(props("config", object()))),
        tool("bot.aiCommands.reload", "Reload dynamic AI command configuration in the engine.", McpTokenScope.ADMIN,
            schema(Map.of())),
        tool("bot.notifications.list", "List notification rules for mcp-agent.", McpTokenScope.READ, schema(Map.of())),
        tool("bot.notifications.create", "Create a notification rule for mcp-agent.", McpTokenScope.COMMAND,
            schema(props("rule", object()))),
        tool("bot.notifications.update", "Update a notification rule for mcp-agent.", McpTokenScope.COMMAND,
            schema(props("id", string(), "rule", object()), "id", "rule")),
        tool("bot.notifications.delete", "Delete a notification rule for mcp-agent.", McpTokenScope.COMMAND,
            schema(props("id", string()), "id")));
  }

  public List<McpToolDefinition> definitions() {
    return definitions;
  }

  public Optional<McpToolDefinition> find(String name) {
    return definitions.stream().filter(definition -> definition.name().equals(name)).findFirst();
  }

  private static McpToolDefinition tool(
      String name, String description, McpTokenScope scope, Map<String, Object> schema) {
    String effectiveDescription = scope == McpTokenScope.READ
        ? description
        : description + " Requires _meta.idempotencyKey for safe retries.";
    return new McpToolDefinition(name, effectiveDescription, scope, schema);
  }

  private static Map<String, Object> schema(Map<String, Object> properties, String... required) {
    Map<String, Object> schema = new LinkedHashMap<>();
    schema.put("type", "object");
    schema.put("properties", properties);
    if (required.length > 0) {
      schema.put("required", List.of(required));
    }
    return schema;
  }

  private static Map<String, Object> props(Object... values) {
    Map<String, Object> properties = new LinkedHashMap<>();
    for (int i = 0; i < values.length; i += 2) {
      properties.put((String) values[i], values[i + 1]);
    }
    return properties;
  }

  private static Map<String, Object> string() {
    return Map.of("type", "string");
  }

  private static Map<String, Object> integer() {
    return Map.of("type", "integer");
  }

  private static Map<String, Object> bool() {
    return Map.of("type", "boolean");
  }

  private static Map<String, Object> array() {
    return Map.of("type", "array", "items", Map.of());
  }

  private static Map<String, Object> object() {
    return Map.of("type", "object", "additionalProperties", true);
  }
}
