package io.github.duduri97.evacuation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;

import io.github.duduri97.evacuation.building.Building;
import io.github.duduri97.evacuation.building.BuildingStore;
import io.github.duduri97.evacuation.building.SampleBuilding;
import io.github.duduri97.evacuation.hazard.InMemoryHazardStore;
import io.github.duduri97.evacuation.sign.SignCommand;
import io.github.duduri97.evacuation.sign.SignDirection;
import io.github.duduri97.evacuation.sign.SignDispatcher;
import io.github.duduri97.evacuation.sign.SignProperties;
import io.github.duduri97.evacuation.sign.SimulatedSignGateway;

class EvacuationServiceTest {

	private static final SignProperties FAST = new SignProperties(Duration.ofMillis(200), 1, Duration.ZERO, Duration.ZERO);

	private final Building.Sign stairSign = new Building.Sign("STAIR", "F2:ST1@centre", 0);
	private final SimulatedSignGateway signs = new SimulatedSignGateway(FAST);
	private final AtomicBoolean switchedOff = new AtomicBoolean();
	private final EvacuationService service = new EvacuationService(new SampleWithStairSign(), new InMemoryHazardStore(),
			new SignDispatcher(command -> {
				if (switchedOff.get()) {
					throw new IllegalStateException("switched off");
				}
				signs.send(command);
			}, FAST));

	@Test
	void aSignAtTheStairsShowsUpOrDown() {
		assertThat(service.direction(stairSign, service.current().plan())).isEqualTo(SignDirection.DOWN);

		// The stairs below burn and the passage on this floor too, so the way out is over the third floor.
		var snapshot = service.replaceHazards(service.current().hazards().revision(), List.of("F1-ST1", "F2-P1"));

		assertThat(service.direction(stairSign, snapshot.plan())).isEqualTo(SignDirection.UP);
	}

	@Test
	void aSignThatWasOffCatchesUpWithoutAnotherChange() throws Exception {
		service.showCurrentPlanOnSigns();
		waitUntil(() -> shownAtStairs().isPresent());
		switchedOff.set(true);
		service.replaceHazards(service.current().hazards().revision(), List.of("F1-ST1", "F2-P1"));
		Thread.sleep(100);
		assertThat(shownAtStairs()).contains(SignDirection.DOWN);

		switchedOff.set(false);
		service.resendMissingCommands();

		waitUntil(() -> shownAtStairs().equals(Optional.of(SignDirection.UP)));
	}

	private Optional<SignDirection> shownAtStairs() {
		return signs.shown("STAIR").map(SignCommand::direction);
	}

	private static void waitUntil(BooleanSupplier condition) throws InterruptedException {
		long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
		while (!condition.getAsBoolean()) {
			assertThat(System.nanoTime()).as("condition within 5 s").isLessThan(deadline);
			Thread.sleep(5);
		}
	}

	private class SampleWithStairSign implements BuildingStore {

		@Override
		public Building building() {
			Building b = SampleBuilding.load();
			var withStairSign = new ArrayList<>(b.signs());
			withStairSign.add(new Building.Sign("STAIR", "F2:ST1@centre", 0));
			return new Building(b.name(), b.notice(), b.crs(), b.size(), b.floors(), b.spaces(), b.nodes(), b.links(),
					b.exits(), withStairSign);
		}

		@Override
		public Optional<String> spaceAt(String floorId, double easting, double northing) {
			return Optional.empty();
		}
	}
}
