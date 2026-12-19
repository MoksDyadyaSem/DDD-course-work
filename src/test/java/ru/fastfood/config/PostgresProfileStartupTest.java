package ru.fastfood.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

class PostgresProfileStartupTest {

	private static final String MASK_SOURCE = "testMaskedDatabaseUrl";
	private static final String LOWER_SOURCE = "testLowerPriorityDatabaseUrl";
	private static final String FAIL_CLOSED =
			"Profile postgres requires JDBC_URL or DATABASE_URL. Refusing to start without a real PostgreSQL URL.";

	@Test
	void postgresProfileWithoutDatabaseUrlFailsClosed() {
		StandardEnvironment environment = environmentWithMaskedDatabaseUrls(null);
		IllegalStateException error = assertThrows(IllegalStateException.class,
				() -> new PostgresEnvironmentPostProcessor().postProcessEnvironment(environment, new SpringApplication()));
		assertEquals(FAIL_CLOSED, error.getMessage());
		assertTrue(environment.getProperty("JDBC_URL").isBlank());
		assertTrue(environment.getProperty("jdbc_url").isBlank());
		assertTrue(environment.getProperty("DATABASE_URL").isBlank());
		assertTrue(environment.getProperty("database_url").isBlank());
	}

	@Test
	void maskedEmptyUrlsHideLowerPriorityDatabaseUrl() {
		StandardEnvironment environment = environmentWithMaskedDatabaseUrls(
				"jdbc:postgresql://db.example.invalid:5432/fastfood");
		IllegalStateException error = assertThrows(IllegalStateException.class,
				() -> new PostgresEnvironmentPostProcessor().postProcessEnvironment(environment, new SpringApplication()));
		assertEquals(FAIL_CLOSED, error.getMessage());
		assertTrue(environment.getProperty("JDBC_URL").isBlank());
		assertTrue(environment.getProperty("DATABASE_URL").isBlank());
	}

	private static StandardEnvironment environmentWithMaskedDatabaseUrls(String hiddenJdbcUrl) {
		StandardEnvironment environment = new StandardEnvironment();
		if (hiddenJdbcUrl != null) {
			Map<String, Object> lower = new HashMap<>();
			lower.put("JDBC_URL", hiddenJdbcUrl);
			lower.put("jdbc_url", hiddenJdbcUrl);
			lower.put("DATABASE_URL", hiddenJdbcUrl);
			lower.put("database_url", hiddenJdbcUrl);
			environment.getPropertySources().addFirst(new MapPropertySource(LOWER_SOURCE, lower));
		}
		Map<String, Object> mask = new HashMap<>();
		mask.put("JDBC_URL", "");
		mask.put("jdbc_url", "");
		mask.put("DATABASE_URL", "");
		mask.put("database_url", "");
		environment.getPropertySources().addFirst(new MapPropertySource(MASK_SOURCE, mask));
		environment.addActiveProfile("postgres");
		return environment;
	}

}
