package ru.fastfood.analytics;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
		"fastfood.clickhouse.enabled=true",
		"fastfood.clickhouse.url=http://127.0.0.1:1",
		"fastfood.analytics.poll-interval-ms=3600000"
})
@AutoConfigureMockMvc
class AnalyticsClickHouseOutageApiTest {

	@Autowired
	private MockMvc mockMvc;

	@Test
	void reportReturnsHonest503WhenClickHouseIsUnreachable() throws Exception {
		mockMvc.perform(get("/api/analytics/completed-orders")
				.param("from", "2026-12-01")
				.param("to", "2026-12-19"))
				.andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.code").value("ANALYTICS_UNAVAILABLE"))
				.andExpect(jsonPath("$.completedOrdersAmount").doesNotExist());
	}

	@Test
	void syncStatusStaysReadableFromPostgresWhenClickHouseIsUnreachable() throws Exception {
		mockMvc.perform(get("/api/analytics/sync"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.clickhouseAvailable").value(false))
				.andExpect(jsonPath("$.targetLagSeconds").value(5))
				.andExpect(jsonPath("$.lagGuarantee").value(false));
	}

}
