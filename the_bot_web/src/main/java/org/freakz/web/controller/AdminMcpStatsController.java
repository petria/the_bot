package org.freakz.web.controller;

import org.freakz.web.mcp.McpStatsService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/web/admin/mcp-stats")
public class AdminMcpStatsController {

  private final McpStatsService statsService;

  public AdminMcpStatsController(McpStatsService statsService) {
    this.statsService = statsService;
  }

  @GetMapping
  public McpStatsService.Snapshot get(@RequestParam(defaultValue = "24h") String range) {
    try {
      return statsService.snapshot(range);
    } catch (IllegalArgumentException e) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage(), e);
    }
  }
}
