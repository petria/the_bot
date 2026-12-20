package org.freakz.engine.services.topcounter;

import org.freakz.common.enums.TopCountsEnum;
import org.freakz.common.model.engine.EngineRequest;
import org.freakz.engine.commands.BotEngine;
import org.freakz.engine.data.service.DataValuesService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TopCountServiceTest {

  @Test
  void publishesAfterSuccessfulCounterIncrement() throws Exception {
    BotEngine botEngine = mock(BotEngine.class);
    DataValuesService dataValuesService = mock(DataValuesService.class);
    LiveCountEventService eventService = mock(LiveCountEventService.class);
    when(dataValuesService.getValue(anyString(), anyString(), anyString(), anyString())).thenReturn(null);
    when(dataValuesService.getDataValuesAsc(anyString(), anyString(), anyString())).thenReturn(List.of());
    TopCountService service = new TopCountService(botEngine, dataValuesService, eventService);

    service.calculateTopCounters(request("*glugga*"));

    verify(dataValuesService).setValue(
        eq("Nick"), eq("#TestChan"), eq("IRCNet"),
        org.mockito.ArgumentMatchers.argThat(key -> key.startsWith("GLUGGA_COUNT_")), eq("1"));
    verify(eventService).publish("#TestChan", "IRCNet", TopCountsEnum.GLUGGA_COUNT);
  }

  @Test
  void doesNotPublishForMessageWithoutCounterMatch() throws Exception {
    BotEngine botEngine = mock(BotEngine.class);
    DataValuesService dataValuesService = mock(DataValuesService.class);
    LiveCountEventService eventService = mock(LiveCountEventService.class);
    TopCountService service = new TopCountService(botEngine, dataValuesService, eventService);

    service.calculateTopCounters(request("!ping"));

    verifyNoInteractions(eventService);
    verify(dataValuesService, never()).setValue(
        anyString(), anyString(), anyString(), anyString(), anyString());
  }

  private EngineRequest request(String command) {
    return EngineRequest.builder()
        .timestamp(100L)
        .command(command)
        .replyTo("#TestChan")
        .isPrivateChannel(false)
        .fromSender("Nick")
        .fromSenderId("Nick!user@host")
        .network("IRCNet")
        .chatProtocol("irc")
        .chatType("channel")
        .chatId("irc/ircnet/channel/#TestChan")
        .build();
  }
}
