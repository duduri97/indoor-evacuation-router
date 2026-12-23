package io.github.duduri97.evacuation.building;

import java.util.Optional;

public interface BuildingStore {

	Building building();

	/** Finds the space under an EPSG:5186 position, for example where a smoke sensor is installed. */
	Optional<String> spaceAt(String floorId, double easting, double northing);
}
