package org.freakz.web.mcp;

import java.util.List;
import java.util.Set;

public record McpAgent(String tokenId, Set<McpTokenScope> scopes, List<String> permissions) {
  public McpAgent {
    scopes = scopes == null ? Set.of() : Set.copyOf(scopes);
    permissions = permissions == null ? List.of() : List.copyOf(permissions);
  }

  public boolean hasScope(McpTokenScope scope) {
    return scopes.stream().anyMatch(granted -> granted.includes(scope));
  }
}
