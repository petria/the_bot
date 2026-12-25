package org.freakz.web.mcp;

import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Durable idempotency records for side-effecting MCP tool calls. */
public class McpActionStore {

  private final McpFileStoreSupport files;
  private final JsonMapper jsonMapper;

  public McpActionStore(Path file, JsonMapper jsonMapper) {
    this.files = new McpFileStoreSupport(file);
    this.jsonMapper = Objects.requireNonNull(jsonMapper, "jsonMapper");
  }

  public BeginResult begin(
      String tokenId, String toolName, String idempotencyKey, String requestFingerprint) {
    return files.withLock(() -> {
      List<ActionRecord> records = new ArrayList<>(readAll());
      for (ActionRecord existing : records) {
        if (!matches(existing, tokenId, toolName, idempotencyKey)) {
          continue;
        }
        if (!Objects.equals(existing.requestFingerprint(), requestFingerprint)) {
          throw new IllegalArgumentException("MCP idempotency key was already used with different arguments");
        }
        return new BeginResult(existing, false);
      }
      ActionRecord created = new ActionRecord(tokenId, toolName, idempotencyKey,
          requestFingerprint, State.IN_PROGRESS, null, null);
      records.add(created);
      write(records);
      return new BeginResult(created, true);
    });
  }

  public ActionRecord complete(
      String tokenId, String toolName, String idempotencyKey, String requestFingerprint,
      String result, String error) {
    return files.withLock(() -> {
      List<ActionRecord> records = new ArrayList<>(readAll());
      for (int i = 0; i < records.size(); i++) {
        ActionRecord existing = records.get(i);
        if (!matches(existing, tokenId, toolName, idempotencyKey)) {
          continue;
        }
        if (!Objects.equals(existing.requestFingerprint(), requestFingerprint)) {
          throw new IllegalArgumentException("MCP idempotency key was already used with different arguments");
        }
        if (existing.state() != State.IN_PROGRESS) {
          throw new IllegalStateException("MCP action is already complete");
        }
        ActionRecord completed = new ActionRecord(tokenId, toolName, idempotencyKey,
            requestFingerprint, State.COMPLETED, result, error);
        records.set(i, completed);
        write(records);
        return completed;
      }
      throw new IllegalStateException("MCP action is not in progress");
    });
  }

  private List<ActionRecord> readAll() {
    Path file = files.file();
    if (!Files.exists(file)) {
      return List.of();
    }
    try {
      if (Files.size(file) == 0 || Files.readString(file).isBlank()) {
        return List.of();
      }
      ActionFile container = jsonMapper.readValue(file.toFile(), ActionFile.class);
      return container == null || container.actions() == null
          ? List.of()
          : List.copyOf(container.actions());
    } catch (IOException | RuntimeException e) {
      throw new IllegalStateException("Could not read MCP actions file: " + file, e);
    }
  }

  private void write(List<ActionRecord> records) {
    try {
      String json = jsonMapper.writerWithDefaultPrettyPrinter()
          .writeValueAsString(new ActionFile(List.copyOf(records)));
      files.writeAtomically(json);
    } catch (IOException | RuntimeException e) {
      throw new IllegalStateException("Could not write MCP actions file: " + files.file(), e);
    }
  }

  private static boolean matches(
      ActionRecord record, String tokenId, String toolName, String idempotencyKey) {
    return Objects.equals(record.tokenId(), tokenId)
        && Objects.equals(record.toolName(), toolName)
        && Objects.equals(record.idempotencyKey(), idempotencyKey);
  }

  public enum State {
    IN_PROGRESS,
    COMPLETED
  }

  public record ActionRecord(
      String tokenId,
      String toolName,
      String idempotencyKey,
      String requestFingerprint,
      State state,
      String result,
      String error) {
  }

  public record BeginResult(ActionRecord record, boolean created) {
  }

  public record ActionFile(List<ActionRecord> actions) {
  }
}
