package org.freakz.hermesmanager.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import org.freakz.common.model.engine.system.HermesBackendConfigResponse;
import org.freakz.common.model.engine.system.HermesBackendConfigUpdateRequest;
import org.freakz.common.model.engine.system.HermesBackendUpdate;
import org.freakz.common.model.engine.system.HermesFallbackModel;
import org.freakz.common.model.engine.system.HermesFallbackModelsResponse;
import org.freakz.common.model.engine.system.HermesModelDiscoveryRequest;
import org.freakz.common.model.engine.system.HermesRouteUpdate;
import org.freakz.hermesmanager.config.HermesManagerProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestTemplate;
import tools.jackson.core.type.TypeReference;

class HermesFallbackServiceTest {

  @TempDir
  Path tempDir;

  @Test
  void customEngineBackendPersistsAndGeneratesCompatibleProfiles() throws Exception {
    createProfiles("chat", "ai-command");
    RestTemplate template = healthyRestTemplate();
    LocalLlmClient client = localClient();
    HermesGatewayService gateway = mock(HermesGatewayService.class);
    HermesFallbackService service = service(template, gateway, client, propertiesWithKey());
    service.run(new DefaultApplicationArguments());
    HermesBackendUpdate backend = new HermesBackendUpdate(
        "local-0", "custom engine", "custom-engine", "http://llama.local:8081/v1", "swift-model",
        "chat-completions", 120, 65536, "secret-key", false, true);
    service.updateBackendConfig(new HermesBackendConfigUpdateRequest(
        "enabled", List.of(openAiBackend("gpt-6.1-sol"), backend),
        List.of(new HermesRouteUpdate("chat", "Chat", "local-0"),
            new HermesRouteUpdate("ai-command", "Commands", "local-0"))));
    HermesFallbackService reloaded = service(template, gateway, client, propertiesWithKey());
    var response = reloaded.getBackendConfig();
    assertThat(response.backends().stream().filter(item -> "local-0".equals(item.id())).findFirst().orElseThrow())
        .satisfies(item -> {
          assertThat(item.provider()).isEqualTo("custom-engine");
          assertThat(item.reasoningDisabled()).isFalse();
          assertThat(item.apiKeyConfigured()).isTrue();
        });
    assertThat(response.profiles()).allSatisfy(profile -> assertThat(profile.provider()).isEqualTo("custom-engine"));
    String yaml = Files.readString(tempDir.resolve("profiles/chat/config.yaml"));
    assertThat(yaml).contains("provider: \"custom\"", "chat_completions", "swift-model", "http://llama.local:8081/v1", "${THE_BOT_HERMES_MANAGED_API_KEY}")
        .doesNotContain("reasoning_effort", "extra_body");
    verify(client).validateToolCall("custom-engine", URI.create("http://llama.local:8081/v1"), "swift-model", "secret-key", false);
    verify(client).validateChat("custom-engine", URI.create("http://llama.local:8081/v1"), "swift-model", "secret-key", false);
  }

  @Test
  void backendHealthAllowsDiscoveredModelWithUnknownToolCapability() throws Exception {
    createProfiles("chat", "ai-command");
    LocalLlmClient client = localClient();
    when(client.discover(anyString(), any(), any())).thenReturn(new HermesFallbackModelsResponse(
        List.of("qwen3.5:27b"),
        List.of(new HermesFallbackModel(
            "qwen3.5:27b", "unknown", "tool support unknown", null, "metadata unavailable"))));
    HermesFallbackService service = service(healthyRestTemplate(), mock(HermesGatewayService.class), client, propertiesWithKey());
    service.run(new DefaultApplicationArguments());

    HermesBackendConfigResponse response = service.updateBackendConfig(new HermesBackendConfigUpdateRequest(
        "enabled",
        List.of(openAiBackend("gpt-6.1-sol"), localBackend("local-0", "custom-engine", "qwen3.5:27b", "secret-key")),
        List.of(
            new HermesRouteUpdate("chat", "Chat", "local-0"),
            new HermesRouteUpdate("ai-command", "Commands", "openai"))));

    assertThat(response.backends().stream()
        .filter(backend -> "local-0".equals(backend.id()))
        .findFirst()
        .orElseThrow())
        .satisfies(backend -> {
          assertThat(backend.healthy()).isTrue();
          assertThat(backend.toolCapable()).isNull();
        });
  }

