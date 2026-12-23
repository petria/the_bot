package org.freakz.common.net;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mockStatic;

class PublicHttpFetcherMetadataTest {

  private HttpServer server;
  private InetAddress loopback;

  @BeforeEach
  void startServer() throws IOException {
    loopback = InetAddress.getByName("127.0.0.1");
    server = HttpServer.create(new InetSocketAddress(loopback, 0), 0);
    server.start();
  }

  @AfterEach
  void stopServer() {
    server.stop(0);
  }

  @Test
  void metadataFetchReadsHeadFromOversizedKnownLengthResponse() throws Exception {
    byte[] body = html("Large title");
    respond("/large", body, false);
    URI uri = uri("/large");

    try (var policy = mockStatic(PublicUrlPolicy.class)) {
      policy.when(() -> PublicUrlPolicy.resolve(uri)).thenReturn(new InetAddress[]{loopback});
      var result = PublicHttpFetcher.getMetadata(uri, Map.of(), 1000, 1000, 64, 2);

      assertThat(result.body()).hasSizeLessThanOrEqualTo(64);
      assertThat(new String(result.body(), StandardCharsets.UTF_8)).contains("<title>Large title</title>");
    }
  }

  @Test
  void metadataFetchReadsHeadFromOversizedChunkedResponse() throws Exception {
    byte[] body = html("Chunked title");
    respond("/chunked", body, true);
    URI uri = uri("/chunked");

    try (var policy = mockStatic(PublicUrlPolicy.class)) {
      policy.when(() -> PublicUrlPolicy.resolve(uri)).thenReturn(new InetAddress[]{loopback});
      var result = PublicHttpFetcher.getMetadata(uri, Map.of(), 1000, 1000, 64, 2);

      assertThat(result.body()).hasSizeLessThanOrEqualTo(64);
      assertThat(new String(result.body(), StandardCharsets.UTF_8)).contains("<title>Chunked title</title>");
    }
  }

  @Test
  void metadataFetchAcceptsBodyAtLimit() throws Exception {
    byte[] body = Arrays.copyOf(
        ("<title>Exact</title>" + "x".repeat(64)).getBytes(StandardCharsets.UTF_8), 64);
    respond("/exact", body, false);
    URI uri = uri("/exact");

    try (var policy = mockStatic(PublicUrlPolicy.class)) {
      policy.when(() -> PublicUrlPolicy.resolve(uri)).thenReturn(new InetAddress[]{loopback});
      var result = PublicHttpFetcher.getMetadata(uri, Map.of(), 1000, 1000, 64, 2);

      assertThat(result.body()).hasSize(64);
    }
  }

  @Test
  void fullFetchStillRejectsOversizedResponse() throws Exception {
    respond("/large", html("Large title"), false);
    URI uri = uri("/large");

    try (var policy = mockStatic(PublicUrlPolicy.class)) {
      policy.when(() -> PublicUrlPolicy.resolve(uri)).thenReturn(new InetAddress[]{loopback});
      assertThatThrownBy(() -> PublicHttpFetcher.get(uri, Map.of(), 1000, 1000, 64, 2))
          .isInstanceOf(IOException.class)
          .hasMessageContaining("size limit");
    }
  }

  private byte[] html(String title) {
    return ("<html><head><title>" + title + "</title></head><body>"
        + "x".repeat(4096) + "</body></html>").getBytes(StandardCharsets.UTF_8);
  }

  private URI uri(String path) {
    return URI.create("http://fixture-origin.test:" + server.getAddress().getPort() + path);
  }

  private void respond(String path, byte[] body, boolean chunked) {
    server.createContext(path, exchange -> {
      exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
      exchange.sendResponseHeaders(200, chunked ? 0 : body.length);
      exchange.getResponseBody().write(body);
      exchange.close();
    });
  }
}
