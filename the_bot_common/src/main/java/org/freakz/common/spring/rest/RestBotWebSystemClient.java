package org.freakz.common.spring.rest;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

import jakarta.annotation.PreDestroy;
import org.freakz.common.model.system.SystemStatusResponse;
import org.freakz.common.model.media.MediaStorageChangedEvent;
import org.freakz.common.model.mobile.MobileNotificationEvent;
import org.freakz.common.model.mobile.NotificationSignature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.json.JsonMapper;

@Component
public class RestBotWebSystemClient {

  private static final Logger log = LoggerFactory.getLogger(RestBotWebSystemClient.class);

  private final RestTemplate restTemplate;
  private final String baseUrl;
  private final String signingKey;
  private final JsonMapper mapper = JsonMapper.builder().findAndAddModules().build();
  private final ExecutorService mediaStorageEventExecutor = Executors.newSingleThreadExecutor(runnable -> {
    Thread thread = new Thread(runnable, "media-storage-change-publisher");
    thread.setDaemon(true);
    return thread;
  });

  public RestBotWebSystemClient(
      RestTemplate restTemplate,
      @Value("${the.bot.rest.bot-web-base-url:http://bot-web:8091}") String botWebBaseUrl,
      @Value("${the.bot.internal-api-token:}") String internalApiToken,
      @Value("${the.bot.notification.signing-key:${THE_BOT_NOTIFICATION_SIGNING_KEY:}}") String signingKey) {
    this.restTemplate = InternalRestTemplate.withToken(restTemplate, internalApiToken);
    this.baseUrl = trimTrailingSlash(botWebBaseUrl);
    this.signingKey = signingKey;
  }

  public ResponseEntity<SystemStatusResponse> getSystemStatus() {
    return restTemplate.exchange(
        baseUrl + "/internal/system/status",
        HttpMethod.GET,
        HttpEntity.EMPTY,
        SystemStatusResponse.class);
  }

  public ResponseEntity<Void> publishMobileNotification(MobileNotificationEvent event) {
    if (signingKey.isBlank()) {
      throw new IllegalStateException("Engine notification signing is not configured");
    }
    byte[] body = mapper.writeValueAsBytes(event);
    org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
    headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
    headers.set(NotificationSignature.HEADER, NotificationSignature.sign(signingKey, body));
    return restTemplate.exchange(
        baseUrl + "/internal/mobile/notifications",
        HttpMethod.POST,
        new HttpEntity<>(body, headers),
        Void.class);
  }

  public ResponseEntity<Void> publishMediaStorageChanged(MediaStorageChangedEvent event) {
    return restTemplate.exchange(
        baseUrl + "/internal/media/events",
        HttpMethod.POST,
        new HttpEntity<>(event),
        Void.class);
  }

  public void publishMediaStorageChangedAsync(MediaStorageChangedEvent event) {
    try {
      mediaStorageEventExecutor.execute(() -> {
        try {
          publishMediaStorageChanged(event);
        } catch (RuntimeException e) {
          log.debug("Unable to publish media storage change: {}", e.getMessage());
        }
      });
    } catch (RejectedExecutionException e) {
      log.debug("Media storage change publisher is stopped");
    }
  }

  @PreDestroy
  public void close() {
    mediaStorageEventExecutor.shutdownNow();
  }

  private String trimTrailingSlash(String value) {
    return value == null ? "" : value.replaceFirst("/+$", "");
  }
}
