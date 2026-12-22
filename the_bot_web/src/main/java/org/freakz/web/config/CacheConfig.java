package org.freakz.web.config;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.github.benmanes.caffeine.cache.Caffeine;

@Configuration
@EnableCaching
public class CacheConfig {

  @Bean
  public CacheManager mediaCacheManager(
      @Value("${the.bot.web.media-cache.maximum-size:4}") long maximumSize,
      @Value("${the.bot.web.media-cache.ttl:30s}") Duration ttl) {
    CaffeineCacheManager cacheManager = new CaffeineCacheManager("mediaMetadata", "urlMetadata");
    cacheManager.setCaffeine(Caffeine.newBuilder()
        .maximumSize(maximumSize)
        .expireAfterWrite(ttl));
    return cacheManager;
  }
}
