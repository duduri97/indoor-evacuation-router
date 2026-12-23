package io.github.duduri97.evacuation.building;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Both stores must return the same building and find the same spaces. */
public abstract class BuildingStoreContract {

	protected abstract BuildingStore store();

	@Test
	void returnsTheSampleBuildingUnchanged() {
		assertThat(store().building()).isEqualTo(SampleBuilding.load());
	}

	@Test
	void findsTheSpaceUnderAPosition() {
		assertThat(at("F1", 30, 5)).isEqualTo("F1-S3");
		assertThat(at("F2", 30, 18)).isEqualTo("F2-HALL");
		assertThat(at("F1", 6, 11.5)).isEqualTo("F1-CS-W");
		assertThat(at("F1", -1, 5)).isNull();
		assertThat(at("F9", 30, 5)).isNull();
	}

	@Test
	void aPointOnASharedWallGoesToTheSmallerSpaceThenFileOrder() {
		assertThat(at("F1", 3, 18)).isEqualTo("F1-P1"); // 30 m² passage against 60 m² stairs
		assertThat(at("F1", 12, 5)).isEqualTo("F1-S1"); // two rooms of the same size
	}

	private String at(String floor, double x, double y) {
		return store().spaceAt(floor, 74000 + x, 400000 + y).orElse(null);
	}
}
