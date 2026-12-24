package org.freakz.web.mcp;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public final class McpAgentPrincipal implements UserDetails {

  private final McpAgent agent;
  private final List<GrantedAuthority> authorities;

  public McpAgentPrincipal(McpAgent agent) {
    this.agent = agent;
    this.authorities = List.copyOf(agent.permissions().stream()
        .map(permission -> (GrantedAuthority) new SimpleGrantedAuthority(permission))
        .collect(Collectors.toList()));
  }

  public McpAgent getAgent() {
    return agent;
  }

  @Override
  public String getUsername() {
    return McpTokenService.AGENT_USERNAME;
  }

  @Override
  public String getPassword() {
    return "";
  }

  @Override
  public Collection<? extends GrantedAuthority> getAuthorities() {
    return authorities;
  }

  @Override
  public boolean isAccountNonExpired() {
    return true;
  }

  @Override
  public boolean isAccountNonLocked() {
    return true;
  }

  @Override
  public boolean isCredentialsNonExpired() {
    return true;
  }

  @Override
  public boolean isEnabled() {
    return true;
  }
}
