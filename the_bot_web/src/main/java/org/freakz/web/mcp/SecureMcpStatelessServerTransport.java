package org.freakz.web.mcp;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpStatelessServerHandler;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpStatelessServerTransport;
import org.springframework.ai.mcp.server.webmvc.transport.WebMvcStatelessServerTransport;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerResponse;
import reactor.core.publisher.Mono;

import java.util.List;

public final class SecureMcpStatelessServerTransport implements McpStatelessServerTransport {

  private final WebMvcStatelessServerTransport delegate;
  private final McpAuthorization authorization;

  public SecureMcpStatelessServerTransport(
      WebMvcStatelessServerTransport delegate, McpAuthorization authorization) {
    this.delegate = delegate;
    this.authorization = authorization;
  }

  @Override
  public void setMcpHandler(McpStatelessServerHandler handler) {
    delegate.setMcpHandler(new McpStatelessServerHandler() {
      @Override
      public Mono<McpSchema.JSONRPCResponse> handleRequest(
          McpTransportContext context, McpSchema.JSONRPCRequest request) {
        Mono<McpSchema.JSONRPCResponse> response = handler.handleRequest(context, request);
        if (!McpSchema.METHOD_TOOLS_LIST.equals(request.method())) {
          return response;
        }
        return response.map(result -> filterTools(context, result));
      }

      @Override
      public Mono<Void> handleNotification(
          McpTransportContext context, McpSchema.JSONRPCNotification notification) {
        return handler.handleNotification(context, notification);
      }
    });
  }

  private McpSchema.JSONRPCResponse filterTools(
      McpTransportContext context, McpSchema.JSONRPCResponse response) {
    if (!(response.result() instanceof McpSchema.ListToolsResult result)) {
      return response;
    }
    McpSchema.ListToolsResult filtered = new McpSchema.ListToolsResult(
        authorization.filterTools(context, result.tools()), result.nextCursor(), result.meta());
    return McpSchema.JSONRPCResponse.result(response.id(), filtered);
  }

  public RouterFunction<ServerResponse> getRouterFunction() {
    return delegate.getRouterFunction();
  }

  @Override
  public Mono<Void> closeGracefully() {
    return delegate.closeGracefully();
  }

  @Override
  public void close() {
    delegate.close();
  }

  @Override
  public List<String> protocolVersions() {
    return delegate.protocolVersions();
  }
}
