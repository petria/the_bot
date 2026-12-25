package org.freakz.mcp;

import org.freakz.web.mcp.*;

import org.freakz.common.model.stats.LiveCountsSnapshot;
import org.freakz.common.model.engine.EngineResponse;
import org.freakz.common.model.engine.mcp.McpCommandRequest;
import org.freakz.common.model.engine.mcp.McpToolRequest;
import org.freakz.common.model.users.User;
import org.freakz.common.spring.rest.RestConnectionManagerClient;
import org.freakz.common.spring.rest.RestEngineClient;
import org.freakz.common.spring.rest.RestMessageSendClient;
import org.freakz.web.config.AdminAiCommandConfigService;
import org.freakz.web.config.AdminConnectionConfigService;
import org.freakz.web.config.TheBotWebProperties;
import org.freakz.web.controller.SystemController;
import org.freakz.web.security.UsersJsonUserDetailsService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Primary;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(
    classes = McpServerIntegrationTest.Fixture.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
        "the-bot-web.mcp.allowed-hosts=localhost",
        "the-bot-web.mcp.allowed-origins=",
        "the.bot.webPublicBaseUrl="
    })
class McpServerIntegrationTest {

  @TempDir
  static Path tempDir;

  @DynamicPropertySource
  static void mcpFiles(DynamicPropertyRegistry registry) {
    registry.add("the-bot-web.mcp.tokens-file", () -> tempDir.resolve("tokens.json").toString());
    registry.add("the-bot-web.mcp.audit-file", () -> tempDir.resolve("audit.jsonl").toString());
    registry.add("the-bot-web.mcp.actions-file", () -> tempDir.resolve("actions.json").toString());
  }

  @LocalServerPort
  private int port;

  @Autowired
  private McpTokenService tokenService;

  @MockitoBean
  private RestEngineClient engineClient;
  @MockitoBean
  private RestConnectionManagerClient connectionManagerClient;
  @MockitoBean
  private RestMessageSendClient messageSendClient;
  @MockitoBean
  private UsersJsonUserDetailsService usersService;
  @MockitoBean
  private AdminConnectionConfigService connectionConfigService;
  @MockitoBean
  private AdminAiCommandConfigService aiCommandConfigService;
  @MockitoBean
  private SystemController systemController;
  @MockitoBean
  private McpMediaService mediaService;

  private final HttpClient client = HttpClient.newHttpClient();
  private final JsonMapper mapper = JsonMapper.builder().build();

  @Test
  void rejectsMissingAndInvalidBearerTokens() throws Exception {
    assertThat(post(null, request("tools/list")).statusCode()).isEqualTo(401);
    assertThat(post("not-a-valid-token", request("tools/list")).statusCode()).isEqualTo(401);
  }

  @Test
  void filtersDiscoveryAndDeniesUnauthorizedToolBeforeExecution() throws Exception {
    McpTokenService.CreatedToken reader = tokenService.create("reader", Set.of(McpTokenScope.READ));
    McpTokenService.CreatedToken command = tokenService.create("command", Set.of(McpTokenScope.COMMAND));

    HttpResponse<String> readerList = post(reader.rawToken(), request("tools/list"));
    assertThat(readerList.statusCode()).isEqualTo(200);
    Set<String> readerTools = toolNames(readerList.body());
    assertThat(readerTools).contains("topCounts.get").doesNotContain("bot.command.execute", "bot.config.apply");

    HttpResponse<String> commandList = post(command.rawToken(), request("tools/list"));
    assertThat(commandList.statusCode()).isEqualTo(200);
    assertThat(toolNames(commandList.body()))
        .contains("topCounts.get", "bot.command.execute")
        .doesNotContain("bot.config.apply");

    HttpResponse<String> denied = post(reader.rawToken(), request("tools/call",
        "{\"name\":\"bot.config.apply\",\"arguments\":{}}"));
    assertThat(denied.statusCode()).isEqualTo(200);
    assertThat(mapper.readTree(denied.body()).path("result").path("isError").asBoolean()).isTrue();
    verify(connectionConfigService, never()).saveAndApplyConfig(any());
  }

  @Test
  void returnsInternalTopCounterDataToAReader() throws Exception {
    McpTokenService.CreatedToken reader = tokenService.create("reader", Set.of(McpTokenScope.READ));
    LiveCountsSnapshot snapshot = new LiveCountsSnapshot(
        "IRCNet", "GLUGGA_COUNT", "glugga", 3, 1, List.of(), Instant.parse("2026-01-01T00:00:00Z"));
    when(engineClient.getLiveCounts("IRCNet", "GLUGGA_COUNT")).thenReturn(ResponseEntity.ok(snapshot));

    HttpResponse<String> response = post(reader.rawToken(), request("tools/call",
        "{\"name\":\"topCounts.get\",\"arguments\":{\"network\":\"IRCNet\",\"counterKey\":\"GLUGGA_COUNT\"}}"));

    assertThat(response.statusCode()).isEqualTo(200);
    JsonNode result = mapper.readTree(response.body()).path("result");
    assertThat(result.path("isError").asBoolean()).isFalse();
    assertThat(result.toString()).contains("GLUGGA_COUNT");
    verify(engineClient).getLiveCounts("IRCNet", "GLUGGA_COUNT");
  }

  @Test
  void mutatingCallRequiresIdempotencyMetadataBeforeExecution() throws Exception {
    McpTokenService.CreatedToken command = tokenService.create("command", Set.of(McpTokenScope.COMMAND));

    HttpResponse<String> response = post(command.rawToken(), request("tools/call",
        "{\"name\":\"bot.message.send\",\"arguments\":{\"message\":\"hello\",\"echoToAlias\":\"#channel\"}}"));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(mapper.readTree(response.body()).path("result").path("isError").asBoolean()).isTrue();
    verifyNoInteractions(messageSendClient);
  }

