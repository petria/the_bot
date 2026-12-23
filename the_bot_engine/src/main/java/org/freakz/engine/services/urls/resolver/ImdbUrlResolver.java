package org.freakz.engine.services.urls.resolver;

import org.freakz.engine.services.urls.UrlResolution;
import org.freakz.engine.services.urls.UrlResolverProperties;
import org.freakz.engine.services.urls.client.ImdbMetadataClient;
import org.freakz.engine.services.urls.client.ImdbMetadataResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
@Order(75)
public class ImdbUrlResolver implements UrlResolver {

  private static final Logger log = LoggerFactory.getLogger(ImdbUrlResolver.class);
  private static final Pattern TITLE_PATH =
      Pattern.compile("^/title/(tt[0-9]+)(?:/.*)?$", Pattern.CASE_INSENSITIVE);

  private final ImdbMetadataClient client;
  private final UrlResolverProperties properties;

  public ImdbUrlResolver(ImdbMetadataClient client, UrlResolverProperties properties) {
    this.client = client;
    this.properties = properties;
  }

  @Override
  public boolean supports(URI uri) {
    return isConfigured() && titleId(uri) != null;
  }

  @Override
  public Optional<UrlResolution> resolve(URI uri) {
    String titleId = titleId(uri);
    if (titleId == null || !isConfigured()) {
      return Optional.empty();
    }
    try {
      ImdbMetadataResponse response = client.getMetadata(providerUri(titleId));
      if (response == null) {
        return Optional.empty();
      }
      String title = clean(response.title());
      if (title == null) {
        return Optional.empty();
      }
      return Optional.of(new UrlResolution(
          uri,
          "IMDb",
          title,
          clean(response.author()),
          clean(response.description()),
          null,
          null,
          null));
    } catch (RuntimeException ex) {
      log.debug("IMDb metadata provider failed for {}", uri, ex);
      return Optional.empty();
    }
  }

  private boolean isConfigured() {
    String baseUrl = properties.getImdb().getBaseUrl();
    return baseUrl != null && !baseUrl.isBlank();
  }

  private URI providerUri(String titleId) {
    return UriComponentsBuilder.fromUriString(properties.getImdb().getBaseUrl())
        .pathSegment("titles", titleId)
        .build()
        .encode()
        .toUri();
  }

  private String titleId(URI uri) {
    if (uri == null || uri.getHost() == null || uri.getPath() == null) {
      return null;
    }
    String host = uri.getHost().toLowerCase(Locale.ROOT);
    if (!host.equals("imdb.com") && !host.endsWith(".imdb.com")) {
      return null;
    }
    Matcher matcher = TITLE_PATH.matcher(uri.getPath());
    return matcher.matches() ? matcher.group(1).toLowerCase(Locale.ROOT) : null;
  }

  private String clean(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    return value.replaceAll("\\s+", " ").trim();
  }
}
