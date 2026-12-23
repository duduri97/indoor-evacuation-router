package io.github.duduri97.evacuation.sign;

import io.github.duduri97.evacuation.building.Building.Node;

/** What a guidance sign shows, as seen by the person reading it. */
public enum SignDirection {

	FORWARD, RIGHT, BACK, LEFT, UP, DOWN, NO_ROUTE;

	private static final SignDirection[] CLOCKWISE = { FORWARD, RIGHT, BACK, LEFT };

	/** @param facing compass direction the reader looks in, in degrees (0 = north, 90 = east) */
	public static SignDirection between(Node from, Node to, double elevationChange, int facing) {
		if (elevationChange != 0) {
			return elevationChange > 0 ? UP : DOWN;
		}
		double bearing = Math.toDegrees(Math.atan2(to.x() - from.x(), to.y() - from.y()));
		double relative = ((bearing - facing) % 360 + 360) % 360;
		return CLOCKWISE[(int) Math.round(relative / 90) % 4];
	}
}
