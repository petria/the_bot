package org.freakz.engine.services.urls.client;

import org.springframework.web.client.RestClient;

import java.net.URI;

public class ImdbMetadataClient {

  private final RestClient restClient;
  private final String apiKey;

  public ImdbMetadataClient(RestClient restClient, String apiKey) {
    this.restClient = restClient;
    this.apiKey = apiKey;
  }

  public ImdbMetadataResponse getMetadata(URI uri) {
    return restClient.get()
        .uri(uri)
        .headers(headers -> {
          if (apiKey != null && !apiKey.isBlank()) {
            headers.setBearerAuth(apiKey);
          }
        })
        .retrieve()
        .body(ImdbMetadataResponse.class);
  }
}
