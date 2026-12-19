package ru.fastfood.analytics.application;

import java.time.OffsetDateTime;

public record SyncStatusView(
		boolean clickhouseAvailable,
		int pendingCount,
		int failedCount,
		int sentCount,
		OffsetDateTime lastSuccessAt,
		int targetLagSeconds,
		boolean lagGuarantee,
		boolean reconciliationInProgress) {
}