  @Test
  void forwardsAuthenticatedScopesToInternalEngineRequests() throws Exception {
    McpTokenService.CreatedToken reader = tokenService.create("reader", Set.of(McpTokenScope.READ));
    McpTokenService.CreatedToken command = tokenService.create("command", Set.of(McpTokenScope.COMMAND));
    when(engineClient.executeMcpCommand(any()))
        .thenReturn(ResponseEntity.ok(EngineResponse.builder().message("ok").build()));
    when(engineClient.executeMcpTool(any())).thenReturn(ResponseEntity.ok("{\"ok\":true}"));

    HttpResponse<String> commandResponse = post(command.rawToken(), request("tools/call",
        "{\"name\":\"bot.command.execute\",\"arguments\":{\"command\":\"!ping\"},\"_meta\":{\"idempotencyKey\":\"command-ping\"}}"));
    HttpResponse<String> toolResponse = post(reader.rawToken(), request("tools/call",
        "{\"name\":\"weather.current\",\"arguments\":{\"locations\":[\"Turku\"]}}"));

    assertThat(commandResponse.statusCode()).isEqualTo(200);
    assertThat(toolResponse.statusCode()).isEqualTo(200);
    ArgumentCaptor<McpCommandRequest> commandRequest = ArgumentCaptor.forClass(McpCommandRequest.class);
    ArgumentCaptor<McpToolRequest> toolRequest = ArgumentCaptor.forClass(McpToolRequest.class);
    verify(engineClient).executeMcpCommand(commandRequest.capture());
    verify(engineClient).executeMcpTool(toolRequest.capture());
    assertThat(commandRequest.getValue().scopes()).containsExactly("COMMAND");
    assertThat(commandRequest.getValue().username()).isEqualTo("mcp-agent");
    assertThat(toolRequest.getValue().scopes()).containsExactly("READ");
    assertThat(toolRequest.getValue().username()).isEqualTo("mcp-agent");
  }

  @Test
  void userManagementDoesNotExposePasswordHashes() throws Exception {
    McpTokenService.CreatedToken admin = tokenService.create("admin", Set.of(McpTokenScope.ADMIN));
    User user = User.builder()
        .username("new-user")
        .password("password-hash")
        .permissions(List.of())
        .build();
    user.setId(9L);
    when(usersService.deleteUser(9L)).thenReturn(user);

    HttpResponse<String> response = post(admin.rawToken(), request("tools/call",
        "{\"name\":\"bot.users.delete\",\"arguments\":{\"id\":9},\"_meta\":{\"idempotencyKey\":\"delete-user-9\"}}"));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(mapper.readTree(response.body()).path("result").path("isError").asBoolean()).isFalse();
    assertThat(response.body()).contains("new-user").doesNotContain("password-hash");
  }

  @Test
  void textCreationRequiresCommandScopeAndPreservesArguments() throws Exception {
    var reader = tokenService.create("text-reader", Set.of(McpTokenScope.READ));
    var writer = tokenService.create("text-writer", Set.of(McpTokenScope.COMMAND));
    assertThat(toolNames(post(reader.rawToken(), request("tools/list")).body())).doesNotContain("bot.media.text.create");
    assertThat(toolNames(post(writer.rawToken(), request("tools/list")).body())).contains("bot.media.text.create");
    when(mediaService.createText(any(), any())).thenReturn(new McpMediaService.TextResult(
        "https://bot.test/m/test", Instant.now(), "not_requested", null));
    String params = "{\"name\":\"bot.media.text.create\",\"arguments\":{\"filename\":\"notes.txt\",\"text\":\"  hello  \"},\"_meta\":{\"idempotencyKey\":\"create-notes\"}}";
    var denied = post(reader.rawToken(), request("tools/call", params));
    assertThat(mapper.readTree(denied.body()).path("result").path("isError").asBoolean()).isTrue();
    verifyNoInteractions(mediaService);
    var response = post(writer.rawToken(), request("tools/call", params));
    assertThat(mapper.readTree(response.body()).path("result").path("isError").asBoolean()).isFalse();
    verify(mediaService).createText(eq(java.util.Map.of("filename", "notes.txt", "text", "  hello  ")), any());
  }

  private String request(String method) {
    return request(method, null);
  }

  private String request(String method, String toolParams) {
    String params = toolParams == null ? "\"params\":{}" : "\"params\":" + toolParams;
    return "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"" + method + "\"," + params + "}";
  }

  private HttpResponse<String> post(String token, String body) throws Exception {
    HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/mcp"))
        .header("Content-Type", "application/json")
        .header("Accept", "application/json, text/event-stream")
        .POST(HttpRequest.BodyPublishers.ofString(body));
    if (token != null) {
      builder.header("Authorization", "Bearer " + token);
    }
    return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
  }

  private Set<String> toolNames(String body) throws Exception {
    JsonNode tools = mapper.readTree(body).path("result").path("tools");
    Set<String> names = new HashSet<>();
    for (JsonNode tool : tools) {
      names.add(tool.path("name").asText());
    }
    return names;
  }

  @Configuration(proxyBeanMethods = false)
  @org.springframework.boot.autoconfigure.EnableAutoConfiguration
  @EnableConfigurationProperties(TheBotWebProperties.class)
  @ComponentScan(basePackages = "org.freakz.web.mcp")
  static class Fixture {

    @Bean
    @Primary
    JsonMapper jsonMapper() {
      return JsonMapper.builder().findAndAddModules().build();
    }
  }
}
