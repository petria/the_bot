package org.freakz.common.model.connectionmanager;

/** Upload announcement from an authenticated internal caller. */
public record SendCapturedMediaAnnouncementRequest(
    String echoToAlias,
    String connectionType,
    String network,
    String username,
    String ircNick,
    String mediaType,
    String caption,
    String publicUrl) {
}
