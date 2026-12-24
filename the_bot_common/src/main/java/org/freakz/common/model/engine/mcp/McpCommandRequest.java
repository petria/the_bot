package org.freakz.common.model.engine.mcp;

import java.util.List;

public record McpCommandRequest(
    String username,
    String command,
    String network,
    String echoToAlias,
    Integer fromConnectionId,
    List<String> scopes) {

  public McpCommandRequest(
      String username,
      String command,
      String network,
      String echoToAlias,
      Integer fromConnectionId) {
    this(username, command, network, echoToAlias, fromConnectionId, List.of(McpAccessPolicy.COMMAND));
  }

  public McpCommandRequest {
    scopes = scopes == null ? List.of() : List.copyOf(scopes);
  }
}
