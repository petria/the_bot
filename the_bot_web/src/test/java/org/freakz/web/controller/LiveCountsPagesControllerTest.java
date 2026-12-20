package org.freakz.web.controller;

import org.freakz.common.config.TheBotProperties;
import org.freakz.common.generated.GeneratedPageCreated;
import org.freakz.common.generated.GeneratedPageStore;
import org.freakz.common.model.stats.LiveCountsSnapshot;
import org.freakz.common.spring.rest.RestEngineClient;
import org.freakz.web.config.TheBotWebProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class LiveCountsPagesControllerTest {

  @TempDir
  Path tempDir;

  @Test
  void validatesTokenAndForwardsStoredScope() throws Exception {
    JsonMapper mapper = JsonMapper.builder().findAndAddModules().build();
    GeneratedPageCreated created = createPage(mapper, "LiveCountsPage");
    RestEngineClient engineClient = mock(RestEngineClient.class);
    LiveCountsSnapshot snapshot = snapshot();
    when(engineClient.getLiveCounts("ircnet", "GLUGGA_COUNT"))
        .thenReturn(ResponseEntity.ok(snapshot));
    LiveCountsPagesController controller = controller(mapper, engineClient);

    LiveCountsSnapshot response = controller.getLiveCounts(created.id(), created.token(), "GLUGGA_COUNT");

    assertThat(response).isEqualTo(snapshot);
    verify(engineClient).getLiveCounts("ircnet", "GLUGGA_COUNT");
  }

  @Test
  void forwardsSelectedCounterWithoutChangingStoredNetwork() throws Exception {
    JsonMapper mapper = JsonMapper.builder().findAndAddModules().build();
    GeneratedPageCreated created = createPage(mapper, "LiveCountsPage");
    RestEngineClient engineClient = mock(RestEngineClient.class);
    LiveCountsSnapshot selected = snapshot();
    when(engineClient.getLiveCounts("ircnet", "KORINA_COUNT"))
        .thenReturn(ResponseEntity.ok(selected));
    LiveCountsPagesController controller = controller(mapper, engineClient);

    LiveCountsSnapshot response = controller.getLiveCounts(
        created.id(), created.token(), "KORINA_COUNT");

    assertThat(response).isEqualTo(selected);
    verify(engineClient).getLiveCounts("ircnet", "KORINA_COUNT");
  }

  @Test
  void rejectsWrongTokenBeforeCallingEngine() throws Exception {
    JsonMapper mapper = JsonMapper.builder().findAndAddModules().build();
    GeneratedPageCreated created = createPage(mapper, "LiveCountsPage");
    RestEngineClient engineClient = mock(RestEngineClient.class);
    LiveCountsPagesController controller = controller(mapper, engineClient);

        assertThatThrownBy(() -> controller.getLiveCounts(created.id(), "wrong-token", "GLUGGA_COUNT"))
        .isInstanceOf(ResponseStatusException.class)
        .hasMessageContaining("404");
    verifyNoInteractions(engineClient);
  }

  @Test
  void rejectsOtherGeneratedPageTypes() throws Exception {
    JsonMapper mapper = JsonMapper.builder().findAndAddModules().build();
    GeneratedPageCreated created = createPage(mapper, "GluggaCountsPage");
    RestEngineClient engineClient = mock(RestEngineClient.class);
    LiveCountsPagesController controller = controller(mapper, engineClient);

        assertThatThrownBy(() -> controller.getLiveCounts(created.id(), created.token(), "GLUGGA_COUNT"))
        .isInstanceOf(ResponseStatusException.class)
        .hasMessageContaining("404");
    verifyNoInteractions(engineClient);
  }

  private GeneratedPageCreated createPage(JsonMapper mapper, String componentType) throws Exception {
    return new GeneratedPageStore(tempDir, mapper).create(
        componentType,
        "Live counts",
        Map.of(
            "network", "ircnet",
            "counterKey", "GLUGGA_COUNT"),
        Duration.ofDays(7));
  }

  private LiveCountsPagesController controller(JsonMapper mapper, RestEngineClient engineClient) {
    TheBotProperties properties = new TheBotProperties();
    properties.setDataDir(tempDir.toString());
    TheBotWebProperties webProperties = new TheBotWebProperties();
    webProperties.setUsersFile(tempDir.resolve("users.json").toString());
    return new LiveCountsPagesController(
        properties, webProperties, mapper, engineClient, mock(HttpClient.class));
  }

  private LiveCountsSnapshot snapshot() {
    return new LiveCountsSnapshot(
        "ircnet", "GLUGGA_COUNT", "*glugga*", 3, 1,
        List.of(new LiveCountsSnapshot.LiveCountRow(1, "NickA", 3)),
        Instant.parse("2026-12-20T10:00:00Z"));
  }
}
