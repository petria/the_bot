package org.freakz.web.mcp;

import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public class McpTokenStore {

  private final Path file;
  private final JsonMapper jsonMapper;

  public McpTokenStore(Path file, JsonMapper jsonMapper) {
    this.file = Objects.requireNonNull(file, "file");
    this.jsonMapper = Objects.requireNonNull(jsonMapper, "jsonMapper");
  }

  public synchronized List<McpTokenRecord> findAll() {
    if (!Files.exists(file)) {
      return List.of();
    }
    try {
      if (Files.size(file) == 0 || Files.readString(file).isBlank()) {
        return List.of();
      }
      TokenFile container = jsonMapper.readValue(file.toFile(), TokenFile.class);
      return container == null || container.tokens() == null
          ? List.of()
          : List.copyOf(container.tokens());
    } catch (IOException | RuntimeException e) {
      throw new IllegalStateException("Could not read MCP tokens file: " + file.toAbsolutePath(), e);
    }
  }

  public synchronized McpTokenRecord save(McpTokenRecord record) {
    Objects.requireNonNull(record, "record");
    List<McpTokenRecord> records = new ArrayList<>(findAll());
    boolean replaced = false;
    for (int i = 0; i < records.size(); i++) {
      if (records.get(i).id().equals(record.id())) {
        records.set(i, record);
        replaced = true;
        break;
      }
    }
    if (!replaced) {
      records.add(record);
    }
    write(records);
    return record;
  }

  private void write(List<McpTokenRecord> records) {
    try {
      Path absolute = file.toAbsolutePath();
      Path parent = absolute.getParent();
      if (parent != null) {
        Files.createDirectories(parent);
      }
      String json = jsonMapper.writerWithDefaultPrettyPrinter()
          .writeValueAsString(new TokenFile(List.copyOf(records)));
      Path temporary = Files.createTempFile(parent, file.getFileName().toString(), ".tmp");
      Files.writeString(temporary, json, StandardCharsets.UTF_8);
      try {
        Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
      } catch (AtomicMoveNotSupportedException e) {
        Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
      }
    } catch (IOException | RuntimeException e) {
      throw new IllegalStateException("Could not write MCP tokens file: " + file.toAbsolutePath(), e);
    }
  }

  public record TokenFile(List<McpTokenRecord> tokens) {
  }
}
