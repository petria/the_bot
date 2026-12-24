package org.freakz.web.mcp;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
public class McpBearerAuthenticationFilter extends OncePerRequestFilter {

  private final McpTokenService tokenService;
  private final McpRequestValidator requestValidator;

  public McpBearerAuthenticationFilter(McpTokenService tokenService, McpRequestValidator requestValidator) {
    this.tokenService = tokenService;
    this.requestValidator = requestValidator;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request,
      HttpServletResponse response,
      FilterChain filterChain) throws ServletException, IOException {
    try {
      requestValidator.validate(request);
    } catch (IllegalArgumentException e) {
      response.sendError(HttpServletResponse.SC_FORBIDDEN, e.getMessage());
      return;
    }

    String authorization = request.getHeader("Authorization");
    if (authorization == null || !authorization.startsWith("Bearer ")) {
      filterChain.doFilter(request, response);
      return;
    }
    McpAgent agent = tokenService.authenticate(authorization.substring(7).trim());
    if (agent == null) {
      response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Invalid or expired MCP token");
      return;
    }

    SecurityContext context = SecurityContextHolder.createEmptyContext();
    McpAgentPrincipal principal = new McpAgentPrincipal(agent);
    context.setAuthentication(new UsernamePasswordAuthenticationToken(
        principal, null, principal.getAuthorities()));
    SecurityContextHolder.setContext(context);
    try {
      filterChain.doFilter(request, response);
    } finally {
      SecurityContextHolder.clearContext();
    }
  }
}
