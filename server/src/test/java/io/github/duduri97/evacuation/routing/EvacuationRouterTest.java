package io.github.duduri97.evacuation.routing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Random;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.core.io.ClassPathResource;

import io.github.duduri97.evacuation.building.Building;
import io.github.duduri97.evacuation.building.SampleBuilding;
import io.github.duduri97.evacuation.sign.SignDirection;
import tools.jackson.databind.json.JsonMapper;

class EvacuationRouterTest {

	/** The web tests check the same file, which is written by a third, independent calculation. */
	record Expected(String name, List<String> blocked, Map<String, Long> distanceMm, Map<String, String> nextNodeId,
			Map<String, SignDirection> signs) {

		@Override
		public String toString() {
			return name;
		}
	}

	static List<Expected> expectedPlans() throws Exception {
		try (var in = new ClassPathResource("expected-plans.json").getInputStream()) {
			return Arrays.asList(JsonMapper.builder().build().readValue(in, Expected[].class));
		}
	}

	private static final Building SAMPLE = SampleBuilding.load();
	private static final EvacuationGraph GRAPH = new EvacuationGraph(SAMPLE);

	@ParameterizedTest
	@MethodSource("expectedPlans")
	void matchesTheSharedAnswerFile(Expected expected) {
		EvacuationPlan plan = new EvacuationRouter(GRAPH).plan(expected.blocked());

		for (int i = 0; i < GRAPH.size(); i++) {
			String id = GRAPH.node(i).id();
			Long distance = expected.distanceMm().get(id);
			assertThat(plan.distanceMm(i)).as(id).isEqualTo(distance == null ? OptionalLong.empty() : OptionalLong.of(distance));
			String next = plan.next(i).isPresent() ? GRAPH.node(plan.next(i).getAsInt()).id() : null;
			assertThat(next).as("next of " + id).isEqualTo(expected.nextNodeId().get(id));
		}
		for (Building.Sign sign : SAMPLE.signs()) {
			int from = GRAPH.indexOfNode(sign.nodeId());
			SignDirection shown = plan.next(from).isEmpty() ? SignDirection.NO_ROUTE
					: SignDirection.between(GRAPH.node(from), GRAPH.node(plan.next(from).getAsInt()), 0, sign.facing());
			assertThat(shown).as(sign.id()).isEqualTo(expected.signs().get(sign.id()));
		}
	}

	@Test
	void peopleInsideAHazardCanLeaveButNobodyIsSentThroughIt() {
		EvacuationPlan plan = new EvacuationRouter(GRAPH).plan(List.of("F1-S3"));

		var fromLobby = plan.path(GRAPH.indexOfNode("F1:S3@centre"));
		var fromNextRoom = plan.path(GRAPH.indexOfNode("F1:S2@centre"));

		assertThat(fromLobby).last().extracting(Building.Node::id).isEqualTo("F1:EXIT-A");
		assertThat(fromNextRoom).isNotEmpty().noneMatch(node -> node.spaceId().equals("F1-S3"));
	}

	@Test
	void aLongLinkDoesNotWinJustBecauseItIsOneStep() {
		// One 100 m link to exit A, or two 10 m links to exit B.
		var building = building(4, List.of(link(0, 1, 100_000), link(0, 2, 10_000), link(2, 3, 10_000)), List.of(1, 3));
		var graph = new EvacuationGraph(building);

		EvacuationPlan plan = new EvacuationRouter(graph).plan(List.of());

		assertThat(plan.distanceMm(0)).hasValue(20_000);
		assertThat(plan.exit(0)).get().extracting(Building.Exit::nodeId).isEqualTo("n3");
	}

