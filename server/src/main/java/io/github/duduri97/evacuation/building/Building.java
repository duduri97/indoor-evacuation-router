package io.github.duduri97.evacuation.building;

import java.util.List;

/**
 * A building in local metres. Adding {@link Crs#originEasting} / {@link Crs#originNorthing}
 * to a local point gives its EPSG:5186 position.
 */
public record Building(String name, String notice, Crs crs, Size size, List<Floor> floors, List<Space> spaces,
		List<Node> nodes, List<Link> links, List<Exit> exits, List<Sign> signs) {

	public record Crs(int srid, double originEasting, double originNorthing) {
	}

	public record Size(double width, double depth) {
	}

	public record Floor(String id, String name, double elevation, double height) {
	}

	/** {@code polygon} is an open ring: the last corner is not repeated. */
	public record Space(String id, String floor, String name, String kind, List<List<Double>> polygon) {
	}

	public record Node(String id, String floor, String spaceId, double x, double y, String kind) {
	}

	public record Link(String from, String to, int lengthMm, String kind) {
	}

	public record Exit(String id, String nodeId, String name) {
	}

	/** {@code facing} is the compass direction, in degrees, that a person reading the sign looks in. */
	public record Sign(String id, String nodeId, int facing) {
	}
}
