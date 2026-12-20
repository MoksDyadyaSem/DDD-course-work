package ru.fastfood.analytics.port.in;

public interface AnalyticsSyncPort {

	SyncStatusView status();

	SyncStatusView retry();

	void deliverScheduled();

	void reconcileScheduled();

}
