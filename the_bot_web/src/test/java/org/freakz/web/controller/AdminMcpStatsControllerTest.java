package org.freakz.web.controller;

import io.micrometer.core.instrument.MeterRegistry;
import org.freakz.common.users.BotPermission;
import org.freakz.web.mcp.McpStatsService;
import org.freakz.web.security.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AdminMcpStatsController.class)
@Import(SecurityConfig.class)
class AdminMcpStatsControllerTest {
  @Autowired MockMvc mvc;
  @MockitoBean McpStatsService stats;
  @MockitoBean MeterRegistry registry;

  @Test
  void allowsAdminsOnlyAndRejectsInvalidRange() throws Exception {
    String url = "/api/web/admin/mcp-stats";
    when(stats.snapshot("24h")).thenReturn(new McpStatsService.Snapshot("24h", "2026-12-26T12:00:00Z", 0,
        new McpStatsService.Totals(0, 0, 0), List.of(), List.of(), List.of()));
    when(stats.snapshot("all")).thenThrow(new IllegalArgumentException("bad range"));

    mvc.perform(get(url)).andExpect(status().isUnauthorized());
    mvc.perform(get(url).with(user("user").authorities(() -> BotPermission.WEB_USER)))
        .andExpect(status().isForbidden());
    mvc.perform(get(url).with(user("admin").authorities(() -> BotPermission.WEB_ADMIN)))
        .andExpect(status().isOk()).andExpect(jsonPath("$.range").value("24h"));
    mvc.perform(get(url).param("range", "all").with(user("admin").authorities(() -> BotPermission.WEB_ADMIN)))
        .andExpect(status().isBadRequest());
  }
}
