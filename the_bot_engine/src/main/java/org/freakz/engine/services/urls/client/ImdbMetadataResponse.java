package org.freakz.engine.services.urls.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ImdbMetadataResponse(String title, String description, String author) {
}
