package org.freakz.web.mcp;

import org.freakz.common.model.engine.mcp.McpAccessPolicy;
import org.freakz.web.config.TheBotWebProperties;
import org.freakz.web.security.UsersJsonUserDetailsService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

@Service
public class McpTokenService {

  public static final String AGENT_USERNAME = "mcp-agent";
  private static final SecureRandom RANDOM = new SecureRandom();

  private final McpTokenStore store;
  private final McpAuditService audit;
  private final TheBotWebProperties properties;
  private final UsersJsonUserDetailsService usersService;
  private final Clock clock;

  @Autowired
  public McpTokenService(
      McpTokenStore store,
      McpAuditService audit,
      TheBotWebProperties properties,
      ObjectProvider<UsersJsonUserDetailsService> usersServiceProvider) {
    this(store, audit, properties, usersServiceProvider.getIfAvailable(), Clock.systemUTC());
  }

  public McpTokenService(McpTokenStore store, McpAuditService audit, TheBotWebProperties properties) {
    this(store, audit, properties, null, Clock.systemUTC());
  }

  McpTokenService(
      McpTokenStore store,
      McpAuditService audit,
      TheBotWebProperties properties,
      UsersJsonUserDetailsService usersService,
      Clock clock) {
    this.store = store;
    this.audit = audit;
    this.properties = properties;
    this.usersService = usersService;
    this.clock = clock;
  }

  public CreatedToken create(String name, Set<McpTokenScope> scopes) {
    return create(name, scopes, properties.getMcpTokenTtlDays());
  }

  public CreatedToken createFullControl(String name) {
    return create(name, EnumSet.allOf(McpTokenScope.class), properties.getMcpTokenTtlDays());
  }

  public CreatedToken create(String name, Set<McpTokenScope> scopes, long ttlDays) {
    if (ttlDays <= 0) {
      throw new IllegalArgumentException("MCP token TTL must be positive");
    }
    ensureAgentUser();
    Set<McpTokenScope> normalizedScopes = scopes == null || scopes.isEmpty()
        ? Set.of(McpTokenScope.READ)
        : Set.copyOf(new TreeSet<>(scopes));
    byte[] random = new byte[48];
    RANDOM.nextBytes(random);
    String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
    long now = clock.millis();
    McpTokenRecord record = new McpTokenRecord(
        UUID.randomUUID().toString(),
        name == null || name.isBlank() ? "agent" : name.trim(),
        sha256(rawToken),
        normalizedScopes,
        now,
        now + ttlDays * 24L * 60L * 60L * 1000L,
        0L,
        0L);
    store.save(record);
    audit.record("token.created", record.id(), null, "success", null);
    return new CreatedToken(record, rawToken);
  }

  public McpAgent authenticate(String rawToken) {
    if (rawToken == null || rawToken.isBlank()) {
      return null;
    }
    String hash = sha256(rawToken.trim());
    long now = clock.millis();
    for (McpTokenRecord record : store.findAll()) {
      if (!MessageDigest.isEqual(hash.getBytes(StandardCharsets.UTF_8),
          record.tokenHash().getBytes(StandardCharsets.UTF_8))) {
        continue;
      }
      if (!record.isActive(now)) {
        return null;
      }
      ensureAgentUser();
      McpTokenRecord used = record.withLastUsedAt(now);
      store.save(used);
      return new McpAgent(used.id(), used.scopes(), permissionsFor(used.scopes()));
    }
    return null;
  }

  public List<McpTokenInfo> list() {
    return store.findAll().stream().map(McpTokenInfo::from).toList();
  }

  public McpTokenRecord revoke(String id) {
    McpTokenRecord record = require(id);
    McpTokenRecord revoked = record.withRevokedAt(clock.millis());
    store.save(revoked);
    audit.record("token.revoked", id, null, "success", null);
    return revoked;
  }

  public CreatedToken rotate(String id) {
    McpTokenRecord current = require(id);
    revoke(id);
    long ttlDays = Math.max(1L, (current.expiresAt() - clock.millis() + 86_400_000L - 1L) / 86_400_000L);
    return create(current.name(), current.scopes(), ttlDays);
  }

  public static List<String> permissionsFor(Set<McpTokenScope> scopes) {
    Set<McpTokenScope> normalized = scopes == null || scopes.isEmpty()
        ? Set.of(McpTokenScope.READ)
        : scopes;
    return McpAccessPolicy.permissionsFor(normalized.stream().map(Enum::name).toList());
  }

  private McpTokenRecord require(String id) {
    if (id == null || id.isBlank()) {
      throw new IllegalArgumentException("MCP token id is required");
    }
    return store.findAll().stream()
        .filter(record -> record.id().equals(id))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("MCP token not found"));
  }

  private void ensureAgentUser() {
    if (usersService == null) {
      return;
    }
    usersService.ensureMcpAgent();
  }

  private static String sha256(String value) {
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256")
          .digest(value.getBytes(StandardCharsets.UTF_8));
      return java.util.HexFormat.of().formatHex(digest);
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  public record CreatedToken(McpTokenRecord record, String rawToken) {
  }
}
