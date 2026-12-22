package org.freakz.common.model.engine.system;

/**
 * A logical Hermes profile that owns its provider configuration directly.
 * The provider value is OpenAI or a descriptive local engine name.
 * <p>
 * Each profile id (chat, ai-command) is the logical route target.
 */
public record HermesProfile(
        /** Unique logical profile id; must match a known route id (chat, ai-command). */
        String id,
        /** Human-readable label shown in the UI. */
        String label,
        /** OpenAI or the descriptive local engine name. May be blank for an incomplete migrated backend. */
        String provider,
        /** Base URL for the API endpoint. Required before a local backend is applied. */
        String baseUrl,
        /** Model name to use. Required before a local backend is applied. */
        String model,
        /** API mode: responses or chat-completions. */
        String apiMode,
        /** Timeout in seconds for API calls. */
        Integer timeoutSeconds,
        Boolean healthy,
        Boolean toolCapable,
        String detail,
        /** Context window size (tokens). Passed to the Hermes profile config for local providers. */
        Integer contextWindow,
        Boolean fallbackAllowed,
        String activeProvider,
        Boolean gatewayHealthy,
        Boolean primaryProviderHealthy,
        Boolean fallbackHealthy,
        String cooldownUntil,
        String fallbackReason,
        String fallbackActivatedAt,
        String lastProviderError,
        String lastProviderErrorAt,
        String lastValidatedAt,
        String validationStatus,
        Boolean apiKeyConfigured) {

  public HermesProfile(
      String id,
      String label,
      String provider,
      String baseUrl,
      String model,
      String apiMode,
      Integer timeoutSeconds,
      Boolean healthy,
      Boolean toolCapable,
      String detail,
      Integer contextWindow) {
    this(
        id,
        label,
        provider,
        baseUrl,
        model,
        apiMode,
        timeoutSeconds,
        healthy,
        toolCapable,
        detail,
        contextWindow,
        false,
        provider,
        healthy,
        healthy,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        false);
  }

  public HermesProfile(
      String id,
      String label,
      String provider,
      String baseUrl,
      String model,
      String apiMode,
      Integer timeoutSeconds,
      Boolean healthy,
      Boolean toolCapable,
      String detail,
      Integer contextWindow,
      Boolean fallbackAllowed,
      String activeProvider,
      Boolean gatewayHealthy,
      Boolean primaryProviderHealthy,
      Boolean fallbackHealthy,
      String cooldownUntil,
      String fallbackReason,
      String fallbackActivatedAt,
      String lastProviderError,
      String lastProviderErrorAt,
      String lastValidatedAt,
      String validationStatus) {
    this(
        id,
        label,
        provider,
        baseUrl,
        model,
        apiMode,
        timeoutSeconds,
        healthy,
        toolCapable,
        detail,
        contextWindow,
        fallbackAllowed,
        activeProvider,
        gatewayHealthy,
        primaryProviderHealthy,
        fallbackHealthy,
        cooldownUntil,
        fallbackReason,
        fallbackActivatedAt,
        lastProviderError,
        lastProviderErrorAt,
        lastValidatedAt,
        validationStatus,
        false);
  }

  public HermesProfile {
    String prov = provider == null ? "" : provider.trim();
    if ("openai".equalsIgnoreCase(prov)) {
      if (model == null || model.isBlank()) {
        throw new IllegalArgumentException("provider=openai requires a non-blank model");
      }
    }
    // This response model can represent an incomplete migrated local backend.
    // HermesFallbackService validates required fields before applying it.
    if (!"openai".equalsIgnoreCase(prov)) {
      if (contextWindow != null && contextWindow <= 0) {
        throw new IllegalArgumentException(
            "local provider contextWindow must be positive when non-null, got: " + contextWindow);
      }
    }
  }
}
