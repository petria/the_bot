package org.freakz.engine.services.ai.commands;

import com.sun.net.httpserver.HttpServer;
import org.freakz.engine.services.urls.UrlSecurityValidator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.Arrays;
import java.util.zip.CRC32;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ImageAnalysisToolServiceTest {

  private HttpServer server;

  @AfterEach
  void stopServer() {
    if (server != null) {
      server.stop(0);
    }
  }

  @Test
  void rejectsChunkedResponseAsSoonAsItExceedsFiveMegabytes() throws Exception {
    byte[] body = new byte[5 * 1024 * 1024 + 1];
    Arrays.fill(body, (byte) 1);
    String url = startServer(body, true);
    ImageAnalysisToolService service = service();

    assertThatThrownBy(() -> service.loadImage(url))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("5 MB");
  }

  @Test
  void rejectsExcessiveDimensionsFromTheImageHeaderBeforeDecoding() throws Exception {
    byte[] png = png(2, 2);
    setPngDimensions(png, 10_000, 5_000);
    String url = startServer(png, false);
    ImageAnalysisToolService service = service();

    assertThatThrownBy(() -> service.loadImage(url))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("supported image");
  }

  @Test
  void acceptsValidImageWithinBothLimits() throws Exception {
    String url = startServer(png(2, 2), false);
    ImageAnalysisToolService service = service();

    ImageAnalysisToolService.ImageData image = service.loadImage(url);

    assertThat(image.mediaType()).isEqualTo("image/png");
    assertThat(image.dataUrl()).startsWith("data:image/png;base64,");
  }

  private ImageAnalysisToolService service() {
    UrlSecurityValidator validator = mock(UrlSecurityValidator.class);
    when(validator.isAllowed(any())).thenReturn(true);
    return new ImageAnalysisToolService(
        validator, JsonMapper.builder().build(), Duration.ofMinutes(1));
  }

  private String startServer(byte[] body, boolean chunked) throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/image", exchange -> {
      exchange.getResponseHeaders().set("Content-Type", "image/png");
      exchange.sendResponseHeaders(200, chunked ? 0 : body.length);
      try (OutputStream output = exchange.getResponseBody()) {
        output.write(body);
      } finally {
        exchange.close();
      }
    });
    server.start();
    return "http://127.0.0.1:" + server.getAddress().getPort() + "/image";
  }

  private byte[] png(int width, int height) throws IOException {
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    ImageIO.write(image, "png", output);
    return output.toByteArray();
  }

  private void setPngDimensions(byte[] png, int width, int height) {
    ByteBuffer buffer = ByteBuffer.wrap(png);
    buffer.putInt(16, width);
    buffer.putInt(20, height);
    CRC32 crc = new CRC32();
    crc.update(png, 12, 17);
    buffer.putInt(29, (int) crc.getValue());
  }
}
