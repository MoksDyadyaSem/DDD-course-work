package ru.fastfood.analytics.adapter.in.scheduling;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import ru.fastfood.analytics.port.in.AnalyticsSyncPort;

@Component
public class AnalyticsOutboxWorker {

	private static final Logger log = LoggerFactory.getLogger(AnalyticsOutboxWorker.class);

	private final AnalyticsSyncPort syncHandler;

	public AnalyticsOutboxWorker(AnalyticsSyncPort syncHandler) {
		this.syncHandler = syncHandler;
	}

	@Scheduled(fixedDelayString = "${fastfood.analytics.poll-interval-ms:1000}")
	public void poll() {
		try {
			syncHandler.deliverScheduled();
		}
		catch (RuntimeException ex) {
			log.warn("Analytics worker cycle skipped: {}", ex.getClass().getSimpleName());
		}
	}

	@Scheduled(fixedDelayString = "${fastfood.analytics.poll-interval-ms:1000}")
	public void pollReconciliation() {
		try {
			syncHandler.reconcileScheduled();
		}
		catch (RuntimeException ex) {
			log.warn("Analytics reconciliation cycle skipped: {}", ex.getClass().getSimpleName());
		}
	}

}
