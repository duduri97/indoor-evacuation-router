package io.github.duduri97.evacuation.hazard;

import java.time.Instant;
import java.util.List;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

@Repository
@Profile("!postgis")
public class InMemoryHazardStore implements HazardStore {

	/**
	 * Starts from the clock instead of 0. After a restart, numbers handed out earlier are then all too old:
	 * clients get a conflict instead of a match, and signs do not mistake new commands for old ones.
	 */
	private HazardState state = new HazardState(System.currentTimeMillis(), List.of(), Instant.now());

	@Override
	public synchronized HazardState current() {
		return state;
	}

	@Override
	public synchronized HazardState replace(long expectedRevision, List<String> blockedSpaceIds) {
		if (state.revision() != expectedRevision) {
			throw new StaleRevisionException(expectedRevision, state);
		}
		state = new HazardState(expectedRevision + 1, blockedSpaceIds, Instant.now());
		return state;
	}
}
