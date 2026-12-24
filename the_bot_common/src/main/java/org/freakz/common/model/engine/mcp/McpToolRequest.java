package org.freakz.common.model.engine.mcp;

import java.util.Map;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;

public record McpToolRequest(
    String username,
    String tool,
    Map<String, Object> arguments,
    String network,
    String echoToAlias,
    Integer fromConnectionId,
    List<String> scopes) {

  public McpToolRequest(
      String username,
      String tool,
      Map<String, Object> arguments,
      String network,
      String echoToAlias,
      Integer fromConnectionId) {
    this(username, tool, arguments, network, echoToAlias, fromConnectionId, List.of(McpAccessPolicy.READ));
  }

  public McpToolRequest {
    arguments = arguments == null
        ? Map.of()
        : Collections.unmodifiableMap(new LinkedHashMap<>(arguments));
    scopes = scopes == null ? List.of() : List.copyOf(scopes);
  }
}
