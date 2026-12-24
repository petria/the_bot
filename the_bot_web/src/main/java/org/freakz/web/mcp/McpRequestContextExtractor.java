package org.freakz.web.mcp;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpTransportContextExtractor;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.function.ServerRequest;

import java.util.Map;

@Component
public class McpRequestContextExtractor implements McpTransportContextExtractor<ServerRequest> {

  public static final String AGENT_KEY = "org.freakz.web.mcp.agent";

  private final McpTokenService tokenService;

  public McpRequestContextExtractor(McpTokenService tokenService) {
    this.tokenService = tokenService;
  }

  @Override
  public McpTransportContext extract(ServerRequest request) {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication != null && authentication.getPrincipal() instanceof McpAgentPrincipal principal) {
      return context(principal.getAgent());
    }
    String authorization = request.headers().asHttpHeaders().getFirst(HttpHeaders.AUTHORIZATION);
    if (authorization != null && authorization.startsWith("Bearer ")) {
      return context(tokenService.authenticate(authorization.substring(7).trim()));
    }
    return McpTransportContext.EMPTY;
  }

  private McpTransportContext context(McpAgent agent) {
    return agent == null ? McpTransportContext.EMPTY : McpTransportContext.create(Map.of(AGENT_KEY, agent));
  }
}
