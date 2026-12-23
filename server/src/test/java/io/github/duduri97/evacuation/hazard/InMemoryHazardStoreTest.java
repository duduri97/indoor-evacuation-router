package io.github.duduri97.evacuation.hazard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

class InMemoryHazardStoreTest extends HazardStoreContract {

	private final HazardStore store = new InMemoryHazardStore();

	@Override
	protected HazardStore store() {
		return store;
	}

	@Test
	void aRevisionFromBeforeARestartIsNotAccepted() throws Exception {
		long seenBeforeRestart = store.replace(store.current().revision(), List.of("F1-S3")).revision();
		Thread.sleep(5);

		var restarted = new InMemoryHazardStore();

		assertThat(restarted.current().revision()).isGreaterThan(seenBeforeRestart);
		assertThatThrownBy(() -> restarted.replace(seenBeforeRestart, List.of())).isInstanceOf(StaleRevisionException.class);
	}
}
