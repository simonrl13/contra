package com.contra.api;

import java.util.UUID;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.postgresql.PostgreSQLContainer;

@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

	static final String APP_DB_USER = "contra_app";

	// Same major version as production.
	@Bean
	PostgreSQLContainer postgresContainer() {
		return new PostgreSQLContainer("postgres:16-alpine");
	}

	/**
	 * Two users, as in production. Flyway connects as the container's superuser (the schema owner),
	 * and the app's pool connects as the DML-only role that afterMigrate.sql creates. So every
	 * integration test also proves the app works with only those privileges.
	 *
	 * Not @ServiceConnection: that would point Flyway and the pool at the same user.
	 */
	@Bean
	DynamicPropertyRegistrar databaseProperties(PostgreSQLContainer postgres) {
		String appPassword = UUID.randomUUID().toString(); // throwaway, one per test container
		return registry -> {
			registry.add("spring.datasource.url", postgres::getJdbcUrl);
			registry.add("spring.datasource.username", () -> APP_DB_USER);
			registry.add("spring.datasource.password", () -> appPassword);
			registry.add("spring.flyway.user", postgres::getUsername);
			registry.add("spring.flyway.password", postgres::getPassword);
		};
	}
}
