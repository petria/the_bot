package org.freakz.web.mcp;

import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapper;
import io.modelcontextprotocol.spec.McpStatelessServerTransport;
import org.springframework.ai.mcp.server.webmvc.transport.WebMvcStatelessServerTransport;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerResponse;
import tools.jackson.databind.json.JsonMapper;

@Configuration
public class McpTransportConfiguration {

  @Bean
  public WebMvcStatelessServerTransport webMvcStatelessServerTransport(
      @Qualifier("jsonMapper") JsonMapper jsonMapper,
      McpRequestContextExtractor contextExtractor,
      McpTransportSecurityValidator securityValidator,
      @Value("${spring.ai.mcp.server.streamable-http.mcp-endpoint:/mcp}") String endpoint) {
    return WebMvcStatelessServerTransport.builder()
        .jsonMapper(new JacksonMcpJsonMapper(jsonMapper))
        .messageEndpoint(endpoint)
        .contextExtractor(contextExtractor)
        .securityValidator(securityValidator)
        .build();
  }

  @Bean
  @Primary
  public SecureMcpStatelessServerTransport secureMcpStatelessServerTransport(
      WebMvcStatelessServerTransport delegate,
      McpAuthorization authorization) {
    return new SecureMcpStatelessServerTransport(delegate, authorization);
  }

  @Bean(name = "webMvcStatelessServerRouterFunction")
  public RouterFunction<ServerResponse> webMvcStatelessServerRouterFunction(
      SecureMcpStatelessServerTransport transport) {
    return transport.getRouterFunction();
  }
}
