package ru.fastfood.analytics.adapter.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import ru.fastfood.analytics.application.AnalyticsQueryHandler;
import ru.fastfood.analytics.application.AnalyticsReportView;
import ru.fastfood.analytics.application.AnalyticsSyncHandler;
import ru.fastfood.analytics.application.SyncStatusView;

@RestController
@RequestMapping("/api/analytics")
public class AnalyticsController {

	private final AnalyticsQueryHandler queries;
	private final AnalyticsSyncHandler sync;

	public AnalyticsController(AnalyticsQueryHandler queries, AnalyticsSyncHandler sync) {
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
