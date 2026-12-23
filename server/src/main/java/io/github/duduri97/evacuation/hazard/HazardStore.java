package io.github.duduri97.evacuation.hazard;

import java.util.List;

public interface HazardStore {

	HazardState current();

	/**
	 * Replaces the whole list, but only if nobody else changed it since {@code expectedRevision}.
	 * @throws StaleRevisionException if the stored revision is a different one
	 */
	HazardState replace(long expectedRevision, List<String> blockedSpaceIds);
}
