package org.freakz.web.mcp;

import jakarta.servlet.http.HttpServletRequest;
import org.freakz.web.config.TheBotWebProperties;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class McpRequestValidatorTest {

  @Test
  void allowsLocalSameOriginRequestsByDefault() {
    McpRequestValidator validator = validator(new TheBotWebProperties());

    assertThatCode(() -> validator.validateHeaders(Map.of(
        "host", List.of("localhost:8091"),
        "origin", List.of("http://localhost:8091")))).doesNotThrowAnyException();
  }

  @Test
  void rejectsNonLocalHostWhenNoAllowlistIsConfigured() {
    McpRequestValidator validator = validator(new TheBotWebProperties());

    assertThatThrownBy(() -> validator.validateHeaders(Map.of(
        "host", List.of("attacker.example"))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("host");
  }

  @Test
  void enforcesConfiguredHostAndOriginAllowlists() {
    TheBotWebProperties properties = new TheBotWebProperties();
    properties.setMcpAllowedHosts("bot.example.test");
    properties.setMcpAllowedOrigins("https://bot.example.test");
    McpRequestValidator validator = validator(properties);

    assertThatCode(() -> validator.validateHeaders(Map.of(
        "host", List.of("bot.example.test"),
        "origin", List.of("https://bot.example.test")))).doesNotThrowAnyException();
    assertThatThrownBy(() -> validator.validateHeaders(Map.of(
        "host", List.of("bot.example.test"),
        "origin", List.of("https://attacker.example"))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("origin");
    assertThatThrownBy(() -> validator.validateHeaders(Map.of(
        "host", List.of("attacker.example"))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("host");
  }

  @Test
  void rejectsNullOriginAndSupportsIpv6Localhost() {
    McpRequestValidator validator = validator(new TheBotWebProperties());

    assertThatThrownBy(() -> validator.validateHeaders(Map.of(
        "host", List.of("localhost"),
        "origin", List.of("null"))))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatCode(() -> validator.validateHeaders(Map.of(
        "host", List.of("[::1]:8091"),
        "origin", List.of("http://[::1]:8091")))).doesNotThrowAnyException();
    assertThatThrownBy(() -> validator.validateHeaders(Map.of(
        "host", List.of("[::1]:8091"),
        "origin", List.of("http://[::1]:8092"))))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void fallbackOriginComparisonIncludesThePort() {
    McpRequestValidator validator = validator(new TheBotWebProperties());

    assertThatThrownBy(() -> validator.validateHeaders(Map.of(
        "host", List.of("localhost:8091"),
        "origin", List.of("http://localhost:8092"))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("origin");
  }

  @Test
  void defaultPortsAreEquivalentInFallbackAndAllowlistChecks() {
    McpRequestValidator fallback = validator(new TheBotWebProperties());
    assertThatCode(() -> fallback.validateHeaders(Map.of(
        "host", List.of("localhost"),
        "origin", List.of("http://localhost:80")))).doesNotThrowAnyException();
    assertThatCode(() -> fallback.validateHeaders(Map.of(
        "host", List.of("localhost:80"),
        "origin", List.of("http://localhost")))).doesNotThrowAnyException();
    assertThatCode(() -> fallback.validateHeaders(Map.of(
        "host", List.of("localhost"),
        "origin", List.of("https://localhost")))).doesNotThrowAnyException();
    assertThatThrownBy(() -> fallback.validateHeaders(Map.of(
        "host", List.of("localhost"),
        "origin", List.of("https://localhost:444"))))
        .isInstanceOf(IllegalArgumentException.class);

    TheBotWebProperties properties = new TheBotWebProperties();
    properties.setMcpAllowedHosts("bot.example.test");
    properties.setMcpAllowedOrigins("https://bot.example.test");
    McpRequestValidator allowlisted = validator(properties);
    assertThatCode(() -> allowlisted.validateHeaders(Map.of(
        "host", List.of("bot.example.test:443"),
        "origin", List.of("https://bot.example.test:443")))).doesNotThrowAnyException();
    assertThatThrownBy(() -> allowlisted.validateHeaders(Map.of(
        "host", List.of("bot.example.test"),
        "origin", List.of("https://bot.example.test:444"))))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void servletFallbackUsesTheRequestPort() {
    McpRequestValidator validator = validator(new TheBotWebProperties());
    HttpServletRequest request = mock(HttpServletRequest.class);
    when(request.getHeader("Host")).thenReturn(null);
    when(request.getHeader("Origin")).thenReturn("http://localhost:8092");
    when(request.getServerName()).thenReturn("localhost");
    when(request.getServerPort()).thenReturn(8091);
    when(request.getScheme()).thenReturn("http");

    assertThatThrownBy(() -> validator.validate(request))
        .isInstanceOf(IllegalArgumentException.class);

    when(request.getHeader("Origin")).thenReturn("http://localhost:8091");
    assertThatCode(() -> validator.validate(request)).doesNotThrowAnyException();
  }

  private McpRequestValidator validator(TheBotWebProperties properties) {
    return new McpRequestValidator(properties, "");
  }
}
