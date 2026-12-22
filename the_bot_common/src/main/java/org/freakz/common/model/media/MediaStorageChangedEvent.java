package org.freakz.common.model.media;

public record MediaStorageChangedEvent(
    String storageDir,
    String urlMetadataDir,
    Boolean urlMetadataMigration) {
}
