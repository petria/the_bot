package org.freakz.web.mcp;

import io.modelcontextprotocol.server.McpStatelessServerFeatures;
import io.modelcontextprotocol.spec.McpSchema;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class McpToolSpecifications {

  @Bean
  public List<McpStatelessServerFeatures.SyncToolSpecification> mcpSyncToolSpecifications(
      McpToolCatalog catalog,
      McpToolExecutor executor,
      McpAuthorization authorization) {
    return catalog.definitions().stream()
        .map(definition -> specification(definition, executor, authorization))
        .toList();
  }

  private McpStatelessServerFeatures.SyncToolSpecification specification(
      McpToolDefinition definition,
      McpToolExecutor executor,
      McpAuthorization authorization) {
    McpSchema.Tool tool = McpSchema.Tool.builder(definition.name())
        .description(definition.description())
        .inputSchema(definition.inputSchema())
        .build();
    return new McpStatelessServerFeatures.SyncToolSpecification(tool, (context, request) -> {
      try {
        McpAgent agent = authorization.requireAgent(context);
        String idempotencyKey = null;
        if (request.meta() != null
            && request.meta().get("idempotencyKey") instanceof String value) {
          idempotencyKey = value;
        }
        String result = executor.execute(definition.name(), request.arguments(), agent, idempotencyKey);
        return McpSchema.CallToolResult.builder()
            .addTextContent(result)
            .isError(false)
            .build();
      } catch (RuntimeException e) {
        String message = e.getMessage() == null || e.getMessage().isBlank()
            ? e.getClass().getSimpleName()
            : e.getMessage();
        return McpSchema.CallToolResult.builder()
            .addTextContent(message.length() > 500 ? message.substring(0, 500) : message)
            .isError(true)
            .build();
      }
    });
  }
}
