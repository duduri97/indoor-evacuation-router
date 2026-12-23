package io.github.duduri97.evacuation.sign;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.github.duduri97.evacuation.building.Building.Node;

class SignDirectionTest {

	@ParameterizedTest(name = "facing {0}, next step {1},{2} -> {3}")
	@CsvSource({ "0, 1, 0, RIGHT", "0, -1, 0, LEFT", "0, 0, 1, FORWARD", "0, 0, -1, BACK", "180, 1, 0, LEFT",
			"180, 0, 1, BACK", "90, 1, 0, FORWARD", "90, 0, 1, LEFT", "270, 0, 1, RIGHT", "350, 0, 1, FORWARD" })
	void isSeenFromTheReader(int facing, double dx, double dy, SignDirection expected) {
		assertThat(SignDirection.between(at(10, 10), at(10 + dx, 10 + dy), 0, facing)).isEqualTo(expected);
	}

	@ParameterizedTest
	@CsvSource({ "-4.2, DOWN", "4.2, UP" })
	void stairsShowUpOrDown(double elevationChange, SignDirection expected) {
		assertThat(SignDirection.between(at(6, 18), at(6, 18), elevationChange, 0)).isEqualTo(expected);
	}

	private static Node at(double x, double y) {
		return new Node("n", "F", "s", x, y, "CORRIDOR");
	}
}
