package org.freakz.web.mcp;

import io.modelcontextprotocol.server.transport.ServerTransportSecurityException;
import io.modelcontextprotocol.server.transport.ServerTransportSecurityValidator;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class McpTransportSecurityValidator implements ServerTransportSecurityValidator {

  private final McpRequestValidator validator;

  public McpTransportSecurityValidator(McpRequestValidator validator) {
    this.validator = validator;
  }

  @Override
  public void validateHeaders(Map<String, List<String>> headers) throws ServerTransportSecurityException {
    try {
      validator.validateHeaders(headers);
    } catch (IllegalArgumentException e) {
      throw new ServerTransportSecurityException(403, e.getMessage());
    }
  }
}
