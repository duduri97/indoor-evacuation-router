package io.github.duduri97.evacuation.routing;

public class UnknownIdException extends IllegalArgumentException {

	public UnknownIdException(String type, String id) {
		super("Unknown " + type + " id: " + id);
	}
}
