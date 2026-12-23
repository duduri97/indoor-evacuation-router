package io.github.duduri97.evacuation.hazard;

public class StaleRevisionException extends RuntimeException {

	private final HazardState current;

	public StaleRevisionException(long expectedRevision, HazardState current) {
		super("Expected revision " + expectedRevision + ", but the current one is " + current.revision());
		this.current = current;
	}

	public HazardState current() {
		return current;
	}
}
