package io.github.duduri97.evacuation;

import java.util.List;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import io.github.duduri97.evacuation.building.Building;
import io.github.duduri97.evacuation.building.BuildingStore;
import io.github.duduri97.evacuation.hazard.HazardState;
import io.github.duduri97.evacuation.hazard.HazardStore;
import io.github.duduri97.evacuation.routing.EvacuationGraph;
import io.github.duduri97.evacuation.routing.EvacuationPlan;
import io.github.duduri97.evacuation.routing.EvacuationRouter;
import io.github.duduri97.evacuation.sign.SignCommand;
import io.github.duduri97.evacuation.sign.SignDirection;
import io.github.duduri97.evacuation.sign.SignDispatcher;

@Service
public class EvacuationService {

	/** Hazards and the plan calculated from exactly those hazards. */
	public record Snapshot(HazardState hazards, EvacuationPlan plan) {
	}

	private final Building building;
	private final EvacuationGraph graph;
	private final EvacuationRouter router;
	private final HazardStore hazards;
	private final SignDispatcher dispatcher;
	private volatile Snapshot latest;

	public EvacuationService(BuildingStore buildings, HazardStore hazards, SignDispatcher dispatcher) {
		this.building = buildings.building();
		this.graph = new EvacuationGraph(building);
		this.router = new EvacuationRouter(graph);
		this.hazards = hazards;
		this.dispatcher = dispatcher;
	}

	public Building building() {
		return building;
	}

	public EvacuationGraph graph() {
		return graph;
	}

	/** Reads the stored hazards every time, so a change made by another server is picked up here too. */
	public Snapshot current() {
		HazardState state = hazards.current();
		Snapshot cached = latest;
		return cached != null && cached.hazards().equals(state) ? cached : calculate(state);
	}

	public Snapshot replaceHazards(long expectedRevision, List<String> blockedSpaceIds) {
		blockedSpaceIds.forEach(graph::indexOfSpace); // rejects unknown ids before anything is stored
		Snapshot snapshot = calculate(hazards.replace(expectedRevision, blockedSpaceIds));
		dispatch(snapshot);
		return snapshot;
	}

	public SignDirection direction(Building.Sign sign, EvacuationPlan plan) {
		int from = graph.indexOfNode(sign.nodeId());
		var next = plan.next(from);
		if (next.isEmpty()) {
			return SignDirection.NO_ROUTE;
		}
		Building.Node a = graph.node(from);
		Building.Node b = graph.node(next.getAsInt());
		return SignDirection.between(a, b, elevation(b) - elevation(a), sign.facing());
	}

	@EventListener(ApplicationReadyEvent.class)
	void showCurrentPlanOnSigns() {
		dispatch(current());
	}

	/** Signs that were off or unreachable catch up here, without waiting for the next hazard change. */
	@Scheduled(fixedDelayString = "${evacuation.signs.resend-interval}")
	void resendMissingCommands() {
		Snapshot snapshot = current();
		var missing = commands(snapshot).stream().filter(dispatcher::isMissing).toList();
		if (!missing.isEmpty()) {
			dispatcher.dispatch(snapshot.hazards().revision(), missing);
		}
	}

	private Snapshot calculate(HazardState state) {
		Snapshot snapshot = new Snapshot(state, router.plan(state.blockedSpaceIds()));
		latest = snapshot;
		return snapshot;
	}

	private void dispatch(Snapshot snapshot) {
		dispatcher.dispatch(snapshot.hazards().revision(), commands(snapshot));
	}

	private List<SignCommand> commands(Snapshot snapshot) {
		return building.signs()
			.stream()
			.map(sign -> new SignCommand(sign.id(), direction(sign, snapshot.plan()), snapshot.hazards().revision()))
			.toList();
	}

	private double elevation(Building.Node node) {
		return building.floors().stream()
			.filter(floor -> floor.id().equals(node.floor()))
			.findFirst()
			.orElseThrow()
			.elevation();
	}
}
