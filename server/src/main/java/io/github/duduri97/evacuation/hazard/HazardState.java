package io.github.duduri97.evacuation.hazard;

import java.time.Instant;
import java.util.List;

/** {@code revision} goes up by one with every accepted change. Space ids are sorted. */
public record HazardState(long revision, List<String> blockedSpaceIds, Instant updatedAt) {

	public HazardState {
		blockedSpaceIds = blockedSpaceIds.stream().distinct().sorted().toList();
	}
}
