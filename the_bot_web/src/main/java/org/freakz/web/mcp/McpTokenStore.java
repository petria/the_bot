package org.freakz.web.mcp;

import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public class McpTokenStore {

  private final McpFileStoreSupport files;
  private final JsonMapper jsonMapper;

  public McpTokenStore(Path file, JsonMapper jsonMapper) {
    this.files = new McpFileStoreSupport(file);
    this.jsonMapper = Objects.requireNonNull(jsonMapper, "jsonMapper");
  }

  public List<McpTokenRecord> findAll() {
    return files.withLock(this::readAll);
  }

  public McpTokenRecord save(McpTokenRecord record) {
    Objects.requireNonNull(record, "record");
    return files.withLock(() -> {
      List<McpTokenRecord> records = new ArrayList<>(readAll());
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
    });
  }

  /** Atomically updates usage only if the token is still active in the current file. */
  public McpTokenRecord updateLastUsedIfActive(String tokenHash, long now) {
    return files.withLock(() -> {
      List<McpTokenRecord> records = new ArrayList<>(readAll());
      for (int i = 0; i < records.size(); i++) {
        McpTokenRecord current = records.get(i);
        if (!MessageDigest.isEqual(tokenHash.getBytes(StandardCharsets.UTF_8),
            current.tokenHash().getBytes(StandardCharsets.UTF_8))) {
          continue;
        }
        if (!current.isActive(now)) {
          return null;
        }
        McpTokenRecord used = current.withLastUsedAt(now);
        records.set(i, used);
        write(records);
        return used;
      }
      return null;
    });
  }

  /** Atomically revokes the current record instead of saving a stale copy. */
  public McpTokenRecord updateRevoked(String id, long revokedAt) {
    return files.withLock(() -> {
      List<McpTokenRecord> records = new ArrayList<>(readAll());
      for (int i = 0; i < records.size(); i++) {
        McpTokenRecord current = records.get(i);
        if (!current.id().equals(id)) {
          continue;
        }
        McpTokenRecord revoked = current.withRevokedAt(revokedAt);
        records.set(i, revoked);
        write(records);
        return revoked;
      }
      return null;
    });
  }

  private List<McpTokenRecord> readAll() {
    Path file = files.file();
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
      throw new IllegalStateException("Could not read MCP tokens file: " + file, e);
    }
  }

  private void write(List<McpTokenRecord> records) {
    try {
      String json = jsonMapper.writerWithDefaultPrettyPrinter()
          .writeValueAsString(new TokenFile(List.copyOf(records)));
      files.writeAtomically(json);
    } catch (IOException | RuntimeException e) {
      throw new IllegalStateException("Could not write MCP tokens file: " + files.file(), e);
    }
  }

  public record TokenFile(List<McpTokenRecord> tokens) {
  }
}
