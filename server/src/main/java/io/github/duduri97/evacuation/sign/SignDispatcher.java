package io.github.duduri97.evacuation.sign;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;

/** Sends all signs at the same time, so one slow sign does not hold up the others. */
@Component
public class SignDispatcher {

	public enum Outcome {
		DELIVERED, FAILED, SUPERSEDED
	}

	public record Delivery(SignCommand command, Outcome outcome) {
	}

	private static final Logger log = LoggerFactory.getLogger(SignDispatcher.class);

	private final SignGateway gateway;
	private final SignProperties properties;
	private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
	private final AtomicLong latestRevision = new AtomicLong(-1);
	private final Set<SignCommand> sending = ConcurrentHashMap.newKeySet();
	/** Highest revision each sign has confirmed. */
	private final Map<String, Long> confirmed = new ConcurrentHashMap<>();

	public SignDispatcher(SignGateway gateway, SignProperties properties) {
		this.gateway = gateway;
		this.properties = properties;
	}

	/** Returns at once. The future completes when every sign is delivered, failed or superseded. */
	public CompletableFuture<List<Delivery>> dispatch(long revision, List<SignCommand> commands) {
		latestRevision.accumulateAndGet(revision, Math::max);
		sending.addAll(commands);
		var deliveries = commands.stream()
			.map(command -> CompletableFuture.supplyAsync(() -> deliver(command), executor))
			.toList();
		return CompletableFuture.allOf(deliveries.toArray(CompletableFuture[]::new))
			.thenApply(done -> deliveries.stream().map(CompletableFuture::join).toList());
	}

	/** True when the sign neither confirmed this command nor is being sent it right now. */
	public boolean isMissing(SignCommand command) {
		return !sending.contains(command) && confirmed.getOrDefault(command.signId(), -1L) < command.revision();
	}

	private Delivery deliver(SignCommand command) {
		try {
			Delivery delivery = tryToDeliver(command);
			if (delivery.outcome() == Outcome.DELIVERED) {
				confirmed.merge(command.signId(), command.revision(), Math::max);
			}
			return delivery;
		}
		finally {
			sending.remove(command);
		}
	}

	private Delivery tryToDeliver(SignCommand command) {
		for (int attempt = 1; attempt <= properties.maxAttempts(); attempt++) {
			if (command.revision() < latestRevision.get()) {
				return new Delivery(command, Outcome.SUPERSEDED);
			}
			if (attemptSend(command)) {
				return new Delivery(command, Outcome.DELIVERED);
			}
			if (attempt < properties.maxAttempts() && !pause()) {
				break;
			}
		}
		log.warn("Sign {} did not confirm {} (revision {})", command.signId(), command.direction(), command.revision());
		return new Delivery(command, Outcome.FAILED);
	}

	private boolean attemptSend(SignCommand command) {
		Future<?> sending = executor.submit(() -> {
			gateway.send(command);
			return null;
		});
		try {
			sending.get(properties.attemptTimeout().toMillis(), TimeUnit.MILLISECONDS);
			return true;
		}
		catch (TimeoutException | ExecutionException e) {
			sending.cancel(true);
			return false;
		}
		catch (InterruptedException e) {
			sending.cancel(true);
			Thread.currentThread().interrupt();
			return false;
		}
	}

	private boolean pause() {
		try {
			Thread.sleep(properties.retryDelay());
			return true;
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		}
	}

	@PreDestroy
	void stop() {
		executor.shutdownNow();
	}
}
