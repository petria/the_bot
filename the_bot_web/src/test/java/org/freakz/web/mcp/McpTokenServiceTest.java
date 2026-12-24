package org.freakz.web.mcp;

import org.freakz.web.config.TheBotWebProperties;
import org.freakz.web.security.UsersJsonUserDetailsService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class McpTokenServiceTest {

  @TempDir
  private Path tempDir;

  @Test
  void storesOnlyHashAndDefaultsToReadScope() throws Exception {
    Fixture fixture = fixture(Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));
    McpTokenService.CreatedToken created = fixture.service.create("reader", null);

    assertThat(created.record().scopes()).containsExactly(McpTokenScope.READ);
    assertThat(created.rawToken()).hasSizeGreaterThan(40);
    String stored = Files.readString(tempDir.resolve("tokens.json"));
    assertThat(stored).contains(created.record().tokenHash()).doesNotContain(created.rawToken());
    assertThat(fixture.service.authenticate(created.rawToken()).scopes())
        .containsExactly(McpTokenScope.READ);
    assertThat(fixture.service.list().getFirst().scopes()).containsExactly(McpTokenScope.READ);
  }

  @Test
  void revocationAndRotationInvalidateTheOldRawToken() {
    Fixture fixture = fixture(Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));
    McpTokenService.CreatedToken original = fixture.service.create("command", Set.of(McpTokenScope.COMMAND));
    McpTokenService.CreatedToken rotated = fixture.service.rotate(original.record().id());

    assertThat(fixture.service.authenticate(original.rawToken())).isNull();
    assertThat(fixture.service.authenticate(rotated.rawToken())).isNotNull();
    assertThat(rotated.record().scopes()).containsExactly(McpTokenScope.COMMAND);
    assertThat(fixture.service.list()).hasSize(2);
  }

  @Test
  void fullControlExplicitlyGrantsEveryScope() {
    Fixture fixture = fixture(Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));
    McpTokenService.CreatedToken created = fixture.service.createFullControl("admin");

    assertThat(created.record().scopes()).containsExactlyInAnyOrderElementsOf(
        Set.of(McpTokenScope.READ, McpTokenScope.COMMAND, McpTokenScope.ADMIN));
    assertThat(McpTokenService.permissionsFor(created.record().scopes()))
        .contains("web.admin", "users.manage", "config.edit", "channel.admin.all", "channel.mode.all");
  }

  @Test
  void commandScopeDoesNotGrantAdministrativePermissions() {
    Fixture fixture = fixture(Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));
    McpTokenService.CreatedToken created = fixture.service.create("command", Set.of(McpTokenScope.COMMAND));

    assertThat(McpTokenService.permissionsFor(created.record().scopes()))
        .contains("channels.send.all")
        .doesNotContain("commands.admin", "web.admin", "users.manage", "config.edit",
            "channel.admin.all", "channel.mode.all");
  }

  @Test
  void emptyTokenFileIsTreatedAsNoTokens() throws Exception {
    Path tokensFile = tempDir.resolve("empty-tokens.json");
    Files.writeString(tokensFile, "  \n");
    McpTokenStore store = new McpTokenStore(tokensFile, JsonMapper.builder().build());

    assertThat(store.findAll()).isEmpty();
  }

  @Test
  void serviceUserInitializationIsDeferredUntilTokenCreation() {
    UsersJsonUserDetailsService users = mock(UsersJsonUserDetailsService.class);
    Fixture fixture = fixture(Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC), users);

    verify(users, never()).ensureMcpAgent();
    fixture.service.create("reader", Set.of(McpTokenScope.READ));
    verify(users).ensureMcpAgent();
  }

  private Fixture fixture(Clock clock) {
    return fixture(clock, null);
  }

  private Fixture fixture(Clock clock, UsersJsonUserDetailsService usersService) {
    TheBotWebProperties properties = new TheBotWebProperties();
    properties.setMcpTokensFile(tempDir.resolve("tokens.json").toString());
    properties.setMcpAuditFile(tempDir.resolve("audit.jsonl").toString());
    JsonMapper mapper = JsonMapper.builder().build();
    McpTokenStore store = new McpTokenStore(Path.of(properties.getMcpTokensFile()), mapper);
    McpAuditService audit = new McpAuditService(mapper, properties.getMcpAuditFile());
    return new Fixture(new McpTokenService(store, audit, properties, usersService, clock));
  }

  private record Fixture(McpTokenService service) {
  }
}
