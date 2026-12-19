package ru.fastfood.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class PostgresUrlNormalizerTest {

	@Test
	void keepsJdbcUrl() {
		PostgresUrlNormalizer.ResolvedDatasource resolved = PostgresUrlNormalizer.resolve(
				"jdbc:postgresql://db.example:5432/fastfood", null, "app", "secret");
		assertEquals("jdbc:postgresql://db.example:5432/fastfood", resolved.jdbcUrl());
		assertEquals("app", resolved.username());
		assertEquals("secret", resolved.password());
	}

	@Test
	void convertsPlatformPostgresUrl() {
		PostgresUrlNormalizer.ResolvedDatasource resolved = PostgresUrlNormalizer.resolve(
				null, "postgres://alice:p%40ss@db.internal:6543/fastfood?sslmode=require", null, null);
		assertEquals("jdbc:postgresql://db.internal:6543/fastfood?sslmode=require", resolved.jdbcUrl());
		assertEquals("alice", resolved.username());
		assertEquals("p@ss", resolved.password());
	}

	@Test
	void dbUserOverridesUrlUser() {
		PostgresUrlNormalizer.ResolvedDatasource resolved = PostgresUrlNormalizer.resolve(
				null, "postgresql://alice:fromurl@localhost/fastfood", "override", "fromenv");
		assertEquals("override", resolved.username());
		assertEquals("fromenv", resolved.password());
	}

	@Test
	void missingUrlFails() {
		assertThrows(IllegalStateException.class, () -> PostgresUrlNormalizer.resolve(null, null, "u", "p"));
	}

}
