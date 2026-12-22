package org.freakz.common.model.engine.system;

import java.nio.file.Path;

public record MediaStorageSettingsResponse(
    Boolean enabled,
    String storageDir,
    String publicUrlPrefix,
    Integer maxFileSizeMb,
    Integer retentionDays,
    Boolean directoryExists,
    Boolean writable,
    String detail,
    String urlMetadataDir,
    Boolean urlMetadataMigration) {

  public MediaStorageSettingsResponse(
      Boolean enabled,
      String storageDir,
      String publicUrlPrefix,
      Integer maxFileSizeMb,
      Integer retentionDays,
      Boolean directoryExists,
      Boolean writable,
      String detail) {
    this(enabled, storageDir, publicUrlPrefix, maxFileSizeMb, retentionDays, directoryExists, writable, detail,
        defaultUrlMetadataDir(storageDir), false);
  }

  private static String defaultUrlMetadataDir(String storageDir) {
    if (storageDir == null || storageDir.isBlank()) {
      return "/runtime/url-metadata";
    }
    String normalized = storageDir.trim().replaceFirst("/+$", "");
    if (normalized.isBlank()) {
      return "/runtime/url-metadata";
    }
    if (normalized.equals("/runtime/media")) {
      return "/runtime/url-metadata";
    }
    return Path.of(normalized).resolve("url-metadata").toString();
  }
}
