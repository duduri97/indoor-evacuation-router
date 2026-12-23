package io.github.duduri97.evacuation.sign;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import io.github.duduri97.evacuation.sign.SignDispatcher.Outcome;

@Timeout(10)
class SignDispatcherTest {

	private static final SignProperties FAST = new SignProperties(Duration.ofMillis(80), 3, Duration.ofMillis(5),
			Duration.ofMillis(1));

	@Test
	void sendsAllSignsAtTheSameTime() throws Exception {
		// Every send waits until all 24 have started, so sending one by one could never finish.
		var allStarted = new CountDownLatch(24);
		var dispatcher = new SignDispatcher(command -> {
			allStarted.countDown();
			allStarted.await();
		}, new SignProperties(Duration.ofSeconds(5), 1, Duration.ZERO, Duration.ZERO));

		var deliveries = dispatcher.dispatch(1, commands(24, 1)).get(5, TimeUnit.SECONDS);

		assertThat(deliveries).hasSize(24).allMatch(d -> d.outcome() == Outcome.DELIVERED);
	}

	@Test
	void retriesAfterErrorsAndTimeouts() throws Exception {
		var attempts = new ConcurrentHashMap<String, AtomicInteger>();
		var dispatcher = new SignDispatcher(command -> {
			int attempt = attempts.computeIfAbsent(command.signId(), id -> new AtomicInteger()).incrementAndGet();
			if (command.signId().equals("s0") && attempt == 1) {
				throw new IllegalStateException("connection refused");
			}
			if (command.signId().equals("s1") && attempt == 1) {
				Thread.sleep(5_000);
			}
			if (command.signId().equals("s2")) {
				throw new IllegalStateException("switched off");
			}
		}, FAST);

		var deliveries = dispatcher.dispatch(1, commands(4, 1)).get(5, TimeUnit.SECONDS);

		assertThat(deliveries).extracting(SignDispatcher.Delivery::outcome)
			.containsExactly(Outcome.DELIVERED, Outcome.DELIVERED, Outcome.FAILED, Outcome.DELIVERED);
		assertThat(attempts.get("s0")).hasValue(2);
		assertThat(attempts.get("s1")).hasValue(2);
		assertThat(attempts.get("s2")).hasValue(3);
	}

	@Test
	void stopsRetryingOnceANewerPlanExists() throws Exception {
		var firstAttempt = new CountDownLatch(1);
		var newerPlan = new CountDownLatch(1);
		var dispatcher = new SignDispatcher(command -> {
			if (command.revision() == 1) {
				firstAttempt.countDown();
				newerPlan.await();
				throw new IllegalStateException("no answer");
			}
		}, new SignProperties(Duration.ofSeconds(5), 3, Duration.ZERO, Duration.ZERO));

		var old = dispatcher.dispatch(1, commands(1, 1));
		firstAttempt.await();
		var fresh = dispatcher.dispatch(2, commands(1, 2));
		newerPlan.countDown();

		assertThat(old.get(5, TimeUnit.SECONDS)).extracting(SignDispatcher.Delivery::outcome)
			.containsExactly(Outcome.SUPERSEDED);
		assertThat(fresh.get(5, TimeUnit.SECONDS)).extracting(SignDispatcher.Delivery::outcome)
			.containsExactly(Outcome.DELIVERED);
	}

	@Test
	void knowsWhichSignsStillNeedTheCommand() throws Exception {
		var broken = new java.util.concurrent.atomic.AtomicBoolean(true);
		var dispatcher = new SignDispatcher(command -> {
			if (command.signId().equals("s1") && broken.get()) {
				throw new IllegalStateException("switched off");
			}
		}, FAST);
		var commands = commands(2, 7);
		assertThat(commands).allMatch(dispatcher::isMissing);

		dispatcher.dispatch(7, commands).get(5, TimeUnit.SECONDS);
		assertThat(commands).extracting(dispatcher::isMissing).containsExactly(false, true);

		broken.set(false);
		dispatcher.dispatch(7, commands.subList(1, 2)).get(5, TimeUnit.SECONDS);
		assertThat(commands).noneMatch(dispatcher::isMissing);
		assertThat(commands(2, 8)).allMatch(dispatcher::isMissing);
	}

	@Test
	void aLateOldCommandDoesNotOverwriteANewerOne() throws Exception {
		var gateway = new SimulatedSignGateway(FAST);

		gateway.send(new SignCommand("s0", SignDirection.LEFT, 2));
		gateway.send(new SignCommand("s0", SignDirection.RIGHT, 1));

		assertThat(gateway.shown("s0")).get().extracting(SignCommand::direction).isEqualTo(SignDirection.LEFT);
	}

	private static List<SignCommand> commands(int count, long revision) {
		return IntStream.range(0, count).mapToObj(i -> new SignCommand("s" + i, SignDirection.RIGHT, revision)).toList();
	}
}
