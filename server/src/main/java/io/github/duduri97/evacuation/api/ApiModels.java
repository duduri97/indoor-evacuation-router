package io.github.duduri97.evacuation.api;

import java.util.List;

import io.github.duduri97.evacuation.sign.SignDirection;

/** JSON shapes of the API. Distances are whole millimetres; {@code null} means there is no way out. */
final class ApiModels {

	private ApiModels() {
	}

	record HazardUpdate(Long expectedRevision, List<String> blockedSpaceIds) {
	}

	record PlanView(long revision, List<String> blockedSpaceIds, List<PlanNode> nodes, List<PlanSign> signs) {
	}

	record PlanNode(String id, Long distanceMm, String nextNodeId) {
	}

	record PlanSign(String id, SignDirection direction) {
	}

	record RouteView(long revision, String from, boolean reachable, boolean startsInHazard, Long distanceMm, String exitId,
			String exitName, List<String> nodeIds) {
	}

	/** {@code shown} is the last command the sign confirmed; it can lag behind {@code planned}. */
	record SignView(String id, SignDirection planned, SignDirection shown, boolean upToDate) {
	}

	record SpaceView(String spaceId) {
	}
}
