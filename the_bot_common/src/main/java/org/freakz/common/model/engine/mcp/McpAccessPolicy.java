package org.freakz.common.model.engine.mcp;

import org.freakz.common.users.BotPermission;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/** Shared scope rules for MCP web authentication and engine-side authorization. */
public final class McpAccessPolicy {

  public static final String READ = "READ";
  public static final String COMMAND = "COMMAND";
  public static final String ADMIN = "ADMIN";

  private McpAccessPolicy() {
  }

  public static Set<String> normalizeScopes(Collection<String> scopes) {
    Set<String> normalized = new TreeSet<>();
    if (scopes == null) {
      return normalized;
    }
    for (String scope : scopes) {
      if (scope == null || scope.isBlank()) {
        throw new SecurityException("MCP token scopes must not be blank");
      }
      String value = scope.trim().toUpperCase(Locale.ROOT);
      if (!READ.equals(value) && !COMMAND.equals(value) && !ADMIN.equals(value)) {
        throw new SecurityException("Unknown MCP token scope: " + scope);
      }
      normalized.add(value);
    }
    return normalized;
  }

  public static Set<String> requireScopes(Collection<String> scopes) {
    Set<String> normalized = normalizeScopes(scopes);
    if (normalized.isEmpty()) {
      throw new SecurityException("MCP token scopes are required");
    }
    return normalized;
  }

  public static boolean hasScope(Collection<String> scopes, String required) {
    Set<String> normalized = normalizeScopes(scopes);
    if (normalized.contains(ADMIN)) {
      return true;
    }
    if (COMMAND.equals(required)) {
      return normalized.contains(COMMAND);
    }
    if (READ.equals(required)) {
      return normalized.contains(READ) || normalized.contains(COMMAND);
    }
    return false;
  }

  public static List<String> permissionsFor(Collection<String> scopes) {
    Set<String> normalized = requireScopes(scopes);
    Set<String> permissions = new TreeSet<>();
    if (hasScope(normalized, READ)) {
      permissions.add(BotPermission.WEB_USER);
      permissions.add(BotPermission.CHANNELS_VIEW_ALL);
      permissions.add(BotPermission.LOGS_READ_ALL_PUBLIC_CHANNELS);
      permissions.add(BotPermission.HERMES_USE);
      permissions.add(BotPermission.HOWTO_USE);
    }
    if (hasScope(normalized, COMMAND)) {
      permissions.add(BotPermission.CHANNELS_SEND_ALL);
    }
    if (normalized.contains(ADMIN)) {
      permissions.add(BotPermission.LOGS_READ_ALL);
      permissions.add(BotPermission.WEB_ADMIN);
      permissions.add(BotPermission.USERS_MANAGE);
      permissions.add(BotPermission.CONFIG_EDIT);
      permissions.add(BotPermission.COMMANDS_ADMIN);
      permissions.add(BotPermission.CHANNEL_ADMIN_ALL);
      permissions.add(BotPermission.CHANNEL_MODE_ALL);
    }
    return List.copyOf(permissions);
  }
}
