package io.github.duduri97.evacuation.sign;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("evacuation.signs")
public record SignProperties(Duration attemptTimeout, int maxAttempts, Duration retryDelay, Duration simulatedLatency) {

	public SignProperties {
		if (maxAttempts < 1) {
			throw new IllegalArgumentException("evacuation.signs.max-attempts must be 1 or more");
		}
	}
}
