package org.freakz.engine.services.generated;

import org.freakz.common.config.TheBotProperties;
import org.freakz.common.enums.TopCountsEnum;
import org.freakz.common.generated.GeneratedPageCreated;
import org.freakz.common.generated.GeneratedPageStore;
import org.freakz.common.model.engine.EngineRequest;
import org.freakz.common.model.stats.LiveCountsSnapshot;
import org.freakz.engine.config.ConfigService;
import org.freakz.engine.dto.generated.GeneratedPageResponse;
import org.freakz.engine.services.api.AbstractService;
import org.freakz.engine.services.api.ServiceMessageHandler;
import org.freakz.engine.services.api.ServiceRequest;
import org.freakz.engine.services.api.ServiceRequestType;
import org.freakz.engine.services.topcounter.LiveCountEventService;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.freakz.engine.commands.util.StaticArgumentStrings.ARG_TOP_KEY;

@ServiceMessageHandler(ServiceRequestType = ServiceRequestType.GenerateLiveCountsPage)
public class GenerateLiveCountsPageService extends AbstractService {

  private static final Duration PAGE_TTL = Duration.ofDays(7);
  private static final String COMPONENT_TYPE = "LiveCountsPage";

  @Override
  public void initializeService(ConfigService configService) {
  }

  @Override
  public <T extends org.freakz.engine.services.api.ServiceResponse> GeneratedPageResponse handleServiceRequest(
      ServiceRequest request) {
    String requestedCounter = request.getResults().getString(ARG_TOP_KEY);
    TopCountsEnum counter =
        requestedCounter == null || requestedCounter.isBlank()
            ? TopCountsEnum.values()[0]
            : TopCountsEnum.getByKeyOrPrettyName(requestedCounter);
    if (counter == null) {
      return error("Unknown counter");
    }

    try {
      String network = resolveNetwork(request);
      if (network.isBlank()) {
        return error("Network is required");
      }

      LiveCountEventService eventService =
          request.getApplicationContext().getBean(LiveCountEventService.class);
      LiveCountsSnapshot snapshot = eventService.getSnapshot(network, counter);
      Map<String, Object> props = new LinkedHashMap<>();
      props.put("network", snapshot.network());
      props.put("counterKey", snapshot.counterKey());
      props.put("counterName", snapshot.counterName());
      props.put("counters", counterOptions());
      props.put("generatedAt", Instant.now().toString());
      props.put("rowCount", snapshot.nickCount());
      props.put("totalCount", snapshot.totalCount());

      TheBotProperties properties =
          request.getApplicationContext().getBean(TheBotProperties.class);
      ConfigService configService = request.getApplicationContext().getBean(ConfigService.class);
      JsonMapper jsonMapper = request.getApplicationContext().getBean(JsonMapper.class);
      GeneratedPageStore store =
          new GeneratedPageStore(Path.of(configService.getRuntimeDataFileName("")), jsonMapper);
      GeneratedPageCreated created =
          store.create(
              COMPONENT_TYPE,
              String.format("Live counts for %s", snapshot.network()),
              props,
              PAGE_TTL);
      String publicBaseUrl =
          configService.getConfigValue(
              "the.bot.webPublicBaseUrl",
              "THE_BOT_WEB_PUBLIC_BASE_URL",
              properties.getWebPublicBaseUrl());
      String url = GeneratedPageServiceSupport.buildUrl(publicBaseUrl, created.id(), created.token());
      GeneratedPageResponse response = new GeneratedPageResponse(url, snapshot.nickCount());
      response.setStatus("OK");
      return response;
    } catch (Exception e) {
      return error(e.getMessage());
    }
  }

  private String resolveNetwork(ServiceRequest request) {
    EngineRequest engineRequest = request.getEngineRequest();
    String network = engineRequest.getNetwork();
    return GeneratedPageServiceSupport.normalize(network);
  }

  private List<Map<String, String>> counterOptions() {
    List<Map<String, String>> options = new ArrayList<>();
    for (TopCountsEnum counter : TopCountsEnum.values()) {
      Map<String, String> option = new LinkedHashMap<>();
      option.put("key", counter.getKeyName());
      option.put("name", counter.getName());
      option.put("prettyName", counter.getPrettyName());
      options.add(option);
    }
    return options;
  }

  private GeneratedPageResponse error(String message) {
    GeneratedPageResponse response = new GeneratedPageResponse();
    response.setStatus("NOK: " + (message == null || message.isBlank() ? "Could not generate page" : message));
    return response;
  }
}
