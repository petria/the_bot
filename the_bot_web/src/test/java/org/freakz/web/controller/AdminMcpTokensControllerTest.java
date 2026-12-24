package org.freakz.web.controller;

import org.freakz.web.config.TheBotWebProperties;
import org.freakz.web.mcp.McpAuditService;
import org.freakz.web.mcp.McpTokenInfo;
import org.freakz.web.mcp.McpTokenScope;
import org.freakz.web.mcp.McpTokenService;
import org.freakz.web.mcp.McpTokenStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class AdminMcpTokensControllerTest {

  @TempDir
  Path tempDir;

  private McpTokenService tokenService;
  private AdminMcpTokensController controller;
  private JsonMapper jsonMapper;

  @BeforeEach
  void setUp() {
    TheBotWebProperties properties = new TheBotWebProperties();
    properties.setMcpTokensFile(tempDir.resolve("tokens.json").toString());
    properties.setMcpAuditFile(tempDir.resolve("audit.jsonl").toString());
    jsonMapper = JsonMapper.builder().build();
    McpTokenStore store = new McpTokenStore(Path.of(properties.getMcpTokensFile()), jsonMapper);
    McpAuditService audit = new McpAuditService(jsonMapper, properties.getMcpAuditFile());
    tokenService = new McpTokenService(store, audit, properties);
    controller = new AdminMcpTokensController(tokenService);
  }

  @Test
  void createReturnsRawTokenOnceAndListDoesNotExposeIt() {
    AdminMcpTokensController.CreatedTokenResponse created = controller.create(
        new AdminMcpTokensController.CreateRequest("reader", Set.of(McpTokenScope.READ), false));

    assertThat(created.rawToken()).isNotBlank();
    assertThat(created.token().name()).isEqualTo("reader");
    String listed = jsonMapper.writeValueAsString(controller.list());
    assertThat(listed).doesNotContain(created.rawToken()).doesNotContain("tokenHash");
    assertThat(tokenService.authenticate(created.rawToken())).isNotNull();
  }

  @Test
  void rotationAndRevocationInvalidateThePreviousTokens() {
    AdminMcpTokensController.CreatedTokenResponse original = controller.create(
        new AdminMcpTokensController.CreateRequest("command", Set.of(McpTokenScope.COMMAND), false));

    AdminMcpTokensController.CreatedTokenResponse rotated = controller.rotate(original.token().id());
    assertThat(tokenService.authenticate(original.rawToken())).isNull();
    assertThat(tokenService.authenticate(rotated.rawToken())).isNotNull();

    McpTokenInfo revoked = controller.revoke(rotated.token().id());
    assertThat(revoked.revokedAt()).isPositive();
    assertThat(tokenService.authenticate(rotated.rawToken())).isNull();
  }
}
