package org.freakz.web.mcp;

import org.freakz.common.model.connectionmanager.SendMessageByEchoToAliasResponse;
import org.freakz.common.spring.rest.RestMessageSendClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class McpToolExecutorTest {

  @TempDir
  private Path tempDir;

  private final JsonMapper mapper = JsonMapper.builder().build();
  private final McpAgent commandAgent = new McpAgent(
      "command-token", Set.of(McpTokenScope.COMMAND), List.of());

  @Test
  void missingIdempotencyKeyIsRejectedBeforeSending() {
    RestMessageSendClient sender = mock(RestMessageSendClient.class);
    McpToolExecutor executor = executor(sender, mock(McpAuditService.class), actions());

    assertThatThrownBy(() -> executor.execute("bot.message.send", args("hello"), commandAgent))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("idempotency key");
    verifyNoInteractions(sender);
  }

  @Test
  void completedActionIsReplayedAcrossStoreInstances() {
    RestMessageSendClient sender = mock(RestMessageSendClient.class);
    when(sender.sendMessageByEchoToAlias(any())).thenReturn(sendResponse());
    McpAuditService audit = mock(McpAuditService.class);
    Path actionsFile = tempDir.resolve("actions.json");
    McpToolExecutor executor = executor(sender, audit, new McpActionStore(actionsFile, mapper));

    String first = executor.execute("bot.message.send", args("hello"), commandAgent, "key-1");
    String second = executor.execute("bot.message.send", args("hello"), commandAgent, "key-1");
    McpToolExecutor restarted = executor(sender, audit, new McpActionStore(actionsFile, mapper));
    String afterRestart = restarted.execute("bot.message.send", args("hello"), commandAgent, "key-1");

    assertThat(second).isEqualTo(first);
    assertThat(afterRestart).isEqualTo(first);
    verify(sender, times(1)).sendMessageByEchoToAlias(any());
  }

  @Test
  void idempotencyKeyCannotBeReusedWithDifferentArguments() {
    RestMessageSendClient sender = mock(RestMessageSendClient.class);
    when(sender.sendMessageByEchoToAlias(any())).thenReturn(sendResponse());
    McpToolExecutor executor = executor(sender, mock(McpAuditService.class), actions());
    executor.execute("bot.message.send", args("hello"), commandAgent, "key-1");

    assertThatThrownBy(() -> executor.execute(
        "bot.message.send", args("goodbye"), commandAgent, "key-1"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("different arguments");
    verify(sender, times(1)).sendMessageByEchoToAlias(any());
  }

  @Test
  void inProgressActionBlocksRetry() throws Exception {
    RestMessageSendClient sender = mock(RestMessageSendClient.class);
    McpActionStore actions = actions();
    actions.begin(commandAgent.tokenId(), "bot.message.send", "key-1", fingerprint(args("hello")));
    McpToolExecutor executor = executor(sender, mock(McpAuditService.class), actions);

    assertThatThrownBy(() -> executor.execute(
        "bot.message.send", args("hello"), commandAgent, "key-1"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("already in progress");
    verifyNoInteractions(sender);
  }

  @Test
  void auditFailureDoesNotTurnSuccessfulSendIntoRetryableFailure() {
    RestMessageSendClient sender = mock(RestMessageSendClient.class);
    when(sender.sendMessageByEchoToAlias(any())).thenReturn(sendResponse());
    McpAuditService audit = mock(McpAuditService.class);
    doThrow(new IllegalStateException("audit unavailable")).when(audit).record(
        eq("tool.called"), eq(commandAgent.tokenId()), eq("bot.message.send"),
        eq("success"), isNull());
    McpToolExecutor executor = executor(sender, audit, actions());

    String first = executor.execute("bot.message.send", args("hello"), commandAgent, "key-1");
    String replay = executor.execute("bot.message.send", args("hello"), commandAgent, "key-1");

    assertThat(replay).isEqualTo(first);
    verify(sender, times(1)).sendMessageByEchoToAlias(any());
  }

  @Test
  void failedActionIsNotExecutedAgainOnRetry() {
    RestMessageSendClient sender = mock(RestMessageSendClient.class);
    when(sender.sendMessageByEchoToAlias(any()))
        .thenThrow(new IllegalStateException("send failed"))
        .thenReturn(sendResponse());
    McpToolExecutor executor = executor(sender, mock(McpAuditService.class), actions());

    assertThatThrownBy(() -> executor.execute(
        "bot.message.send", args("hello"), commandAgent, "key-1"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("send failed");
    assertThatThrownBy(() -> executor.execute(
        "bot.message.send", args("hello"), commandAgent, "key-1"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("send failed");
    verify(sender, times(1)).sendMessageByEchoToAlias(any());
  }

  @Test
  void actionResultsAreRedactedBeforePersistenceAndReplay() throws Exception {
    RestMessageSendClient sender = mock(RestMessageSendClient.class);
    doReturn(ResponseEntity.ok(Map.of(
        "message", "sent",
        "apiKey", "secret-api-value",
        "passwordHash", "secret-password-hash-value",
        "tokenHash", "secret-token-hash-value",
        "nested", Map.of("password", "secret-password-value"),
        "email", "private@example.test",
        "chatIdentities", List.of(Map.of("username", "linked-user")))))
        .when(sender).sendMessageByEchoToAlias(any());
    Path actionsFile = tempDir.resolve("actions.json");
    McpToolExecutor executor = executor(
        sender, mock(McpAuditService.class), new McpActionStore(actionsFile, mapper));

    String first = executor.execute("bot.message.send", args("hello"), commandAgent, "key-1");
    String replay = executor.execute("bot.message.send", args("hello"), commandAgent, "key-1");
    String stored = Files.readString(actionsFile);

    assertThat(first).contains("sent")
        .doesNotContain("secret-api-value", "secret-password-hash-value", "secret-token-hash-value",
            "secret-password-value", "private@example.test", "linked-user");
    assertThat(stored).doesNotContain(
        "secret-api-value", "secret-password-hash-value", "secret-token-hash-value",
        "secret-password-value", "private@example.test", "linked-user");
    assertThat(replay).isEqualTo(first);
    verify(sender, times(1)).sendMessageByEchoToAlias(any());
  }

  private McpToolExecutor executor(
      RestMessageSendClient sender, McpAuditService audit, McpActionStore actions) {
    return new McpToolExecutor(
        new McpToolCatalog(), audit, null, null, sender, null, null, null, null,
        mapper, null, actions);
  }

  private McpActionStore actions() {
    return new McpActionStore(tempDir.resolve("actions.json"), mapper);
  }

  private Map<String, Object> args(String message) {
    return Map.of("message", message, "echoToAlias", "#channel");
  }

  private ResponseEntity<SendMessageByEchoToAliasResponse> sendResponse() {
    SendMessageByEchoToAliasResponse response = new SendMessageByEchoToAliasResponse();
    response.setSentTo("#channel");
    return ResponseEntity.ok(response);
  }

  private String fingerprint(Map<String, Object> args) throws Exception {
    String value = "bot.message.send\n" + mapper.writeValueAsString(args);
    byte[] digest = MessageDigest.getInstance("SHA-256")
        .digest(value.getBytes(StandardCharsets.UTF_8));
    return HexFormat.of().formatHex(digest);
  }
}
