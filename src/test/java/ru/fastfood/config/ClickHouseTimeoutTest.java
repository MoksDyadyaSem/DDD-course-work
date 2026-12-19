package ru.fastfood.config;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

class ClickHouseTimeoutTest {

	@Test
	void stalledLocalEndpointFailsWithinConfiguredTimeout() throws Exception {
		try (ServerSocket server = new ServerSocket()) {
			server.bind(new InetSocketAddress("127.0.0.1", 0));
			ExecutorService executor = Executors.newSingleThreadExecutor();
			executor.submit(() -> acceptAndHold(server));
			try {
				ClickHouseProperties properties = new ClickHouseProperties();
				properties.setEnabled(true);
				properties.setUrl("http://127.0.0.1:" + server.getLocalPort());
				properties.setConnectTimeoutMs(400);
				properties.setSocketTimeoutMs(400);
				ClickHouseAccess access = new ClickHouseAccess(properties);

				long started = System.nanoTime();
				assertThrows(ClickHouseUnavailableException.class, access::ping);
				long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
				assertTrue(elapsedMs < 5000, "ClickHouse timeout was not bounded, elapsedMs=" + elapsedMs);
			}
			finally {
				executor.shutdownNow();
			}
		}
	}

	private static void acceptAndHold(ServerSocket server) {
		try (Socket ignored = server.accept()) {
			TimeUnit.SECONDS.sleep(30);
		}
		catch (IOException | InterruptedException ignored) {
			Thread.currentThread().interrupt();
		}
	}

}