  @Test
  void defaultConfigUsesOpenAiAndBlankLocalBackend() throws Exception {
    createProfiles("chat", "ai-command");
    RestTemplate restTemplate = healthyRestTemplate();
    HermesFallbackService service = service(restTemplate, mock(HermesGatewayService.class), localClient(), properties());

    service.run(new DefaultApplicationArguments());

    HermesBackendConfigResponse response = service.getBackendConfig();
    assertThat(response.systemMode()).isEqualTo("enabled");
    assertThat(response.backends()).extracting("id").containsExactly("openai", "local-0");
    assertThat(response.backends().stream()
        .filter(backend -> "openai".equals(backend.id()))
        .findFirst()
        .orElseThrow()
        .model()).isEqualTo("gpt-6.1-sol");
    assertThat(response.routes()).extracting("id").containsExactly("chat", "ai-command");
    assertThat(response.routes()).allMatch(route -> "openai".equals(route.backendId()));
    assertThat(response.backends().stream()
        .filter(backend -> "local-0".equals(backend.id()))
        .findFirst()
        .orElseThrow())
        .satisfies(backend -> {
          assertThat(backend.provider()).isBlank();
          assertThat(backend.baseUrl()).isBlank();
          assertThat(backend.model()).isBlank();
        });
  }

  @Test
  void blankLocalBackendIsRejectedBeforeDiscoveryOrSave() throws Exception {
    createProfiles("chat", "ai-command");
    LocalLlmClient client = localClient();
    HermesFallbackService service = service(healthyRestTemplate(), mock(HermesGatewayService.class), client, properties());
    service.run(new DefaultApplicationArguments());

    assertThatThrownBy(() -> service.getModels(new HermesModelDiscoveryRequest(
        "", "http://custom-engine.local:11434/v1", null, null)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("local engine is required");
    assertThatThrownBy(() -> service.updateBackendConfig(new HermesBackendConfigUpdateRequest(
        "enabled",
        List.of(openAiBackend("gpt-6.1-sol"), localBackend("local-0", "", "", "")),
        List.of(
            new HermesRouteUpdate("chat", "Hermes chat", "local-0"),
            new HermesRouteUpdate("ai-command", "Hermes AI command", "openai")))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("local engine is required");
    verify(client, org.mockito.Mockito.never()).discover(anyString(), any(), any());
  }

  @Test
  void renamingEngineKeepsEndpointCredential() throws Exception {
    createProfiles("chat", "ai-command");
    LocalLlmClient client = localClient();
    HermesFallbackService service = service(healthyRestTemplate(), mock(HermesGatewayService.class), client, propertiesWithKey());
    service.run(new DefaultApplicationArguments());
    String endpoint = "http://custom-engine.local:11434/v1";
    service.updateBackendConfig(new HermesBackendConfigUpdateRequest(
        "enabled",
        List.of(
            openAiBackend("gpt-6.1-sol"),
            localBackend("local-0", "first-engine", "qwen3.5:27b", "secret-key")),
        List.of(
            new HermesRouteUpdate("chat", "Hermes chat", "openai"),
            new HermesRouteUpdate("ai-command", "Hermes AI command", "openai"))));
    service.updateBackendConfig(new HermesBackendConfigUpdateRequest(
        "enabled",
        List.of(
            openAiBackend("gpt-6.1-sol"),
            localBackend("local-0", "renamed-engine", "qwen3.5:27b", null)),
        List.of(
            new HermesRouteUpdate("chat", "Hermes chat", "openai"),
            new HermesRouteUpdate("ai-command", "Hermes AI command", "openai"))));

    service.getModels(new HermesModelDiscoveryRequest("renamed-engine", endpoint, null, "local-0"));

    verify(client, atLeastOnce()).discover("renamed-engine", URI.create(endpoint), "secret-key");
  }

  @Test
  void openAiModelDiscoveryReturnsSupportedModels() throws Exception {
    createProfiles("chat", "ai-command");
    HermesFallbackService service = service(healthyRestTemplate(), mock(HermesGatewayService.class), localClient(), properties());
    service.run(new DefaultApplicationArguments());

    HermesFallbackModelsResponse response = service.getModels(new HermesModelDiscoveryRequest(
        "openai",
        null,
        null,
        null));

    assertThat(response.models()).containsExactly("gpt-6-luna", "gpt-6-sol", "gpt-6-astra", "gpt-6.1-sol");
    assertThat(response.items()).extracting(HermesFallbackModel::id)
        .containsExactly("gpt-6-luna", "gpt-6-sol", "gpt-6-astra", "gpt-6.1-sol");
    assertThat(response.items()).allSatisfy(model -> {
      assertThat(model.suitability()).isEqualTo("tool-capable");
      assertThat(model.toolCapable()).isTrue();
      assertThat(model.detail()).isEqualTo("Supported OpenAI model");
    });
  }

  @Test
  void allSupportedOpenAiModelsAreAccepted() throws Exception {
    createProfiles("chat", "ai-command");
    HermesFallbackService service = service(healthyRestTemplate(), mock(HermesGatewayService.class), localClient(), properties());
    service.run(new DefaultApplicationArguments());

    for (String model : List.of("gpt-6-luna", "gpt-6-sol", "gpt-6-astra", "gpt-6.1-sol")) {
      HermesBackendConfigResponse response = service.updateBackendConfig(new HermesBackendConfigUpdateRequest(
          "enabled",
          List.of(openAiBackend(model), localBackend(null)),
          List.of(
              new HermesRouteUpdate("chat", "Hermes chat", "openai"),
              new HermesRouteUpdate("ai-command", "Hermes AI command", "openai"))));

      assertThat(response.backends().stream()
          .filter(backend -> "openai".equals(backend.id()))
          .findFirst()
          .orElseThrow()
          .model()).isEqualTo(model);
    }
  }

  @Test
  void unsupportedOpenAiModelIsRejectedOnSave() throws Exception {
    createProfiles("chat", "ai-command");
    HermesFallbackService service = service(healthyRestTemplate(), mock(HermesGatewayService.class), localClient(), properties());
    service.run(new DefaultApplicationArguments());

    assertThatThrownBy(() -> service.updateBackendConfig(new HermesBackendConfigUpdateRequest(
        "enabled",
        List.of(openAiBackend("gpt-5.5"), localBackend(null)),
        List.of(
            new HermesRouteUpdate("chat", "Hermes chat", "openai"),
            new HermesRouteUpdate("ai-command", "Hermes AI command", "openai")))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Unsupported OpenAI model: gpt-5.5")
        .hasMessageContaining("gpt-6-luna, gpt-6-sol, gpt-6-astra, gpt-6.1-sol");

    assertThat(service.getBackendConfig().backends().stream()
        .filter(backend -> "openai".equals(backend.id()))
        .findFirst()
        .orElseThrow()
        .model()).isEqualTo("gpt-6.1-sol");
  }

  @Test
  void modelDiscoveryAllowsUnsavedLocalBackendIds() throws Exception {
    createProfiles("chat", "ai-command");
    LocalLlmClient localLlmClient = localClient();
    HermesFallbackService service = service(healthyRestTemplate(), mock(HermesGatewayService.class), localLlmClient, properties());
    service.run(new DefaultApplicationArguments());

    HermesFallbackModelsResponse response = service.getModels(new HermesModelDiscoveryRequest(
        "custom-engine",
        "http://192.168.0.111:11434/v1",
        null,
        "local-1"));

    assertThat(response.models()).contains("qwen3.5:27b");
    verify(localLlmClient, atLeastOnce()).discover(
        eq("custom-engine"),
        eq(URI.create("http://192.168.0.111:11434/v1")),
        eq(null));
  }

  @Test
  void saveUpdatesRoutesWithoutChangingBackendDefinitions() throws Exception {
    createProfiles("chat", "ai-command");
    RestTemplate restTemplate = healthyRestTemplate();
    HermesGatewayService gatewayService = mock(HermesGatewayService.class);
    HermesFallbackService service = service(restTemplate, gatewayService, localClient(), properties());
    service.run(new DefaultApplicationArguments());

    HermesBackendConfigResponse response = service.updateBackendConfig(new HermesBackendConfigUpdateRequest(
        "enabled",
        List.of(openAiBackend("gpt-6.1-sol"), localBackend(null)),
        List.of(
            new HermesRouteUpdate("chat", "Hermes chat", "local"),
            new HermesRouteUpdate("ai-command", "Hermes AI command", "openai"))));

    assertThat(response.routes().stream()
        .filter(route -> "chat".equals(route.id()))
        .findFirst()
        .orElseThrow()
        .backendId()).isEqualTo("local-0");
    assertThat(response.backends().stream()
        .filter(backend -> "openai".equals(backend.id()))
        .findFirst()
        .orElseThrow()
        .model()).isEqualTo("gpt-6.1-sol");
    verify(gatewayService, atLeastOnce()).restart("chat");
    verify(gatewayService, atLeastOnce()).restart("ai-command");
  }

  @Test
  void systemModeOffIsPersisted() throws Exception {
    createProfiles("chat", "ai-command");
    HermesFallbackService service = service(healthyRestTemplate(), mock(HermesGatewayService.class), localClient(), properties());
    service.run(new DefaultApplicationArguments());

    HermesBackendConfigResponse response = service.updateBackendConfig(new HermesBackendConfigUpdateRequest(
        "off",
        List.of(openAiBackend("gpt-6.1-sol"), localBackend(null)),
        List.of(
            new HermesRouteUpdate("chat", "Hermes chat", "openai"),
            new HermesRouteUpdate("ai-command", "Hermes AI command", "local"))));

    assertThat(response.systemMode()).isEqualTo("off");
    assertThat(Files.readString(tempDir.resolve("the_bot_hermes_backends.json"))).contains("\"systemMode\":\"off\"");
  }

  @Test
  void invalidLocalBackendDoesNotOverwriteSavedConfig() throws Exception {
    createProfiles("chat", "ai-command");
    LocalLlmClient localLlmClient = localClient();
    org.mockito.Mockito.doThrow(new HermesValidationException(
        "Local LLM tool-call validation failed",
        "provider endpoint=http://custom-engine.local:11434/v1/chat/completions, model=bad-model, error=Read timed out",
        null))
        .when(localLlmClient)
        .validateToolCall(anyString(), any(), eq("bad-model"), any(), any());
    HermesFallbackService service = service(healthyRestTemplate(), mock(HermesGatewayService.class), localLlmClient, properties());
    service.run(new DefaultApplicationArguments());

    assertThatThrownBy(() -> service.updateBackendConfig(new HermesBackendConfigUpdateRequest(
        "enabled",
        List.of(openAiBackend("gpt-6.1-sol"), localBackend("bad-model")),
        List.of(
            new HermesRouteUpdate("chat", "Hermes chat", "local"),
            new HermesRouteUpdate("ai-command", "Hermes AI command", "local")))))
        .isInstanceOf(HermesValidationException.class)
        .hasMessage("Hermes local backend validation failed")
        .satisfies(error -> assertThat(((HermesValidationException) error).getDetail()).isNull());

    assertThat(service.getBackendConfig().routes()).allMatch(route -> "openai".equals(route.backendId()));
    assertThat(Files.readString(tempDir.resolve("profiles/chat/config.yaml"))).contains("gpt-6.1-sol");
  }

  @Test
  void invalidUnusedLocalBackendDoesNotBlockOpenAiRoutes() throws Exception {
    createProfiles("chat", "ai-command");
    LocalLlmClient localLlmClient = localClient();
    org.mockito.Mockito.doThrow(new IllegalArgumentException("Selected local model did not produce a tool call"))
        .when(localLlmClient)
        .validateToolCall(anyString(), any(), eq("bad-model"), any(), any());
    HermesFallbackService service = service(healthyRestTemplate(), mock(HermesGatewayService.class), localLlmClient, properties());
    service.run(new DefaultApplicationArguments());

    HermesBackendConfigResponse response = service.updateBackendConfig(new HermesBackendConfigUpdateRequest(
        "enabled",
        List.of(openAiBackend("gpt-6.1-sol"), localBackend("bad-model")),
        List.of(
            new HermesRouteUpdate("chat", "Hermes chat", "openai"),
            new HermesRouteUpdate("ai-command", "Hermes AI command", "openai"))));

    assertThat(response.routes()).allMatch(route -> "openai".equals(route.backendId()));
    assertThat(response.backends().stream()
        .filter(backend -> "local-0".equals(backend.id()))
        .findFirst()
        .orElseThrow()
        .model()).isEqualTo("bad-model");
  }

  @Test
  void multipleLocalBackendsPersistAndRoutesCanSelectSecondLocal() throws Exception {
    createProfiles("chat", "ai-command");
    HermesGatewayService gatewayService = mock(HermesGatewayService.class);
    HermesFallbackService service = service(healthyRestTemplate(), gatewayService, localClient(), propertiesWithKey());
    service.run(new DefaultApplicationArguments());

    HermesBackendConfigResponse response = service.updateBackendConfig(new HermesBackendConfigUpdateRequest(
        "enabled",
        List.of(
            openAiBackend("gpt-6.1-sol"),
            localBackend("local-0", "qwen3.5:27b", null),
            localBackend("local-1", "qwen3.5:27b", "secret-key")),
        List.of(
            new HermesRouteUpdate("chat", "Hermes chat", "local-1"),
            new HermesRouteUpdate("ai-command", "Hermes AI command", "openai"))));

    assertThat(response.backends()).extracting("id").containsExactly("openai", "local-0", "local-1");
    assertThat(response.routes().stream()
        .filter(route -> "chat".equals(route.id()))
        .findFirst()
        .orElseThrow()
        .backendId()).isEqualTo("local-1");
    String yaml = Files.readString(tempDir.resolve("profiles/chat/config.yaml"));
    assertThat(yaml)
        .contains("default: \"qwen3.5:27b\"")
        .contains("custom_providers:")
        .contains("api_key: \"${THE_BOT_HERMES_MANAGED_API_KEY}\"")
        .doesNotContain("secret-key");
    verify(gatewayService, atLeastOnce()).restart("chat");
  }

  @Test
  void invalidUnusedExtraLocalBackendDoesNotBlockOpenAiRoutes() throws Exception {
    createProfiles("chat", "ai-command");
    LocalLlmClient localLlmClient = localClient();
    org.mockito.Mockito.doThrow(new IllegalArgumentException("Selected local model did not produce a tool call"))
        .when(localLlmClient)
        .validateToolCall(anyString(), any(), eq("bad-model"), any(), any());
    HermesFallbackService service = service(healthyRestTemplate(), mock(HermesGatewayService.class), localLlmClient, properties());
    service.run(new DefaultApplicationArguments());

    HermesBackendConfigResponse response = service.updateBackendConfig(new HermesBackendConfigUpdateRequest(
        "enabled",
        List.of(
            openAiBackend("gpt-6.1-sol"),
            localBackend("local-0", "qwen3.5:27b", null),
            localBackend("local-1", "bad-model", null)),
        List.of(
            new HermesRouteUpdate("chat", "Hermes chat", "openai"),
            new HermesRouteUpdate("ai-command", "Hermes AI command", "openai"))));

    assertThat(response.backends()).extracting("id").containsExactly("openai", "local-0", "local-1");
    assertThat(response.routes()).allMatch(route -> "openai".equals(route.backendId()));
  }

  @Test
  void missingLocalBackendsAreRejected() throws Exception {
    createProfiles("chat", "ai-command");
    HermesFallbackService service = service(healthyRestTemplate(), mock(HermesGatewayService.class), localClient(), properties());
    service.run(new DefaultApplicationArguments());

    assertThatThrownBy(() -> service.updateBackendConfig(new HermesBackendConfigUpdateRequest(
        "enabled",
        List.of(openAiBackend("gpt-6.1-sol")),
        List.of(
            new HermesRouteUpdate("chat", "Hermes chat", "openai"),
            new HermesRouteUpdate("ai-command", "Hermes AI command", "openai")))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("at least one local backend is required");
  }

  @Test
  void localApiKeyIsEncryptedAndExposedOnlyAsConfiguredState() throws Exception {
    createProfiles("chat", "ai-command");
    HermesManagerProperties properties = propertiesWithKey();
    LocalLlmClient localLlmClient = localClient();
    HermesFallbackService service = service(healthyRestTemplate(), mock(HermesGatewayService.class), localLlmClient, properties);
    service.run(new DefaultApplicationArguments());

    HermesBackendConfigResponse response = service.updateBackendConfig(new HermesBackendConfigUpdateRequest(
        "enabled",
        List.of(openAiBackend("gpt-6.1-sol"), localBackend("qwen3.5:27b", "secret-key")),
        List.of(
            new HermesRouteUpdate("chat", "Hermes chat", "local"),
            new HermesRouteUpdate("ai-command", "Hermes AI command", "local"))));

    String stored = Files.readString(tempDir.resolve("the_bot_hermes_backends.json"));
    String yaml = Files.readString(tempDir.resolve("profiles/chat/config.yaml"));
    assertThatThrownBy(() -> service.getModels(new HermesModelDiscoveryRequest(
        "custom-engine", "http://custom-engine.local:11434/other", null, "local-0")))
        .hasMessage("Stored credentials require the saved backend URL");
    assertThatThrownBy(() -> service.getModels(new HermesModelDiscoveryRequest(
        "custom-engine", "http://unlisted.invalid:11434/v1", "explicit-test-key", null)))
        .hasMessage("Backend origin is not allowed on this instance");
    assertThat(service.getModels(new HermesModelDiscoveryRequest(
        "custom-engine", "http://CUSTOM-ENGINE.local:11434/v1/", null, "local-0")).models()).isNotEmpty();
    assertThat(stored).contains("aesgcm:").doesNotContain("secret-key");
    assertThat(yaml).contains("api_key: \"${THE_BOT_HERMES_MANAGED_API_KEY}\"")
        .doesNotContain("secret-key");
    assertThat(response.backends().stream()
        .filter(backend -> "local-0".equals(backend.id()))
        .findFirst()
        .orElseThrow()
        .apiKeyConfigured()).isTrue();
    verify(localLlmClient, atLeastOnce()).discover(
        eq("custom-engine"),
        eq(URI.create("http://custom-engine.local:11434/v1")),
        eq("secret-key"));
  }

  @Test
  void discoveryAllowsEveryConfiguredBackendOrigin() {
    LocalLlmClient client = localClient();
    HermesFallbackService service = service(
        healthyRestTemplate(),
        mock(HermesGatewayService.class),
        client,
        propertiesWithAllowedOrigins(List.of(
            "http://192.168.0.60:8081",
            "http://192.168.0.55:8081")));

    assertThat(service.getModels(new HermesModelDiscoveryRequest(
        "custom-engine", "http://192.168.0.60:8081/v1", "explicit-test-key", null)).models()).isNotEmpty();
    assertThat(service.getModels(new HermesModelDiscoveryRequest(
        "custom-engine", "http://192.168.0.55:8081/v1/", "explicit-test-key", null)).models()).isNotEmpty();
    assertThatThrownBy(() -> service.getModels(new HermesModelDiscoveryRequest(
        "custom-engine", "http://unlisted.invalid:8081/v1", "explicit-test-key", null)))
        .hasMessage("Backend origin is not allowed on this instance");

    verify(client).discover(
        "custom-engine", URI.create("http://192.168.0.60:8081/v1"), "explicit-test-key");
    verify(client).discover(
        "custom-engine", URI.create("http://192.168.0.55:8081/v1"), "explicit-test-key");
  }

  @Test
  void routesSyncDedicatedGatewayProfilesWhenConfigured() throws Exception {
    createProfiles("chat", "ai-command");
    Path sessionFile = tempDir.resolve("profiles/ai-command/sessions/stale-session.json");
    Files.createDirectories(sessionFile.getParent());
    Files.writeString(sessionFile, "{}");
    Path stateDb = tempDir.resolve("profiles/ai-command/state.db");
    Path responseStore = tempDir.resolve("profiles/ai-command/response_store.db");
    Files.writeString(stateDb, "state");
    Files.writeString(responseStore, "responses");
    HermesGatewayService gatewayService = mock(HermesGatewayService.class);
    HermesFallbackService service = service(
        healthyRestTemplate(),
        gatewayService,
        localClient(),
        propertiesWithAiCommandPort());
    service.run(new DefaultApplicationArguments());

    service.updateBackendConfig(new HermesBackendConfigUpdateRequest(
        "enabled",
        List.of(openAiBackend("gpt-6.1-sol"), localBackend("qwen3.5:27b", "secret-key")),
        List.of(
            new HermesRouteUpdate("chat", "Hermes chat", "openai"),
            new HermesRouteUpdate("ai-command", "Hermes AI command", "local"))));

    String yaml = Files.readString(tempDir.resolve("profiles/ai-command/config.yaml"));
    assertThat(yaml)
        .contains("default: \"qwen3.5:27b\"")
        .contains("provider: \"custom\"")
        .contains("base_url: \"http://custom-engine.local:11434/v1\"")
        .contains("api_mode: \"chat_completions\"")
        .contains("custom_providers:")
        .contains("api_key: \"${THE_BOT_HERMES_MANAGED_API_KEY}\"")
        .doesNotContain("secret-key")
        .contains("api_server:")
        .contains("- \"no_mcp\"")
        .contains("disabled_toolsets:");
    Path profileEnv = tempDir.resolve("profiles/ai-command/.env");
    assertThat(Files.readString(profileEnv)).contains("THE_BOT_HERMES_MANAGED_API_KEY=secret-key");
    assertThat(Files.getPosixFilePermissions(profileEnv)).containsExactlyInAnyOrder(
        java.nio.file.attribute.PosixFilePermission.OWNER_READ, java.nio.file.attribute.PosixFilePermission.OWNER_WRITE);
    assertThat(sessionFile).exists();
    assertThat(stateDb).exists();
    assertThat(responseStore).exists();
    verify(gatewayService, atLeastOnce()).restart("ai-command");
  }

  @Test
  void explicitlyRequestedPurgeBacksUpRuntimeStateAndRollsBackFailure() throws Exception {
    createProfiles("chat", "ai-command");
    Path profile = tempDir.resolve("profiles/chat");
    Path state = profile.resolve("state.db");
    Files.writeString(state, "fixture state");
    HermesGatewayService gateway = mock(HermesGatewayService.class);
    HermesFallbackService service = service(healthyRestTemplate(), gateway, localClient(), properties());
    service.run(new DefaultApplicationArguments());
    service.updateBackendConfig(new HermesBackendConfigUpdateRequest(
        "enabled",
        List.of(openAiBackend("gpt-6.1-sol"), localBackend("qwen3.5:27b", null)),
        List.of(
            new HermesRouteUpdate("chat", "Hermes chat", "openai"),
            new HermesRouteUpdate("ai-command", "Hermes AI command", "openai"))));
    var request = new HermesBackendConfigUpdateRequest(null, null, null, null, null, null, null, true);
    org.mockito.Mockito.doThrow(new IllegalStateException("fixture supervisor failure"))
        .doNothing().when(gateway).start("chat");

    assertThatThrownBy(() -> service.updateBackendConfig(request))
        .hasMessage("Could not apply Hermes backend configuration");
    assertThat(Files.readString(state)).isEqualTo("fixture state");

    service.updateBackendConfig(request);
    assertThat(state).doesNotExist();
    try (var files = Files.walk(profile.resolve("state-backup"))) {
      assertThat(files.filter(path -> path.getFileName().toString().equals("state.db")).toList())
          .singleElement().satisfies(path -> assertThat(Files.readString(path)).isEqualTo("fixture state"));
    }
  }

  @Test
  void localBackendContextWindowWritesPerModelOverride() throws Exception {
    createProfiles("chat", "ai-command");
    HermesFallbackService service = service(healthyRestTemplate(), mock(HermesGatewayService.class), localClient(), properties());
    service.run(new DefaultApplicationArguments());

    service.updateBackendConfig(new HermesBackendConfigUpdateRequest(
        "enabled",
        List.of(openAiBackend("gpt-6.1-sol"), localBackend("local-0", "custom-engine", "qwen3.5:27b", null, 32768)),
        List.of(
            new HermesRouteUpdate("chat", "Hermes chat", "local-0"),
            new HermesRouteUpdate("ai-command", "Hermes AI command", "openai"))));

    tools.jackson.dataformat.yaml.YAMLMapper yamlMapper = tools.jackson.dataformat.yaml.YAMLMapper.builder().build();
    Map<String, Object> chatYaml = yamlMapper.readValue(
        Files.readAllBytes(tempDir.resolve("profiles/chat/config.yaml")), new TypeReference<>() {});
    List<Map<String, Object>> providers = (List<Map<String, Object>>) chatYaml.get("custom_providers");
    assertThat(providers).hasSize(1);
    Map<String, Object> provider = providers.get(0);
    assertThat(provider.get("context_length")).isEqualTo(32768);
    Map<String, Object> models = (Map<String, Object>) provider.get("models");
    assertThat(models).isNotNull();
    Map<String, Object> modelConfig = (Map<String, Object>) models.get("qwen3.5:27b");
    assertThat(modelConfig).isNotNull();
    assertThat(modelConfig.get("context_length")).isEqualTo(32768);

    Map<String, Object> aiCommandYaml = yamlMapper.readValue(
        Files.readAllBytes(tempDir.resolve("profiles/ai-command/config.yaml")), new TypeReference<>() {});
    assertThat(aiCommandYaml.get("custom_providers")).isNull();
  }

  @Test
  void legacyProfileConfigMigratesWithEngineAndPreservedConnectionFields() throws Exception {
    createProfiles("chat", "ai-command");
    Files.writeString(tempDir.resolve("the_bot_hermes_backends.json"), """
        {"profiles":[
          {"id":"chat","label":"Hermes chat","provider":"custom-engine","baseUrl":"http://custom-engine.local:11434/v1","model":"qwen3.5:27b","apiMode":"responses","timeoutSeconds":120,"contextWindow":65536},
          {"id":"ai-command","label":"Hermes AI command","provider":"openai","model":"gpt-5.5","apiMode":"responses","timeoutSeconds":120}
        ]}
        """);
    HermesFallbackService service = service(healthyRestTemplate(), mock(HermesGatewayService.class), localClient(), properties());

    HermesBackendConfigResponse response = service.getBackendConfig();

    assertThat(response.routes().stream()
        .filter(route -> "chat".equals(route.id()))
        .findFirst()
        .orElseThrow()
        .backendId()).isEqualTo("local-0");
    assertThat(response.routes().stream()
        .filter(route -> "ai-command".equals(route.id()))
        .findFirst()
        .orElseThrow()
        .backendId()).isEqualTo("openai");
    assertThat(response.backends().stream()
        .filter(backend -> "openai".equals(backend.id()))
        .findFirst()
        .orElseThrow()
        .model()).isEqualTo("gpt-5.5");
    assertThat(response.backends().stream()
        .filter(backend -> "local-0".equals(backend.id()))
        .findFirst()
        .orElseThrow())
        .satisfies(backend -> {
          assertThat(backend.provider()).isEqualTo("custom-engine");
          assertThat(backend.baseUrl()).isEqualTo("http://custom-engine.local:11434/v1");
          assertThat(backend.model()).isEqualTo("qwen3.5:27b");
        });
  }

  @Test
  void legacyLocalRouteAppliesDuringStartup() throws Exception {
    createProfiles("chat", "ai-command");
    Files.writeString(tempDir.resolve("the_bot_hermes_backends.json"), """
        {"profiles":[
          {"id":"chat","label":"Hermes chat","provider":"custom-engine","baseUrl":"http://custom-engine.local:11434/v1","model":"qwen3.5:27b","apiMode":"responses","timeoutSeconds":120,"contextWindow":65536},
          {"id":"ai-command","label":"Hermes AI command","provider":"openai","model":"gpt-6.1-sol","apiMode":"responses","timeoutSeconds":120}
        ]}
        """);
    HermesFallbackService service = service(healthyRestTemplate(), mock(HermesGatewayService.class), localClient(), properties());
    service.run(new DefaultApplicationArguments());

    assertThat(Files.readString(tempDir.resolve("the_bot_hermes_backends.json")))
        .contains("\"backends\"", "\"routes\"");
    assertThat(Files.readString(tempDir.resolve("profiles/chat/config.yaml")))
        .contains("provider: \"custom\"", "base_url: \"http://custom-engine.local:11434/v1\"", "default: \"qwen3.5:27b\"");
  }

  private void createProfiles(String... profiles) throws Exception {
    for (String profile : profiles) {
      Path profileDir = tempDir.resolve("profiles").resolve(profile);
      Files.createDirectories(profileDir);
      Files.writeString(profileDir.resolve("config.yaml"), """
          model:
            default: gpt-6.1-sol
            provider: openai-codex
          fallback_providers:
            - provider: custom
              model: legacy-model
              base_url: http://legacy.local/v1
          """);
      Files.writeString(profileDir.resolve("auth.json"), """
          {"credential_pool":{"openai-codex":[{"access_token":"token"}]}}
          """);
    }
  }

  private RestTemplate healthyRestTemplate() {
    RestTemplate restTemplate = mock(RestTemplate.class);
    when(restTemplate.getForEntity(anyString(), eq(String.class)))
        .thenReturn(ResponseEntity.ok("{\"status\":\"ok\"}"));
    return restTemplate;
  }

  private HermesFallbackService service(
      RestTemplate restTemplate,
      HermesGatewayService gatewayService,
      LocalLlmClient localLlmClient,
      HermesManagerProperties properties) {
    return new HermesFallbackService(
        properties,
        gatewayService,
        restTemplate,
        localLlmClient,
        new LocalCredentialCipher(properties));
  }

  private HermesBackendUpdate openAiBackend(String model) {
    return new HermesBackendUpdate(
        "openai",
        "OpenAI backend",
        "openai",
        null,
        model,
        "responses",
        120,
        null,
        null,
        false,
        false);
  }

  private HermesBackendUpdate localBackend(String model) {
    return localBackend("local-0", model == null ? "qwen3.5:27b" : model, null);
  }

  private HermesBackendUpdate localBackend(String model, String apiKey) {
    return localBackend("local-0", model, apiKey);
  }

  private HermesBackendUpdate localBackend(String id, String model, String apiKey) {
    return localBackend(id, "custom-engine", model, apiKey);
  }

  private HermesBackendUpdate localBackend(String id, String provider, String model, String apiKey) {
    return localBackend(id, provider, model, apiKey, 65536);
  }

  private HermesBackendUpdate localBackend(String id, String provider, String model, String apiKey, int contextWindow) {
    return new HermesBackendUpdate(
        id,
        "#" + id.substring(id.indexOf('-') + 1) + " local",
        provider,
        "http://custom-engine.local:11434/v1",
        model,
        "responses",
        120,
        contextWindow,
        apiKey,
        false,
        true);
  }

  private HermesManagerProperties properties() {
    return new HermesManagerProperties(
        tempDir,
        "127.0.0.1",
        List.of("chat", "ai-command"),
        "chat:8643,ai-command:8645",
        "http://custom-engine.local:11434/v1",
        "qwen3.5:27b",
        "token",
        "",
        null, List.of("http://llama.local:8081", "http://192.168.0.111:11434"));
  }

  private HermesManagerProperties propertiesWithAllowedOrigins(List<String> allowedOrigins) {
    return new HermesManagerProperties(
        tempDir,
        "127.0.0.1",
        List.of("chat", "ai-command"),
        "chat:8643,ai-command:8645",
        "http://custom-engine.local:11434/v1",
        "qwen3.5:27b",
        "token",
        "",
        null,
        allowedOrigins);
  }

  private HermesManagerProperties propertiesWithKey() {
    return new HermesManagerProperties(
        tempDir,
        "127.0.0.1",
        List.of("chat", "ai-command"),
        "chat:8643,ai-command:8645",
        "http://custom-engine.local:11434/v1",
        "qwen3.5:27b",
        "token",
        Base64.getEncoder().encodeToString(new byte[32]),
        null, List.of("http://llama.local:8081", "http://192.168.0.111:11434"));
  }

  private HermesManagerProperties propertiesWithAiCommandPort() {
    return new HermesManagerProperties(
        tempDir,
        "127.0.0.1",
        List.of("chat", "ai-command"),
        "chat:8643,ai-command:8645",
        "http://custom-engine.local:11434/v1",
        "qwen3.5:27b",
        "token",
        Base64.getEncoder().encodeToString(new byte[32]),
        null, List.of("http://llama.local:8081", "http://192.168.0.111:11434"));
  }

  private LocalLlmClient localClient() {
    LocalLlmClient client = mock(LocalLlmClient.class);
    when(client.discover(anyString(), any(), any())).thenReturn(new HermesFallbackModelsResponse(
        List.of("qwen3.5:27b", "bad-model"),
        List.of(new HermesFallbackModel(
            "qwen3.5:27b",
            "tool-capable",
            "tool capable",
            true,
            "validated"))));
    return client;
  }
}
