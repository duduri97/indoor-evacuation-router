package io.github.duduri97.evacuation;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import io.github.duduri97.evacuation.building.BuildingStore;
import io.github.duduri97.evacuation.building.BuildingStoreContract;
import io.github.duduri97.evacuation.hazard.HazardStore;
import io.github.duduri97.evacuation.hazard.HazardStoreContract;

/** Runs both contracts against a real PostGIS. Needs EVAC_DB_URL and EVAC_DB_PASSWORD, as in CI. */
@SpringBootTest
@ActiveProfiles("postgis")
@EnabledIfEnvironmentVariable(named = "EVAC_DB_URL", matches = "jdbc:postgresql:.+")
class PostgisModeTest {

	@Nested
	class Buildings extends BuildingStoreContract {

		@Autowired
		BuildingStore store;

		@Override
		protected BuildingStore store() {
			return store;
		}
	}

	@Nested
	class Hazards extends HazardStoreContract {

		@Autowired
		HazardStore store;

		@Override
		protected HazardStore store() {
			return store;
		}
	}
}