	/** Tries every simple path on 300 small random graphs. */
	@Test
	void matchesExhaustiveSearch() {
		var random = new Random(20261223);
		int reachable = 0;
		int unreachable = 0;
		for (int round = 0; round < 300; round++) {
			int size = 4 + random.nextInt(5);
			var links = new ArrayList<Building.Link>();
			for (int a = 0; a < size; a++) {
				for (int b = a + 1; b < size; b++) {
					if (random.nextInt(100) < 38) {
						links.add(link(a, b, 1 + random.nextInt(9)));
					}
				}
			}
			var building = building(size, links, List.of(size - 1, size - 2));
			var blocked = IntStream.range(0, size / 2).filter(i -> random.nextInt(3) == 0).mapToObj(i -> "s" + i).toList();
			var graph = new EvacuationGraph(building);
			EvacuationPlan plan = new EvacuationRouter(graph).plan(blocked);
			for (int start = 0; start < size; start++) {
				long best = shortest(building, blocked, start, new boolean[size]);
				if (best == Long.MAX_VALUE) {
					unreachable++;
					assertThat(plan.distanceMm(start)).isEmpty();
					assertThat(plan.path(start)).isEmpty();
				}
				else {
					reachable++;
					assertThat(plan.distanceMm(start)).hasValue(best);
					assertThat(lengthOf(building, plan.path(start))).isEqualTo(best);
				}
			}
		}
		assertThat(reachable).isGreaterThan(500);
		assertThat(unreachable).isGreaterThan(50);
	}

	@Test
	void rejectsUnknownSpacesAndBrokenBuildings() {
		assertThatThrownBy(() -> new EvacuationRouter(GRAPH).plan(List.of("F9-X"))).isInstanceOf(UnknownIdException.class);
		assertThatThrownBy(() -> new EvacuationGraph(building(2, List.of(link(0, 1, 0)), List.of(1))))
			.hasMessageContaining("length above 0");
		assertThatThrownBy(() -> new EvacuationGraph(building(2, List.of(link(0, 5, 1)), List.of(1))))
			.isInstanceOf(UnknownIdException.class);
		assertThatThrownBy(() -> new EvacuationGraph(building(2, List.of(link(0, 1, 1)), List.of())))
			.hasMessageContaining("at least one exit");
	}

	private static long shortest(Building building, List<String> blocked, int at, boolean[] visited) {
		if (building.exits().stream().anyMatch(exit -> exit.nodeId().equals("n" + at))) {
			return 0;
		}
		visited[at] = true;
		long best = Long.MAX_VALUE;
		for (Building.Link link : building.links()) {
			int a = Integer.parseInt(link.from().substring(1));
			int b = Integer.parseInt(link.to().substring(1));
			int to = a == at ? b : b == at ? a : -1;
			if (to < 0 || visited[to]) {
				continue;
			}
			String here = building.nodes().get(at).spaceId();
			String there = building.nodes().get(to).spaceId();
			if (blocked.contains(there) && !there.equals(here)) {
				continue;
			}
			long rest = shortest(building, blocked, to, visited);
			if (rest != Long.MAX_VALUE) {
				best = Math.min(best, rest + link.lengthMm());
			}
		}
		visited[at] = false;
		return best;
	}

	private static long lengthOf(Building building, List<Building.Node> path) {
		long total = 0;
		for (int i = 1; i < path.size(); i++) {
			String a = path.get(i - 1).id();
			String b = path.get(i).id();
			total += building.links()
				.stream()
				.filter(link -> link.from().equals(a) && link.to().equals(b) || link.from().equals(b) && link.to().equals(a))
				.findFirst()
				.orElseThrow()
				.lengthMm();
		}
		return total;
	}

	private static Building.Link link(int from, int to, int lengthMm) {
		return new Building.Link("n" + from, "n" + to, lengthMm, "WALK");
	}

	/** Two nodes share each space, so moving inside a blocked space is covered too. */
	private static Building building(int size, List<Building.Link> links, List<Integer> exits) {
		var spaces = IntStream.range(0, size)
			.mapToObj(i -> new Building.Space("s" + i, "F", "s" + i, "ROOM", List.of()))
			.toList();
		var nodes = IntStream.range(0, size)
			.mapToObj(i -> new Building.Node("n" + i, "F", "s" + i / 2, i, 0, "ROOM"))
			.toList();
		return new Building("test", "", new Building.Crs(5186, 0, 0), new Building.Size(1, 1),
				List.of(new Building.Floor("F", "F", 0, 3)), spaces, nodes, links,
				exits.stream().map(i -> new Building.Exit("e" + i, "n" + i, "e" + i)).toList(), List.of());
	}
}
