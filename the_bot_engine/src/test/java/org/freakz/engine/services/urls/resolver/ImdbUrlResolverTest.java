package org.freakz.engine.services.urls.resolver;

import org.freakz.engine.services.urls.UrlResolution;
import org.freakz.engine.services.urls.UrlResolverProperties;
import org.freakz.engine.services.urls.client.ImdbMetadataClient;
import org.freakz.engine.services.urls.client.ImdbMetadataResponse;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.net.URI;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ImdbUrlResolverTest {

  @Test
  void resolvesConfiguredImdbTitle() {
    ImdbMetadataClient client = mock(ImdbMetadataClient.class);
    UrlResolverProperties properties = new UrlResolverProperties();
    properties.getImdb().setBaseUrl("https://metadata.example.test/api");
    properties.getImdb().setApiKey("test-key");
    URI uri = URI.create("https://www.imdb.com/title/tt0903747/");
    when(client.getMetadata(any(URI.class))).thenReturn(
        new ImdbMetadataResponse("  The   Matrix  ", "A description", "An author"));
    ImdbUrlResolver resolver = new ImdbUrlResolver(client, properties);

    Optional<UrlResolution> result = resolver.resolve(uri);

    assertThat(resolver.supports(uri)).isTrue();
    assertThat(result).hasValueSatisfying(resolution -> {
      assertThat(resolution.provider()).isEqualTo("IMDb");
      assertThat(resolution.title()).isEqualTo("The Matrix");
      assertThat(resolution.description()).isEqualTo("A description");
      assertThat(resolution.author()).isEqualTo("An author");
    });
    ArgumentCaptor<URI> providerUri = ArgumentCaptor.forClass(URI.class);
    verify(client).getMetadata(providerUri.capture());
    assertThat(providerUri.getValue().toString())
        .isEqualTo("https://metadata.example.test/api/titles/tt0903747");
  }

  @Test
  void fallsBackWhenProviderIsNotConfigured() {
    ImdbMetadataClient client = mock(ImdbMetadataClient.class);
    ImdbUrlResolver resolver = new ImdbUrlResolver(client, new UrlResolverProperties());
    URI uri = URI.create("https://www.imdb.com/title/tt0903747/");

    assertThat(resolver.supports(uri)).isFalse();
    assertThat(resolver.resolve(uri)).isEmpty();
    verifyNoInteractions(client);
  }

  @Test
  void ignoresNonTitleImdbUrls() {
    ImdbMetadataClient client = mock(ImdbMetadataClient.class);
    UrlResolverProperties properties = new UrlResolverProperties();
    properties.getImdb().setBaseUrl("https://metadata.example.test/api");
    ImdbUrlResolver resolver = new ImdbUrlResolver(client, properties);

    assertThat(resolver.supports(URI.create("https://www.imdb.com/chart/top/"))).isFalse();
    verifyNoInteractions(client);
  }

  @Test
  void returnsEmptyWhenProviderFailsOrTitleIsBlank() {
    ImdbMetadataClient client = mock(ImdbMetadataClient.class);
    UrlResolverProperties properties = new UrlResolverProperties();
    properties.getImdb().setBaseUrl("https://metadata.example.test/api");
    URI uri = URI.create("https://www.imdb.com/title/tt0903747/");
    ImdbUrlResolver resolver = new ImdbUrlResolver(client, properties);
    when(client.getMetadata(any(URI.class))).thenThrow(new RuntimeException("unavailable"));

    assertThat(resolver.resolve(uri)).isEmpty();

    when(client.getMetadata(any(URI.class))).thenReturn(new ImdbMetadataResponse(" ", null, null));
    assertThat(resolver.resolve(uri)).isEmpty();
  }
}
