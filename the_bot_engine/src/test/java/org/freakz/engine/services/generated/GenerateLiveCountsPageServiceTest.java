package org.freakz.engine.services.generated;

import com.martiansoftware.jsap.JSAPResult;
import org.freakz.common.config.TheBotProperties;
import org.freakz.common.enums.TopCountsEnum;
import org.freakz.common.generated.GeneratedPageStore;
import org.freakz.common.model.engine.EngineRequest;
import org.freakz.common.model.stats.LiveCountsSnapshot;
import org.freakz.engine.config.ConfigService;
import org.freakz.engine.dto.generated.GeneratedPageResponse;
import org.freakz.engine.services.api.ServiceRequest;
import org.freakz.engine.services.topcounter.LiveCountEventService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.ApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.freakz.engine.commands.util.StaticArgumentStrings.ARG_TOP_KEY;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GenerateLiveCountsPageServiceTest {

  @TempDir
  Path tempDir;

  @Test
  void generatesSecretNetworkLinkForParameterlessPrivateChat() throws Exception {
    JsonMapper mapper = JsonMapper.builder().findAndAddModules().build();
    ApplicationContext context = mock(ApplicationContext.class);
    LiveCountEventService eventService = mock(LiveCountEventService.class);
    ConfigService configService = mock(ConfigService.class);
    TheBotProperties properties = new TheBotProperties();
    properties.setWebPublicBaseUrl("http://fallback");
    LiveCountsSnapshot snapshot = new LiveCountsSnapshot(
        "ircnet", "GLUGGA_COUNT", "*glugga*", 12, 1,
        List.of(new LiveCountsSnapshot.LiveCountRow(1, "NickA", 12)),
        Instant.parse("2026-12-20T10:00:00Z"));

    when(context.getBean(LiveCountEventService.class)).thenReturn(eventService);
    when(context.getBean(TheBotProperties.class)).thenReturn(properties);
    when(context.getBean(ConfigService.class)).thenReturn(configService);
    when(context.getBean(JsonMapper.class)).thenReturn(mapper);
    when(eventService.getSnapshot("ircnet", TopCountsEnum.GLUGGA_COUNT))
        .thenReturn(snapshot);
    when(configService.getRuntimeDataFileName("")).thenReturn(tempDir.toString() + "/");
    when(configService.getConfigValue(
        eq("the.bot.webPublicBaseUrl"),
        eq("THE_BOT_WEB_PUBLIC_BASE_URL"),
        eq("http://fallback"))).thenReturn("http://bot-web.local:8091");

    JSAPResult results = mock(JSAPResult.class);
    when(results.getString(ARG_TOP_KEY)).thenReturn(null);
    EngineRequest engineRequest = EngineRequest.builder()
        .replyTo("Nick")
        .network("IRCNet")
        .isPrivateChannel(true)
        .build();
    ServiceRequest request = ServiceRequest.builder()
        .applicationContext(context)
        .engineRequest(engineRequest)
        .results(results)
        .build();

    GeneratedPageResponse response =
        new GenerateLiveCountsPageService().handleServiceRequest(request);

    assertThat(response.getStatus()).isEqualTo("OK");
    assertThat(response.getRowCount()).isEqualTo(1);
    assertThat(response.getUrl()).startsWith("http://bot-web.local:8091/generated/");

    URI uri = URI.create(response.getUrl());
    String id = uri.getPath().substring(uri.getPath().lastIndexOf('/') + 1);
    String token = uri.getQuery().substring("token=".length());
    Map<String, Object> props = new GeneratedPageStore(tempDir, mapper)
        .readPublic(id, token)
        .orElseThrow()
        .getProps();
    assertThat(props.get("network")).isEqualTo("ircnet");
    assertThat(props.get("counterKey")).isEqualTo("GLUGGA_COUNT");
    assertThat(props).doesNotContainKey("channel");
    assertThat(props.get("rowCount")).isEqualTo(1);
    assertThat(((Number) props.get("totalCount")).longValue()).isEqualTo(12L);
    assertThat((List<?>) props.get("counters")).hasSize(TopCountsEnum.values().length);
  }
}
