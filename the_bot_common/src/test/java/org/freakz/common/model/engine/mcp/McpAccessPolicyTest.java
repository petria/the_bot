package org.freakz.common.model.engine.mcp;

import org.freakz.common.users.BotPermission;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class McpAccessPolicyTest {

  @Test
  void commandScopeIncludesReadsButNotAdministrativePermissions() {
    List<String> permissions = McpAccessPolicy.permissionsFor(List.of(McpAccessPolicy.COMMAND));

    assertThat(McpAccessPolicy.hasScope(List.of(McpAccessPolicy.COMMAND), McpAccessPolicy.READ)).isTrue();
    assertThat(McpAccessPolicy.hasScope(List.of(McpAccessPolicy.COMMAND), McpAccessPolicy.COMMAND)).isTrue();
    assertThat(permissions).contains(
        BotPermission.CHANNELS_SEND_ALL,
        BotPermission.LOGS_READ_ALL_PUBLIC_CHANNELS);
    assertThat(permissions).doesNotContain(
        BotPermission.LOGS_READ_ALL,
        BotPermission.LOGS_READ_ALL_PRIVATE_CHATS,
        BotPermission.COMMANDS_ADMIN,
        BotPermission.WEB_ADMIN,
        BotPermission.USERS_MANAGE,
        BotPermission.CONFIG_EDIT,
        BotPermission.CHANNEL_ADMIN_ALL,
        BotPermission.CHANNEL_MODE_ALL);
  }

  @Test
  void adminScopeIncludesEveryCapability() {
    List<String> permissions = McpAccessPolicy.permissionsFor(List.of(McpAccessPolicy.ADMIN));

    assertThat(McpAccessPolicy.hasScope(List.of(McpAccessPolicy.ADMIN), McpAccessPolicy.READ)).isTrue();
    assertThat(McpAccessPolicy.hasScope(List.of(McpAccessPolicy.ADMIN), McpAccessPolicy.COMMAND)).isTrue();
    assertThat(permissions).contains(
        BotPermission.LOGS_READ_ALL,
        BotPermission.COMMANDS_ADMIN,
        BotPermission.WEB_ADMIN,
        BotPermission.USERS_MANAGE,
        BotPermission.CONFIG_EDIT,
        BotPermission.CHANNEL_ADMIN_ALL,
        BotPermission.CHANNEL_MODE_ALL);
  }

  @Test
  void missingAndUnknownScopesFailClosed() {
    assertThatThrownBy(() -> McpAccessPolicy.requireScopes(List.of()))
        .isInstanceOf(SecurityException.class);
    assertThatThrownBy(() -> McpAccessPolicy.requireScopes(List.of("UNKNOWN")))
        .isInstanceOf(SecurityException.class);
  }
}
