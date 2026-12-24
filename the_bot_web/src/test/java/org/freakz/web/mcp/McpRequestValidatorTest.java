package org.freakz.web.mcp;

import org.freakz.web.config.TheBotWebProperties;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
  }

  private McpRequestValidator validator(TheBotWebProperties properties) {
    return new McpRequestValidator(properties, "");
  }
}
