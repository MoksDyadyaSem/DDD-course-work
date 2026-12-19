package ru.fastfood.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration
@EnableConfigurationProperties(ClickHouseProperties.class)
public class InfrastructureConfiguration {

	private static final Logger log = LoggerFactory.getLogger(InfrastructureConfiguration.class);

	/**
	 * ClickHouse must not block process start. Operational commands stay available
	 * when analytics is temporarily unreachable; report reads fail later with 503.
	 */
	@Bean
	ApplicationRunner clickHouseStartupCheck(ClickHouseAccess clickHouseAccess, ClickHouseProperties properties) {
		return args -> {
			if (!properties.isEnabled()) {
				return;
			}
			try {
				clickHouseAccess.ping();
			}
			catch (ClickHouseUnavailableException ex) {
				log.warn("ClickHouse is enabled but unavailable at startup; operational commands continue.");
			}
		};
	}

	@Bean
	ApplicationRunner previewDatasourceGuard(Environment environment) {
		return args -> {
			boolean postgres = false;
			for (String profile : environment.getActiveProfiles()) {
				if ("postgres".equals(profile)) {
					postgres = true;
					break;
				}
			}
			String url = environment.getProperty("spring.datasource.url", "");
			if (postgres && url.startsWith("jdbc:h2:")) {
				throw new IllegalStateException(
						"Profile postgres resolved to embedded H2. Refusing to treat the preview database as PostgreSQL.");
			}
		};
	}

}
