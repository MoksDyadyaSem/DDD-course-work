package ru.fastfood.config;

import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
		"fastfood.clickhouse.enabled=true",
		"fastfood.clickhouse.url=http://127.0.0.1:1",
		"fastfood.clickhouse.connect-timeout-ms=400",
		"fastfood.clickhouse.socket-timeout-ms=400"
})
class ClickHouseUnavailableStartupTest {

	@Autowired
	private ClickHouseAccess clickHouseAccess;

	@Test
	void contextStartsWhenClickHouseIsUnreachable() {
		assertThrows(ClickHouseUnavailableException.class, clickHouseAccess::ping);
	}

}
