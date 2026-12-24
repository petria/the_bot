package org.freakz.web.mcp;

public enum McpTokenScope {
  READ,
  COMMAND,
  ADMIN;

  public boolean includes(McpTokenScope required) {
    if (required == null) {
      return false;
    }
    if (this == ADMIN) {
      return true;
    }
    if (this == COMMAND) {
      return required == READ || required == COMMAND;
    }
    return this == required;
  }
}
