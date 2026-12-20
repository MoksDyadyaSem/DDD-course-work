package ru.fastfood.analytics.adapter.in.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import ru.fastfood.analytics.port.in.AnalyticsQueryPort;
import ru.fastfood.analytics.port.in.AnalyticsReportView;
import ru.fastfood.analytics.port.in.AnalyticsSyncPort;
import ru.fastfood.analytics.port.in.SyncStatusView;

@RestController
@RequestMapping("/api/analytics")
public class AnalyticsController {

	private final AnalyticsQueryPort queries;
	private final AnalyticsSyncPort sync;

	public AnalyticsController(AnalyticsQueryPort queries, AnalyticsSyncPort sync) {
		this.queries = queries;
		this.sync = sync;
	}

	@GetMapping("/completed-orders")
	public AnalyticsReportView completedOrders(@RequestParam String from, @RequestParam String to) {
		return queries.completedOrders(from, to);
	}

	@GetMapping("/sync")
	public SyncStatusView syncStatus() {
		return sync.status();
	}

	@PostMapping("/sync/retry")
	public SyncStatusView retry() {
		return sync.retry();
	}

}
