package org.freakz.web.mcp;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.spec.McpSchema;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class McpAuthorization {

  private final McpToolCatalog catalog;

  public McpAuthorization(McpToolCatalog catalog) {
    this.catalog = catalog;
  }

  public McpAgent requireAgent(McpTransportContext context) {
    if (context != null && context.get(McpRequestContextExtractor.AGENT_KEY) instanceof McpAgent agent) {
      return agent;
    }
    throw new SecurityException("MCP authentication is required");
  }

  public List<McpSchema.Tool> filterTools(McpTransportContext context, List<McpSchema.Tool> tools) {
    if (context == null || !(context.get(McpRequestContextExtractor.AGENT_KEY) instanceof McpAgent agent)) {
      return List.of();
    }
    return tools.stream()
        .filter(tool -> catalog.find(tool.name())
            .map(definition -> agent.hasScope(definition.requiredScope()))
            .orElse(false))
        .toList();
  }
}
