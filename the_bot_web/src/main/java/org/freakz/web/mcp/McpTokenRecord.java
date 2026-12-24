package org.freakz.web.mcp;

import java.util.Set;
import java.util.TreeSet;

public record McpTokenRecord(
    String id,
    String name,
    String tokenHash,
    Set<McpTokenScope> scopes,
    long createdAt,
    long expiresAt,
    long lastUsedAt,
    long revokedAt) {

  public McpTokenRecord {
    scopes = scopes == null || scopes.isEmpty()
        ? Set.of(McpTokenScope.READ)
        : Set.copyOf(new TreeSet<>(scopes));
  }

  public McpTokenRecord withLastUsedAt(long value) {
    return new McpTokenRecord(id, name, tokenHash, scopes, createdAt, expiresAt, value, revokedAt);
  }

  public McpTokenRecord withRevokedAt(long value) {
    return new McpTokenRecord(id, name, tokenHash, scopes, createdAt, expiresAt, lastUsedAt, value);
  }

  public boolean isActive(long now) {
    return revokedAt == 0L && (expiresAt == 0L || expiresAt > now);
  }
}
