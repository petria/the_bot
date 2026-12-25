package org.freakz.web.mcp;

import org.freakz.web.config.TheBotWebProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;

@Configuration
public class McpConfiguration {

  @Bean
  public McpTokenStore mcpTokenStore(TheBotWebProperties properties, JsonMapper jsonMapper) {
    return new McpTokenStore(Path.of(properties.getMcpTokensFile()), jsonMapper);
  }

  @Bean
  public McpActionStore mcpActionStore(TheBotWebProperties properties, JsonMapper jsonMapper) {
    return new McpActionStore(Path.of(properties.getMcpActionsFile()), jsonMapper);
  }
}
