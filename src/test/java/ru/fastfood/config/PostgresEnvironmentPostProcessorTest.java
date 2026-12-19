package ru.fastfood.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.mock.env.MockEnvironment;

class PostgresEnvironmentPostProcessorTest {

	@Test
	void convertsDatabaseUrlWhenPostgresProfileActive() {
		MockEnvironment environment = new MockEnvironment();
		environment.setActiveProfiles("postgres");
		environment.setProperty("DATABASE_URL", "postgres://app:secret@pg.local:5432/fastfood");
		new PostgresEnvironmentPostProcessor().postProcessEnvironment(environment, new SpringApplication());
		assertEquals("jdbc:postgresql://pg.local:5432/fastfood", environment.getProperty("spring.datasource.url"));
		assertEquals("app", environment.getProperty("spring.datasource.username"));
		assertEquals("secret", environment.getProperty("spring.datasource.password"));
		assertEquals("org.postgresql.Driver", environment.getProperty("spring.datasource.driver-class-name"));
	}

	@Test
	void postgresProfileWithoutUrlFails() {
		MockEnvironment environment = new MockEnvironment();
		environment.setActiveProfiles("postgres");
		assertThrows(IllegalStateException.class,
				() -> new PostgresEnvironmentPostProcessor().postProcessEnvironment(environment, new SpringApplication()));
	}

	@Test
	void defaultProfileLeavesDatasourceUntouched() {
		MockEnvironment environment = new MockEnvironment();
		environment.setProperty("spring.datasource.url", "jdbc:h2:mem:fastfood");
		new PostgresEnvironmentPostProcessor().postProcessEnvironment(environment, new SpringApplication());
		assertEquals("jdbc:h2:mem:fastfood", environment.getProperty("spring.datasource.url"));
	}

}
