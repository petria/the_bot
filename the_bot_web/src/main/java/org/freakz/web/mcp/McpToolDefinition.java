package org.freakz.web.mcp;

import java.util.Map;

public record McpToolDefinition(
    String name,
    String description,
    McpTokenScope requiredScope,
    Map<String, Object> inputSchema) {

  public McpToolDefinition {
    inputSchema = Map.copyOf(inputSchema);
  }
}
