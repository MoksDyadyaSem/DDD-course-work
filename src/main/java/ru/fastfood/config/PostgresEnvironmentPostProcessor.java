package ru.fastfood.config;

import java.util.HashMap;
import java.util.Map;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.Profiles;

/**
 * When profile {@code postgres} is active, resolve a real PostgreSQL datasource
 * from environment variables. Never substitutes embedded H2.
 */
public class PostgresEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

	static final String PROPERTY_SOURCE_NAME = "fastfoodPostgresDatasource";

	@Override
	public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
		if (!isPostgresProfile(environment)) {
			return;
		}
		PostgresUrlNormalizer.ResolvedDatasource resolved = PostgresUrlNormalizer.resolve(
				first(environment, "JDBC_URL", "jdbc_url"),
				first(environment, "DATABASE_URL", "database_url"),
				first(environment, "DB_USER", "db_user"),
				first(environment, "DB_PASSWORD", "db_password"));
		Map<String, Object> values = new HashMap<>();
		values.put("FASTFOOD_RESOLVED_JDBC_URL", resolved.jdbcUrl());
		values.put("spring.datasource.url", resolved.jdbcUrl());
		values.put("spring.datasource.driver-class-name", "org.postgresql.Driver");
		if (resolved.username() != null) {
			values.put("FASTFOOD_RESOLVED_DB_USER", resolved.username());
			values.put("spring.datasource.username", resolved.username());
		}
		if (resolved.password() != null) {
			values.put("FASTFOOD_RESOLVED_DB_PASSWORD", resolved.password());
			values.put("spring.datasource.password", resolved.password());
		}
		environment.getPropertySources().addFirst(new MapPropertySource(PROPERTY_SOURCE_NAME, values));
	}

	static boolean isPostgresProfile(ConfigurableEnvironment environment) {
		if (environment.acceptsProfiles(Profiles.of("postgres"))) {
			return true;
		}
		String active = first(environment, "spring.profiles.active", "SPRING_PROFILES_ACTIVE");
		if (active == null) {
			return false;
		}
		for (String profile : active.split(",")) {
			if ("postgres".equals(profile.trim())) {
				return true;
			}
		}
		return false;
	}

	private static String first(ConfigurableEnvironment environment, String... keys) {
		for (String key : keys) {
			String value = environment.getProperty(key);
			if (value != null && !value.isBlank()) {
				return value;
			}
		}
		return null;
	}

	@Override
	public int getOrder() {
		return Ordered.LOWEST_PRECEDENCE;
	}

}
