package org.freakz.engine.commands.handlers.topcount;

import org.freakz.common.model.engine.EngineRequest;
import org.freakz.engine.commands.BotEngine;
import org.freakz.engine.commands.CommandHandlerLoader;
import org.freakz.engine.dto.generated.GeneratedPageResponse;
import org.freakz.engine.services.HokanServices;
import org.freakz.engine.services.api.ServiceRequest;
import org.freakz.engine.services.api.ServiceRequestType;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LivestatsCmdTest {

  @Test
  void parameterlessPrivateChatReturnsTokenizedNetworkPage() throws Exception {
    BotEngine botEngine = mock(BotEngine.class);
    HokanServices services = mock(HokanServices.class);
    when(botEngine.getHokanServices()).thenReturn(services);
    GeneratedPageResponse generated = new GeneratedPageResponse(
        "https://bot-web.example/generated/page-1?token=secret-token", 0);
    generated.setStatus("OK");
    doReturn(generated).when(services).doServiceRequest(
        any(ServiceRequest.class), eq(ServiceRequestType.GenerateLiveCountsPage));

    LivestatsCmd command = new LivestatsCmd();
    command.setBotEngine(botEngine);
    command.abstractInitCommandOptions();
    EngineRequest request = EngineRequest.builder()
        .replyTo("Nick")
        .network("IRCNet")
        .isPrivateChannel(true)
        .build();

    CommandHandlerLoader loader = new CommandHandlerLoader("DEV", "HokanDEV");
    String reply = loader.executeCommand(command, request, command.getJsap().parse(""));

    assertThat(reply).contains("https://bot-web.example/generated/page-1?token=secret-token");
    ArgumentCaptor<ServiceRequest> requestCaptor = ArgumentCaptor.forClass(ServiceRequest.class);
    verify(services).doServiceRequest(
        requestCaptor.capture(), eq(ServiceRequestType.GenerateLiveCountsPage));
    assertThat(requestCaptor.getValue().getEngineRequest()).isSameAs(request);
  }
}
