package io.github.duduri97.evacuation.hazard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;

/** Both stores must pass these. */
public abstract class HazardStoreContract {

	protected abstract HazardStore store();

	@Test
	void replacesTheListAndRaisesTheRevisionByOne() {
		long before = store().current().revision();

		HazardState saved = store().replace(before, List.of("F1-S3", "F1-HALL", "F1-S3"));

		assertThat(saved.revision()).isEqualTo(before + 1);
		assertThat(saved.blockedSpaceIds()).containsExactly("F1-HALL", "F1-S3");
		assertThat(store().current()).isEqualTo(saved);
		assertThat(store().replace(before + 1, List.of()).blockedSpaceIds()).isEmpty();
	}

	@Test
	void anOldRevisionChangesNothing() {
		long before = store().current().revision();
		HazardState saved = store().replace(before, List.of("F2-HALL"));

		assertThatThrownBy(() -> store().replace(before, List.of("F3-HALL")))
			.isInstanceOfSatisfying(StaleRevisionException.class, e -> assertThat(e.current()).isEqualTo(saved));
		assertThat(store().current()).isEqualTo(saved);
	}

	@Test
	void onlyOneOfManySimultaneousUpdatesWins() throws Exception {
		long before = store().current().revision();
		var spaces = List.of("F1-S1", "F1-S2", "F1-S3", "F1-S4", "F1-S5", "F1-N1", "F1-N2", "F1-N3");
		var start = new CountDownLatch(1);
		var results = new ArrayList<Future<HazardState>>();
		try (var executor = Executors.newFixedThreadPool(spaces.size())) {
			for (String space : spaces) {
				results.add(executor.submit(() -> {
					start.await();
					try {
						return store().replace(before, List.of(space));
					}
					catch (StaleRevisionException e) {
						return null;
					}
				}));
			}
			start.countDown();
		}
		var winners = new ArrayList<HazardState>();
		for (var result : results) {
			if (result.get() != null) {
				winners.add(result.get());
			}
		}
		assertThat(winners).hasSize(1);
		assertThat(store().current()).isEqualTo(winners.getFirst());
		assertThat(store().current().revision()).isEqualTo(before + 1);
	}
}
