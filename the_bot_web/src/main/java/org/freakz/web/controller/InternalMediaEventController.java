package org.freakz.web.controller;

import org.freakz.common.model.media.MediaStorageChangedEvent;
import org.freakz.web.media.MediaMetadataService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/internal/media")
public class InternalMediaEventController {

  private final MediaMetadataService metadataService;

  public InternalMediaEventController(MediaMetadataService metadataService) {
    this.metadataService = metadataService;
  }

  @PostMapping("/events")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void publish(@RequestBody MediaStorageChangedEvent event) {
    if (event == null || event.storageDir() == null || event.storageDir().isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Storage directory is required");
    }
    metadataService.invalidate();
  }
}
