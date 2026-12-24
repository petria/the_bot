package org.freakz.web.mcp;

import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;

@Service
public class McpAuditService {

  private final Path file;
  private final JsonMapper jsonMapper;

  public McpAuditService(JsonMapper jsonMapper,
      @Value("${the-bot-web.mcp.audit-file:runtime/data/mcp-audit.jsonl}") String file) {
    this.file = Path.of(file);
    this.jsonMapper = jsonMapper;
  }

  public synchronized void record(String event, String tokenId, String tool, String outcome, String detail) {
    try {
      Path absolute = file.toAbsolutePath();
      if (absolute.getParent() != null) {
        Files.createDirectories(absolute.getParent());
      }
      ObjectNode entry = jsonMapper.createObjectNode();
      entry.put("timestamp", Instant.now().toString());
      entry.put("event", event);
      if (tokenId != null) {
        entry.put("tokenId", tokenId);
      }
      if (tool != null) {
        entry.put("tool", tool);
      }
      entry.put("outcome", outcome);
      if (detail != null && !detail.isBlank()) {
        entry.put("detail", detail);
      }
      Files.writeString(absolute, jsonMapper.writeValueAsString(entry) + "\n", StandardCharsets.UTF_8,
          StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    } catch (IOException e) {
      throw new IllegalStateException("Could not write MCP audit log", e);
    }
  }
}
