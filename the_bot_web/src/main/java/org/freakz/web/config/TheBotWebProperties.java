package org.freakz.web.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "the-bot-web")
public class TheBotWebProperties {

  private String usersFile = "runtime/data/users.json";
  private String ircClaimTokensFile = "runtime/data/irc-claim-tokens.json";
  private String botIoBaseUrl = "http://localhost:8090";
  private String botEngineBaseUrl = "http://localhost:8100";
  private boolean dockerStatusEnabled = false;
  private String dockerHost = "unix:///var/run/docker.sock";
  private String botWebContainerName = "bot-web";
  private String botIoContainerName = "bot-io";
  private String botEngineContainerName = "bot-engine";
  private String botWhatsappContainerName = "bot-whatsapp";
  private String internalApiToken = "";
  private String mobileAuthFile = "runtime/data/mobile-auth.json";
  private String mobileNotificationsFile = "runtime/data/mobile-notifications.json";
  private long mobileAccessTokenSeconds = 900;
  private long mobileRefreshTokenDays = 30;
  private boolean mobileFcmEnabled = false;
  private String mobileFcmCredentialsFile = "";
  private String mcpTokensFile = "runtime/data/mcp-tokens.json";
  private String mcpAuditFile = "runtime/data/mcp-audit.jsonl";
  private String mcpActionsFile = "runtime/data/mcp-actions.json";
  private long mcpTokenTtlDays = 30;
  private String mcpAllowedOrigins = "";
  private String mcpAllowedHosts = "";

  public String getUsersFile() {
    return usersFile;
  }

  public void setUsersFile(String usersFile) {
    this.usersFile = usersFile;
  }

  public String getIrcClaimTokensFile() {
    return ircClaimTokensFile;
  }

  public void setIrcClaimTokensFile(String ircClaimTokensFile) {
    this.ircClaimTokensFile = ircClaimTokensFile;
  }

  public String getBotIoBaseUrl() {
    return botIoBaseUrl;
  }

  public void setBotIoBaseUrl(String botIoBaseUrl) {
    this.botIoBaseUrl = botIoBaseUrl;
  }

  public String getBotEngineBaseUrl() {
    return botEngineBaseUrl;
  }

  public void setBotEngineBaseUrl(String botEngineBaseUrl) {
    this.botEngineBaseUrl = botEngineBaseUrl;
  }

  public boolean isDockerStatusEnabled() {
    return dockerStatusEnabled;
  }

  public void setDockerStatusEnabled(boolean dockerStatusEnabled) {
    this.dockerStatusEnabled = dockerStatusEnabled;
  }

  public String getDockerHost() {
    return dockerHost;
  }

  public void setDockerHost(String dockerHost) {
    this.dockerHost = dockerHost;
  }

  public String getBotWebContainerName() {
    return botWebContainerName;
  }

  public void setBotWebContainerName(String botWebContainerName) {
    this.botWebContainerName = botWebContainerName;
  }

  public String getBotIoContainerName() {
    return botIoContainerName;
  }

  public void setBotIoContainerName(String botIoContainerName) {
    this.botIoContainerName = botIoContainerName;
  }

  public String getBotEngineContainerName() {
    return botEngineContainerName;
  }

  public void setBotEngineContainerName(String botEngineContainerName) {
    this.botEngineContainerName = botEngineContainerName;
  }

  public String getBotWhatsappContainerName() {
    return botWhatsappContainerName;
  }

  public void setBotWhatsappContainerName(String botWhatsappContainerName) {
    this.botWhatsappContainerName = botWhatsappContainerName;
  }

  public String getInternalApiToken() {
    return internalApiToken;
  }

  public void setInternalApiToken(String internalApiToken) {
    this.internalApiToken = internalApiToken;
  }

  public String getMobileAuthFile() { return mobileAuthFile; }
  public void setMobileAuthFile(String mobileAuthFile) { this.mobileAuthFile = mobileAuthFile; }
  public String getMobileNotificationsFile() { return mobileNotificationsFile; }
  public void setMobileNotificationsFile(String mobileNotificationsFile) { this.mobileNotificationsFile = mobileNotificationsFile; }
  public long getMobileAccessTokenSeconds() { return mobileAccessTokenSeconds; }
  public void setMobileAccessTokenSeconds(long mobileAccessTokenSeconds) { this.mobileAccessTokenSeconds = mobileAccessTokenSeconds; }
  public long getMobileRefreshTokenDays() { return mobileRefreshTokenDays; }
  public void setMobileRefreshTokenDays(long mobileRefreshTokenDays) { this.mobileRefreshTokenDays = mobileRefreshTokenDays; }
  public boolean isMobileFcmEnabled() { return mobileFcmEnabled; }
  public void setMobileFcmEnabled(boolean mobileFcmEnabled) { this.mobileFcmEnabled = mobileFcmEnabled; }
  public String getMobileFcmCredentialsFile() { return mobileFcmCredentialsFile; }
  public void setMobileFcmCredentialsFile(String mobileFcmCredentialsFile) { this.mobileFcmCredentialsFile = mobileFcmCredentialsFile; }
  public String getMcpTokensFile() { return mcpTokensFile; }
  public void setMcpTokensFile(String mcpTokensFile) { this.mcpTokensFile = mcpTokensFile; }
  public String getMcpAuditFile() { return mcpAuditFile; }
  public void setMcpAuditFile(String mcpAuditFile) { this.mcpAuditFile = mcpAuditFile; }
  public String getMcpActionsFile() { return mcpActionsFile; }
  public void setMcpActionsFile(String mcpActionsFile) { this.mcpActionsFile = mcpActionsFile; }
  public long getMcpTokenTtlDays() { return mcpTokenTtlDays; }
  public void setMcpTokenTtlDays(long mcpTokenTtlDays) { this.mcpTokenTtlDays = mcpTokenTtlDays; }
  public String getMcpAllowedOrigins() { return mcpAllowedOrigins; }
  public void setMcpAllowedOrigins(String mcpAllowedOrigins) { this.mcpAllowedOrigins = mcpAllowedOrigins; }
  public String getMcpAllowedHosts() { return mcpAllowedHosts; }
  public void setMcpAllowedHosts(String mcpAllowedHosts) { this.mcpAllowedHosts = mcpAllowedHosts; }
}
