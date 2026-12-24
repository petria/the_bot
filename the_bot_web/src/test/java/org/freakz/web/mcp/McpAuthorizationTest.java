package org.freakz.web.mcp;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class McpAuthorizationTest {

  private final McpToolCatalog catalog = new McpToolCatalog();
  private final McpAuthorization authorization = new McpAuthorization(catalog);

  @Test
  void catalogContainsEveryExpectedToolExactlyOnce() {
    assertThat(catalog.definitions()).hasSize(40);
    assertThat(catalog.definitions()).extracting(McpToolDefinition::name).doesNotHaveDuplicates();
    assertThat(catalog.find("topCounts.get")).isPresent();
    assertThat(catalog.find("bot.notifications.delete")).isPresent();
  }

  @Test
  void discoveryIsFilteredByRequiredScope() {
    McpAgent reader = new McpAgent("reader", Set.of(McpTokenScope.READ), List.of());
    McpTransportContext context = McpTransportContext.create(
        Map.of(McpRequestContextExtractor.AGENT_KEY, reader));
    List<McpSchema.Tool> tools = List.of(tool("bot.status"), tool("bot.command.execute"));

    assertThat(authorization.filterTools(context, tools))
        .extracting(McpSchema.Tool::name)
        .containsExactly("bot.status");
  }

  @Test
  void commandAndAdminScopesIncludeLowerScopes() {
    McpAgent command = new McpAgent("command", Set.of(McpTokenScope.COMMAND), List.of());
    McpAgent admin = new McpAgent("admin", Set.of(McpTokenScope.ADMIN), List.of());
    McpTransportContext commandContext = McpTransportContext.create(
        Map.of(McpRequestContextExtractor.AGENT_KEY, command));
    McpTransportContext adminContext = McpTransportContext.create(
        Map.of(McpRequestContextExtractor.AGENT_KEY, admin));
    List<McpSchema.Tool> tools = List.of(tool("bot.status"), tool("bot.command.execute"), tool("bot.config.apply"));

    assertThat(authorization.filterTools(commandContext, tools))
        .extracting(McpSchema.Tool::name)
        .containsExactly("bot.status", "bot.command.execute");
    assertThat(authorization.filterTools(adminContext, tools))
        .extracting(McpSchema.Tool::name)
        .containsExactly("bot.status", "bot.command.execute", "bot.config.apply");
  }

  @Test
  void missingAuthenticationFailsClosed() {
    assertThat(authorization.filterTools(McpTransportContext.EMPTY, List.of(tool("bot.status"))))
        .isEmpty();
    assertThatThrownBy(() -> authorization.requireAgent(McpTransportContext.EMPTY))
        .isInstanceOf(SecurityException.class);
  }

  private McpSchema.Tool tool(String name) {
    return McpSchema.Tool.builder(name)
        .inputSchema(Map.of("type", "object"))
        .build();
  }
}
