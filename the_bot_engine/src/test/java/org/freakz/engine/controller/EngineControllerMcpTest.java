package org.freakz.engine.controller;

import org.freakz.common.model.engine.EngineRequest;
import org.freakz.common.model.engine.mcp.McpToolRequest;
import org.freakz.common.model.users.User;
import org.freakz.engine.commands.BotEngine;
import org.freakz.engine.commands.CommandCatalogService;
import org.freakz.engine.commands.ai.AiCommandRegistryService;
import org.freakz.engine.config.ConfigService;
import org.freakz.engine.data.service.UsersService;
import org.freakz.engine.services.ai.commands.AiCommandToolRegistry;
import org.freakz.engine.services.ai.hermes.HermesFallbackManagerService;
import org.freakz.engine.services.ai.hermes.HermesSettingsService;
import org.freakz.engine.services.connections.ConnectionManagerService;
import org.freakz.engine.services.console.ConsoleOutputService;
import org.freakz.engine.services.howto.HowtoIndexService;
import org.freakz.engine.services.irc.IrcOperatorManagementService;
import org.freakz.engine.services.irc.IrcTopicManagementService;
import org.freakz.engine.services.livechannel.LiveChannelEventService;
import org.freakz.engine.services.media.MediaStorageSettingsService;
import org.freakz.engine.services.notifications.PrivateChatAlertService;
import org.freakz.engine.services.notifications.UserNotifyRuleService;
import org.freakz.engine.services.notifications.WebLoginSecurityAlertService;
import org.freakz.engine.services.topcounter.LiveCountEventService;
import org.freakz.engine.services.topcounter.TopCountService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EngineControllerMcpTest {

  @Test
  void invokesAiToolWithTheScopedMcpIdentity() {
    BotEngine botEngine = mock(BotEngine.class);
    AiCommandToolRegistry registry = mock(AiCommandToolRegistry.class);
    User scopedUser = User.builder().username("mcp-agent").password("").build();
    scopedUser.setId(7L);
    AtomicReference<String> identityNetwork = new AtomicReference<>();
    when(botEngine.resolveMcpUser(any(), eq(List.of("READ")), eq(false))).thenAnswer(invocation -> {
      identityNetwork.set(invocation.getArgument(0, EngineRequest.class).getNetwork());
      return scopedUser;
    });
    when(registry.execute(eq("weather.current"), any(), any())).thenReturn("{\"ok\":true}");
    EngineController controller = controller(botEngine, registry);
    McpToolRequest request = new McpToolRequest(
        "mcp-agent", "weather.current", Map.of("locations", List.of("Turku")),
        "IRCNet", "#channel", -1, List.of("READ"));

    ResponseEntity<String> response = controller.handleMcpTool(request);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(response.getBody()).isEqualTo("{\"ok\":true}");
    ArgumentCaptor<EngineRequest> engineRequest = ArgumentCaptor.forClass(EngineRequest.class);
    verify(registry).execute(eq("weather.current"), any(), engineRequest.capture());
    assertThat(engineRequest.getValue().getNetwork()).isEqualTo("IRCNet");
    assertThat(engineRequest.getValue().getUser()).isSameAs(scopedUser);
    verify(botEngine).resolveMcpUser(any(), eq(List.of("READ")), eq(false));
    assertThat(identityNetwork.get()).isEqualTo("BOT_MCP_CLIENT");
  }

  @Test
  void mapsSecurityFailuresToForbidden() {
    EngineController controller = controller(mock(BotEngine.class), mock(AiCommandToolRegistry.class));

    ResponseEntity<EngineController.ErrorResponse> response = controller.forbidden(
        new SecurityException("denied"));

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(response.getBody().message()).isEqualTo("denied");
  }

  private EngineController controller(BotEngine botEngine, AiCommandToolRegistry registry) {
    return new EngineController(
        botEngine,
        mock(TopCountService.class),
        mock(UsersService.class),
        mock(ConnectionManagerService.class),
        mock(ConfigService.class),
        mock(WebLoginSecurityAlertService.class),
        mock(CommandCatalogService.class),
        mock(HermesSettingsService.class),
        mock(HermesFallbackManagerService.class),
        mock(AiCommandRegistryService.class),
        registry,
        mock(UserNotifyRuleService.class),
        mock(HowtoIndexService.class),
        mock(ConsoleOutputService.class),
        mock(LiveChannelEventService.class),
        mock(PrivateChatAlertService.class),
        mock(MediaStorageSettingsService.class),
        mock(IrcOperatorManagementService.class),
        mock(IrcTopicManagementService.class),
        mock(LiveCountEventService.class),
        JsonMapper.builder().build());
  }
}
