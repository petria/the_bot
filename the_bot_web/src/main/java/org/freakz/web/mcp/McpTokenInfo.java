package org.freakz.web.mcp;

import java.util.Set;

public record McpTokenInfo(
    String id,
    String name,
    Set<McpTokenScope> scopes,
    long createdAt,
    long expiresAt,
    long lastUsedAt,
    long revokedAt) {

  public static McpTokenInfo from(McpTokenRecord record) {
    return new McpTokenInfo(
        record.id(), record.name(), record.scopes(), record.createdAt(),
        record.expiresAt(), record.lastUsedAt(), record.revokedAt());
  }
}
