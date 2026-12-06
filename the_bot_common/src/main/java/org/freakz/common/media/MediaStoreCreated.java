package org.freakz.common.media;

import java.time.Instant;

public record MediaStoreCreated(
    String id,
    String token,
    String shortCode,
    String contentType,
    String originalFileName,
    long sizeBytes,
    Instant expiresAt) {

  public String publicUrl(String publicUrlPrefix) {
    String prefix = publicUrlPrefix == null ? "" : publicUrlPrefix.replaceFirst("/+$", "");
    if (shortCode != null && !shortCode.isBlank()) {
      String base = prefix.endsWith("/media") ? prefix.substring(0, prefix.length() - "/media".length()) : prefix;
      return base + "/m/" + shortCode;
    }
    return prefix + "/" + id + "?token=" + token;
  }
}
