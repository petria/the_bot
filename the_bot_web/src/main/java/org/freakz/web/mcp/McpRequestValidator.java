package org.freakz.web.mcp;

import jakarta.servlet.http.HttpServletRequest;
import org.freakz.web.config.TheBotWebProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Component
public class McpRequestValidator {

  private final TheBotWebProperties properties;
  private final String publicBaseUrl;

  public McpRequestValidator(
      TheBotWebProperties properties,
      @Value("${the.bot.webPublicBaseUrl:${THE_BOT_WEB_PUBLIC_BASE_URL:}}") String publicBaseUrl) {
    this.properties = properties;
    this.publicBaseUrl = publicBaseUrl == null ? "" : publicBaseUrl.trim();
  }

  public void validate(HttpServletRequest request) {
    String host = request.getHeader("Host");
    if (host == null || host.isBlank()) {
      host = request.getServerName() + (request.getServerPort() == 80 ? "" : ":" + request.getServerPort());
    }
    String origin = request.getHeader("Origin");
    validate(host, origin, request.getServerName(), request.getScheme());
  }

  public void validateHeaders(Map<String, List<String>> headers) {
    String host = first(headers, "host");
    String origin = first(headers, "origin");
    validate(host, origin, null, null);
  }

  private void validate(String host, String origin, String serverName, String scheme) {
    if (host == null || host.isBlank()) {
      throw new IllegalArgumentException("Missing Host header");
    }
    Set<String> allowedHosts = allowedHosts();
    if (!allowedHosts.isEmpty()) {
      if (!matchesHost(host, allowedHosts)) {
        throw new IllegalArgumentException("Untrusted MCP host");
      }
    } else if (!isLocalHost(host)) {
      throw new IllegalArgumentException("Untrusted MCP host");
    }

    if (origin == null || origin.isBlank()) {
      return;
    }
    if ("null".equalsIgnoreCase(origin.trim())) {
      throw new IllegalArgumentException("Untrusted MCP origin");
    }
    Set<String> allowedOrigins = allowedOrigins();
    if (!allowedOrigins.isEmpty()) {
      if (!allowedOrigins.contains(normalizeOrigin(origin))) {
        throw new IllegalArgumentException("Untrusted MCP origin");
      }
      return;
    }
    try {
      URI uri = URI.create(origin.trim());
      String originHost = uri.getHost();
      if (originHost == null || !matchesHost(host, Set.of(originHost))
          || (scheme != null && !scheme.equalsIgnoreCase(uri.getScheme()))) {
        throw new IllegalArgumentException("Untrusted MCP origin");
      }
    } catch (IllegalArgumentException e) {
      throw e;
    } catch (RuntimeException e) {
      throw new IllegalArgumentException("Untrusted MCP origin", e);
    }
  }

  private Set<String> allowedHosts() {
    Set<String> hosts = split(properties.getMcpAllowedHosts());
    String publicHost = host(publicBaseUrl);
    if (publicHost != null) {
      hosts.add(publicHost);
    }
    return hosts;
  }

  private Set<String> allowedOrigins() {
    Set<String> origins = split(properties.getMcpAllowedOrigins()).stream()
        .map(McpRequestValidator::normalizeOrigin)
        .collect(java.util.stream.Collectors.toSet());
    String publicOrigin = origin(publicBaseUrl);
    if (publicOrigin != null) {
      origins.add(publicOrigin);
    }
    return origins;
  }

  private static Set<String> split(String value) {
    Set<String> result = new HashSet<>();
    if (value == null) {
      return result;
    }
    for (String item : value.split(",")) {
      if (!item.isBlank()) {
        result.add(item.trim().toLowerCase(Locale.ROOT));
      }
    }
    return result;
  }

  private static boolean matchesHost(String host, Set<String> allowed) {
    String normalized = host == null ? "" : host.trim().toLowerCase(Locale.ROOT);
    String normalizedName = hostName(normalized);
    for (String candidate : allowed) {
      String clean = candidate == null ? "" : candidate.trim().toLowerCase(Locale.ROOT);
      if (normalized.equals(clean) || normalizedName.equals(hostName(clean))) {
        return true;
      }
    }
    return false;
  }

  private static boolean isLocalHost(String host) {
    String value = hostName(host);
    return value.equals("localhost") || value.equals("127.0.0.1")
        || value.equals("::1") || value.equals("0:0:0:0:0:0:0:1");
  }

  private static String hostName(String host) {
    String value = host == null ? "" : host.trim().toLowerCase(Locale.ROOT);
    if (value.startsWith("[")) {
      int closingBracket = value.indexOf(']');
      return closingBracket > 0 ? value.substring(1, closingBracket) : value;
    }
    int firstColon = value.indexOf(':');
    int lastColon = value.lastIndexOf(':');
    if (firstColon >= 0 && firstColon == lastColon && lastColon < value.length() - 1
        && value.substring(lastColon + 1).chars().allMatch(Character::isDigit)) {
      return value.substring(0, lastColon);
    }
    return value;
  }

  private static String host(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    try {
      String host = URI.create(value).getHost();
      return host == null ? null : host.toLowerCase(Locale.ROOT);
    } catch (RuntimeException e) {
      return null;
    }
  }

  private static String origin(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    try {
      URI uri = URI.create(value);
      if (uri.getHost() == null) {
        return null;
      }
      int port = uri.getPort();
      return (uri.getScheme() + "://" + uri.getHost() + (port < 0 ? "" : ":" + port))
          .toLowerCase(Locale.ROOT);
    } catch (RuntimeException e) {
      return null;
    }
  }

  private static String normalizeOrigin(String value) {
    String normalized = origin(value);
    if (normalized == null) {
      throw new IllegalArgumentException("Untrusted MCP origin");
    }
    return normalized;
  }

  private static String first(Map<String, List<String>> headers, String name) {
    for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
      if (entry.getKey().equalsIgnoreCase(name) && entry.getValue() != null && !entry.getValue().isEmpty()) {
        return entry.getValue().getFirst();
      }
    }
    return null;
  }
}
