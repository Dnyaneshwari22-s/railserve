package com.railserve.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import java.util.concurrent.TimeUnit;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.cache.transaction.TransactionAwareCacheManagerProxy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Cache and OpenAPI configuration. */
@Configuration @EnableCaching
@OpenAPIDefinition(info = @Info(title = "RailServe API", version = "1.0",
    description = "Railway passenger services (demo). Use POST /api/auth/login, then press Authorize and paste the token."),
    security = @SecurityRequirement(name = "bearer"))
@SecurityScheme(name = "bearer", type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
public class AppConfig {

    /** Transaction-aware: an eviction requested inside a transaction happens only after it COMMITS, so no stale re-population in between. */
    @Bean
    CacheManager cacheManager() {
        var manager = new CaffeineCacheManager("products");
        manager.setCaffeine(Caffeine.newBuilder().expireAfterWrite(30, TimeUnit.SECONDS).maximumSize(100)); // TTL bounds staleness across instances
        return new TransactionAwareCacheManagerProxy(manager);
    }
}
