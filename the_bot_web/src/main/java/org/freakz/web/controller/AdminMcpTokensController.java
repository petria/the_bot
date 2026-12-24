package org.freakz.web.controller;

import org.freakz.web.mcp.McpTokenInfo;
import org.freakz.web.mcp.McpTokenRecord;
import org.freakz.web.mcp.McpTokenScope;
import org.freakz.web.mcp.McpTokenService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/api/web/admin/mcp-tokens")
public class AdminMcpTokensController {

  private final McpTokenService tokenService;

  public AdminMcpTokensController(McpTokenService tokenService) {
    this.tokenService = tokenService;
  }

  @GetMapping
  public List<McpTokenInfo> list() {
    return tokenService.list();
  }

  @PostMapping
  public CreatedTokenResponse create(@RequestBody CreateRequest request) {
    McpTokenService.CreatedToken created = request.fullControl()
        ? tokenService.createFullControl(request.name())
        : tokenService.create(request.name(), request.scopes());
    return createdResponse(created);
  }

  @PostMapping("/{id}/rotate")
  public CreatedTokenResponse rotate(@PathVariable String id) {
    return createdResponse(tokenService.rotate(id));
  }

  @DeleteMapping("/{id}")
  public McpTokenInfo revoke(@PathVariable String id) {
    McpTokenRecord record = tokenService.revoke(id);
    return McpTokenInfo.from(record);
  }

  private CreatedTokenResponse createdResponse(McpTokenService.CreatedToken created) {
    return new CreatedTokenResponse(McpTokenInfo.from(created.record()), created.rawToken());
  }

  @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
  @ResponseStatus(HttpStatus.BAD_REQUEST)
  public ErrorResponse badRequest(RuntimeException e) {
    return new ErrorResponse(e.getMessage());
  }

  public record CreateRequest(String name, Set<McpTokenScope> scopes, boolean fullControl) {
  }

  public record CreatedTokenResponse(McpTokenInfo token, String rawToken) {
  }

  public record ErrorResponse(String message) {
  }
}
