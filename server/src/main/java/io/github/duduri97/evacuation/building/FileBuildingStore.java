package io.github.duduri97.evacuation.building;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

@Repository
@Profile("!postgis")
public class FileBuildingStore implements BuildingStore {

	private final Building building = SampleBuilding.load();

	@Override
	public Building building() {
		return building;
	}

	@Override
	public Optional<String> spaceAt(String floorId, double easting, double northing) {
		double x = easting - building.crs().originEasting();
		double y = northing - building.crs().originNorthing();
		// A point on a shared wall belongs to both sides; the smaller space wins, then file order.
		return building.spaces().stream()
			.filter(space -> space.floor().equals(floorId) && covers(space.polygon(), x, y))
			.min(Comparator.comparingDouble(space -> area(space.polygon())))
			.map(Building.Space::id);
	}

	private static boolean covers(List<List<Double>> ring, double x, double y) {
		boolean inside = false;
		for (int i = 0, j = ring.size() - 1; i < ring.size(); j = i++) {
			double ax = ring.get(j).get(0), ay = ring.get(j).get(1);
			double bx = ring.get(i).get(0), by = ring.get(i).get(1);
			double cross = (bx - ax) * (y - ay) - (by - ay) * (x - ax);
			if (cross == 0 && x >= Math.min(ax, bx) && x <= Math.max(ax, bx) && y >= Math.min(ay, by)
					&& y <= Math.max(ay, by)) {
				return true;
			}
			if ((ay > y) != (by > y) && x < (bx - ax) * (y - ay) / (by - ay) + ax) {
				inside = !inside;
			}
		}
		return inside;
	}

	private static double area(List<List<Double>> ring) {
		double twice = 0;
		for (int i = 0, j = ring.size() - 1; i < ring.size(); j = i++) {
			twice += ring.get(j).get(0) * ring.get(i).get(1) - ring.get(i).get(0) * ring.get(j).get(1);
		}
		return Math.abs(twice) / 2;
	}
}
