package org.freakz.engine.commands;

import org.freakz.common.model.botconfig.BotConfig;
import org.freakz.common.model.botconfig.TheBotConfig;
import org.freakz.common.model.dto.DataNodeBase;
import org.freakz.common.model.engine.EngineRequest;
import org.freakz.common.model.users.User;
import org.freakz.common.spring.rest.RestMessageSendClient;
import org.freakz.common.users.BotPermission;
import org.freakz.engine.commands.ai.AiCommandRegistryService;
import org.freakz.engine.commands.output.ReplyOutputService;
import org.freakz.engine.config.ConfigService;
import org.freakz.engine.config.ConfiguredChannelResolver;
import org.freakz.engine.data.service.UsersService;
import org.freakz.engine.services.HokanServices;
import org.freakz.engine.services.ProcessingIndicatorService;
import org.freakz.engine.services.ai.commands.HermesAiCommandService;
import org.freakz.engine.services.console.ConsoleOutputService;
import org.freakz.engine.services.notifications.PrivateChatAlertService;
import org.freakz.engine.services.urls.UrlResolutionService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doReturn;

class BotEngineMcpTest {

  @Test
  void commandScopeDoesNotInheritAdministrativePermissions() throws Exception {
    Fixture fixture = fixture();

    User scoped = fixture.engine().resolveMcpUser(request("!ping"), List.of("COMMAND"), true);

    assertThat(scoped.getUsername()).isEqualTo("mcp-agent");
    assertThat(scoped.getPermissions()).contains(BotPermission.CHANNELS_SEND_ALL);
    assertThat(scoped.getPermissions()).doesNotContain(
        BotPermission.COMMANDS_ADMIN,
        BotPermission.WEB_ADMIN,
        BotPermission.USERS_MANAGE,
        BotPermission.CONFIG_EDIT,
        BotPermission.CHANNEL_ADMIN_ALL,
        BotPermission.CHANNEL_MODE_ALL);
  }

  @Test
  void commandReplyIsReturnedWithoutSendingAChatMessage() throws Exception {
    Fixture fixture = fixture();

    var result = fixture.engine().handleMcpCommand(request("!ping"), List.of("COMMAND"));

    assertThat(result.getReplyMessage()).startsWith("pOnG:");
    verify(fixture.messageSender(), never()).sendMessage(anyInt(), any());
  }

  @Test
  void targetNetworkIsAppliedAfterMcpIdentityResolution() throws Exception {
    Fixture fixture = fixture();

    var result = fixture.engine().handleMcpCommand(
        request("!whoami"), List.of("COMMAND"), "IRCNet");

    assertThat(result.getReplyMessage()).contains("network=IRCNet");
    verify(fixture.messageSender(), never()).sendMessage(anyInt(), any());
  }

  @Test
  void commandTokenCannotExecuteAnAdministrativeCommand() throws Exception {
    Fixture fixture = fixture();

    var result = fixture.engine().handleMcpCommand(request("!botinfo"), List.of("COMMAND"));

    assertThat(result.getReplyMessage()).contains("Permission denied for MCP command");
    verify(fixture.messageSender(), never()).sendMessage(anyInt(), any());
  }

  @Test
  void readTokenCannotExecuteCommands() throws Exception {
    Fixture fixture = fixture();

    assertThatThrownBy(() -> fixture.engine().handleMcpCommand(request("!ping"), List.of("READ")))
        .isInstanceOf(SecurityException.class)
        .hasMessageContaining("scope");
    verify(fixture.messageSender(), never()).sendMessage(anyInt(), any());
  }

  private Fixture fixture() throws Exception {
    ConfigService configService = mock(ConfigService.class);
    when(configService.getActiveProfile()).thenReturn("DEV");
    when(configService.readBotConfig()).thenReturn(TheBotConfig.builder()
        .botConfig(BotConfig.builder().botName("HokanDEV").build())
        .build());

    User agent = User.builder()
        .username("mcp-agent")
        .password("")
        .permissions(List.of(BotPermission.ALL))
        .build();
    agent.setId(7L);
    User unknown = User.builder().username("unknown").password("").permissions(List.of()).build();
    unknown.setId(-1L);
    UsersService usersService = mock(UsersService.class);
    doReturn(List.<DataNodeBase>of(agent, unknown)).when(usersService).findAll();
    when(usersService.getNotKnownUser()).thenReturn(unknown);

    AiCommandRegistryService aiCommands = mock(AiCommandRegistryService.class);
    when(aiCommands.resolve(anyString())).thenReturn(Optional.empty());
    when(aiCommands.resolveAny(anyString())).thenReturn(Optional.empty());
    RestMessageSendClient messageSender = mock(RestMessageSendClient.class);
    BotEngine engine = new BotEngine(
        new AccessService(usersService),
        mock(HokanServices.class),
        configService,
        mock(UrlResolutionService.class),
        messageSender,
        mock(PrivateChatAlertService.class),
        mock(ReplyOutputService.class),
        mock(CommandInvocationStatsService.class),
        aiCommands,
        mock(HermesAiCommandService.class),
        new ConfiguredChannelResolver(),
        mock(ConsoleOutputService.class),
        mock(ProcessingIndicatorService.class));
    return new Fixture(engine, messageSender);
  }

  private EngineRequest request(String command) {
    return EngineRequest.builder()
        .command(command)
        .network("BOT_MCP_CLIENT")
        .chatProtocol("mcp")
        .chatType("channel")
        .fromSender("mcp-agent")
        .fromSenderId("MCP:mcp-agent")
        .replyTo("mcp")
        .fromConnectionId(-1)
        .isPrivateChannel(true)
        .build();
  }

  private record Fixture(BotEngine engine, RestMessageSendClient messageSender) {
  }
}
