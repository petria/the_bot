package org.freakz.common.spring.rest;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.freakz.common.model.media.MediaStorageChangedEvent;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestTemplate;

class RestBotWebSystemClientTest {

  @Test
  void asynchronousPublicationContainsFailures() throws Exception {
    CountDownLatch attempted = new CountDownLatch(1);
    RestBotWebSystemClient client = new RestBotWebSystemClient(
        new RestTemplate(), "http://bot-web:8091", "", "") {
      @Override
      public ResponseEntity<Void> publishMediaStorageChanged(MediaStorageChangedEvent event) {
        attempted.countDown();
        throw new IllegalStateException("bot-web unavailable");
      }
    };

    client.publishMediaStorageChangedAsync(new MediaStorageChangedEvent(
        "/runtime/media", "/runtime/url-metadata", false));

    assertThat(attempted.await(2, TimeUnit.SECONDS)).isTrue();
    client.close();
  }
}
