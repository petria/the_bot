package org.freakz.engine.services.urls.client;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class ImdbMetadataClientTest {

  @Test
  void retrievesNormalizedMetadataWithBearerToken() throws Exception {
    InetAddress loopback = InetAddress.getByName("127.0.0.1");
    HttpServer server = HttpServer.create(new InetSocketAddress(loopback, 0), 0);
    AtomicReference<String> authorization = new AtomicReference<>();
    server.createContext("/api/titles/tt0903747", exchange -> {
      authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
      byte[] body = ("{\"title\":\"The Matrix\",\"description\":\"A description\","
          + "\"author\":\"An author\",\"ignored\":\"value\"}").getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set("Content-Type", "application/json");
      exchange.sendResponseHeaders(200, body.length);
      exchange.getResponseBody().write(body);
      exchange.close();
    });
    server.start();
    try {
      ImdbMetadataClient client = new ImdbMetadataClient(RestClient.builder().build(), "test-key");
      URI uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort()
          + "/api/titles/tt0903747");

      ImdbMetadataResponse response = client.getMetadata(uri);

      assertThat(response).isEqualTo(
          new ImdbMetadataResponse("The Matrix", "A description", "An author"));
      assertThat(authorization.get()).isEqualTo("Bearer test-key");
    } finally {
      server.stop(0);
    }
  }
}
