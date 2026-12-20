package org.freakz.web.controller;

import org.freakz.common.config.TheBotProperties;
import org.freakz.common.enums.TopCountsEnum;
import org.freakz.common.generated.GeneratedPageRecord;
import org.freakz.common.generated.GeneratedPageStore;
import org.freakz.common.model.stats.LiveCountsSnapshot;
import org.freakz.common.spring.rest.RestEngineClient;
import org.freakz.web.config.TheBotWebProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@RestController
@RequestMapping("/api/web/generated-pages")
public class LiveCountsPagesController {

  private static final String COMPONENT_TYPE = "LiveCountsPage";
  private static final ExecutorService liveCountStreamExecutor =
      Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "live-count-web-stream");
        thread.setDaemon(true);
        return thread;
      });

  private final TheBotProperties properties;
  private final TheBotWebProperties webProperties;
  private final JsonMapper jsonMapper;
  private final RestEngineClient engineClient;
  private final HttpClient streamingHttpClient;

  @Autowired
  public LiveCountsPagesController(
      TheBotProperties properties,
      TheBotWebProperties webProperties,
      JsonMapper jsonMapper,
      RestEngineClient engineClient) {
    this(
        properties,
        webProperties,
        jsonMapper,
        engineClient,
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
  }

  LiveCountsPagesController(
      TheBotProperties properties,
      TheBotWebProperties webProperties,
      JsonMapper jsonMapper,
      RestEngineClient engineClient,
      HttpClient streamingHttpClient) {
    this.properties = properties;
    this.webProperties = webProperties;
    this.jsonMapper = jsonMapper;
    this.engineClient = engineClient;
    this.streamingHttpClient = streamingHttpClient;
  }

  @GetMapping("/{id}/live-counts")
  public LiveCountsSnapshot getLiveCounts(
      @PathVariable String id,
      @RequestParam String token,
      @RequestParam(required = false) String counterKey) {
    LiveCountPage page = liveCountPage(id, token);
    TopCountsEnum counter = selectedCounter(page, counterKey);
    try {
      ResponseEntity<LiveCountsSnapshot> response =
          engineClient.getLiveCounts(page.network(), counter.getKeyName());
      if (response == null
          || !response.getStatusCode().is2xxSuccessful()
          || response.getBody() == null) {
        throw new ResponseStatusException(
            HttpStatus.BAD_GATEWAY, "bot-engine did not return live counts");
      }
      return response.getBody();
    } catch (RestClientResponseException e) {
      throw new ResponseStatusException(
          HttpStatus.BAD_GATEWAY, "bot-engine rejected the live counts request", e);
    } catch (RestClientException e) {
      throw new ResponseStatusException(
          HttpStatus.BAD_GATEWAY, "Could not load live counts from bot-engine", e);
    }
  }

  @GetMapping(value = "/{id}/live-counts/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  public ResponseEntity<SseEmitter> stream(
      @PathVariable String id,
      @RequestParam String token,
      @RequestParam(required = false) String counterKey) {
    LiveCountPage page = liveCountPage(id, token);
    TopCountsEnum counter = selectedCounter(page, counterKey);
    URI uri = engineClient.liveCountStreamUri(page.network(), counter.getKeyName());
    SseEmitter emitter = new SseEmitter(0L);
    try {
      emitter.send(SseEmitter.event().comment("connected"));
    } catch (IOException e) {
      emitter.completeWithError(e);
      return streamResponse(emitter);
    }
    liveCountStreamExecutor.execute(() -> bridgeEngineStream(uri, emitter));
    return streamResponse(emitter);
  }

  private LiveCountPage liveCountPage(String id, String token) {
    try {
      GeneratedPageRecord record =
          new GeneratedPageStore(resolveDataDir(), jsonMapper)
              .readPublic(id, token)
              .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
      if (!COMPONENT_TYPE.equals(record.getComponentType())) {
        throw new ResponseStatusException(HttpStatus.NOT_FOUND);
      }
      Map<String, Object> props = record.getProps();
      String network = stringProperty(props, "network");
      String counterKey = stringProperty(props, "counterKey");
      TopCountsEnum counter = TopCountsEnum.getByKeyOrPrettyName(counterKey);
      if (network == null || network.isBlank()
          || counter == null) {
        throw new ResponseStatusException(HttpStatus.NOT_FOUND);
      }
      return new LiveCountPage(network, counter);
    } catch (ResponseStatusException e) {
      throw e;
    } catch (Exception e) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
  }

  private Path resolveDataDir() {
    Path usersFile = Path.of(webProperties.getUsersFile());
    Path parent = usersFile.getParent();
    if (parent != null) {
      return parent;
    }
    return Path.of(properties.getDataDir());
  }

  private String stringProperty(Map<String, Object> props, String key) {
    if (props == null || props.get(key) == null) {
      return null;
    }
    return props.get(key) instanceof String value ? value : null;
  }

  private TopCountsEnum selectedCounter(LiveCountPage page, String counterKey) {
    if (counterKey == null || counterKey.isBlank()) {
      return page.counter();
    }
    TopCountsEnum counter = TopCountsEnum.getByKeyOrPrettyName(counterKey);
    if (counter == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown live count counter");
    }
    return counter;
  }

  private void bridgeEngineStream(URI uri, SseEmitter emitter) {
    try {
      HttpRequest request =
          engineClient.internalRequest(HttpRequest.newBuilder(uri))
              .header(HttpHeaders.ACCEPT, MediaType.TEXT_EVENT_STREAM_VALUE)
              .timeout(Duration.ofHours(1))
              .GET()
              .build();
      HttpResponse<InputStream> response =
          streamingHttpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
      if (response.statusCode() < 200 || response.statusCode() >= 300) {
        emitter.send(SseEmitter.event().name("error").data("bot-engine live count stream failed"));
        emitter.complete();
        return;
      }
      try (InputStream inputStream = response.body()) {
        forwardSse(inputStream, emitter);
      }
    } catch (IOException | IllegalStateException e) {
      emitter.completeWithError(e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      emitter.completeWithError(e);
    }
  }

  private ResponseEntity<SseEmitter> streamResponse(SseEmitter emitter) {
    return ResponseEntity.ok()
        .header(HttpHeaders.CACHE_CONTROL, "no-cache")
        .header("X-Accel-Buffering", "no")
        .contentType(MediaType.TEXT_EVENT_STREAM)
        .body(emitter);
  }

  private static void forwardSse(InputStream inputStream, SseEmitter emitter) throws IOException {
    try (BufferedReader reader =
        new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
      String id = null;
      String eventName = null;
      StringBuilder data = new StringBuilder();
      String line;
      while ((line = reader.readLine()) != null) {
        if (line.isEmpty()) {
          sendBufferedEvent(emitter, id, eventName, data);
          id = null;
          eventName = null;
          data.setLength(0);
          continue;
        }
        if (line.startsWith(":")) {
          emitter.send(SseEmitter.event().comment(line.substring(1)));
          continue;
        }
        if (line.startsWith("id:")) {
          id = line.substring(3).trim();
          continue;
        }
        if (line.startsWith("event:")) {
          eventName = line.substring(6).trim();
          continue;
        }
        if (line.startsWith("data:")) {
          if (!data.isEmpty()) {
            data.append('\n');
          }
          data.append(line.substring(5).stripLeading());
        }
      }
      sendBufferedEvent(emitter, id, eventName, data);
    }
  }

  private static void sendBufferedEvent(
      SseEmitter emitter, String id, String eventName, StringBuilder data) throws IOException {
    if (data.isEmpty()) {
      return;
    }
    SseEmitter.SseEventBuilder event = SseEmitter.event().data(data.toString());
    if (id != null && !id.isBlank()) {
      event.id(id);
    }
    if (eventName != null && !eventName.isBlank()) {
      event.name(eventName);
    }
    emitter.send(event);
  }

  private record LiveCountPage(String network, TopCountsEnum counter) {
  }
}
