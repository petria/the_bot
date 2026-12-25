package org.freakz.web.mcp;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.freakz.web.channels.ChannelAccessService;
import org.freakz.web.livechannels.LiveChannelCatalogService;
import org.freakz.web.livechannels.LiveChannelCatalogService.LiveChannelCatalogItem;
import org.freakz.web.media.MediaUploadService;
import org.freakz.web.security.BotUserPrincipal;
import org.springframework.stereotype.Service;

@Service
public class McpMediaService {

  private final MediaUploadService uploads;
  private final LiveChannelCatalogService channels;
  private final ChannelAccessService access;

  public McpMediaService(MediaUploadService uploads, LiveChannelCatalogService channels,
      ChannelAccessService access) {
    this.uploads = uploads;
    this.channels = channels;
    this.access = access;
  }

  public TextResult createText(Map<String, Object> args, McpAgent agent) {
    if (!agent.hasScope(McpTokenScope.COMMAND)) {
      throw new SecurityException("MCP COMMAND scope is required");
    }
    String filename = argument(args, "filename", true);
    String text = argument(args, "text", true);
    String alias = argument(args, "announceToChannel", false).trim();
    String caption = argument(args, "caption", false);
    BotUserPrincipal principal = new BotUserPrincipal(null, McpTokenService.AGENT_USERNAME,
        "", "MCP Agent", null, null, null, null, null, agent.permissions(), List.of());
    LiveChannelCatalogItem channel = null;
    if (!alias.isEmpty()) {
      channel = channels.findPublicChannel(alias)
          .orElseThrow(() -> new IllegalArgumentException("The selected channel is unavailable"));
      access.requireSend(principal, channel.connectionType(), channel.echoToAlias());
    }
    var result = uploads.storeTextAndAnnounce(principal, channel, filename, text, caption);
    return new TextResult(result.url(), result.expiresAt(), result.announcement(),
        channel == null ? null : channel.echoToAlias());
  }

  private String argument(Map<String, Object> args, String key, boolean required) {
    Object value = args.get(key);
    if (value == null && !required) {
      return "";
    }
    if (!(value instanceof String text) || (required && text.isEmpty())) {
      throw new IllegalArgumentException("Invalid string argument: " + key);
    }
    return text;
  }

  public record TextResult(String url, Instant expiresAt, String announcement, String announceToChannel) {}
}
