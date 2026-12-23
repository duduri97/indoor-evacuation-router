package io.github.duduri97.evacuation.routing;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.PriorityQueue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import io.github.duduri97.evacuation.building.Building;
import io.github.duduri97.evacuation.building.SampleBuilding;

/**
 * Compares one backwards run with a search per start and exit (A*) and a search per start that stops at the
 * first exit (Dijkstra), all on the same arrays.
 * Not part of the normal test run: {@code ./mvnw test -Dtest=RouterBenchmark -DargLine="-Dbenchmark=true"}
 */
@EnabledIfSystemProperty(named = "benchmark", matches = "true")
class RouterBenchmark {

	@Test
	void compare() {
		for (int copies : new int[] { 1, 10 }) {
			var graph = new EvacuationGraph(repeat(SampleBuilding.load(), copies));
			var router = new EvacuationRouter(graph);
			long[] pairwise = new long[graph.size()];
			long[] perStart = new long[graph.size()];
			double perPair = medianMillis(copies == 1 ? 200 : 5, () -> searchEveryPair(graph, pairwise));
			double perNode = medianMillis(copies == 1 ? 1000 : 50, () -> searchEveryStart(graph, perStart));
			EvacuationPlan[] plan = new EvacuationPlan[1];
			double once = medianMillis(1000, () -> plan[0] = router.plan(List.of()));
			for (int i = 0; i < graph.size(); i++) {
				if (plan[0].distanceMm(i).orElse(-1) != pairwise[i] || perStart[i] != pairwise[i]) {
					throw new AssertionError("Different distance at " + graph.node(i).id());
				}
			}
			System.out.printf("%d nodes, %d exits: A* per pair %.2f ms, Dijkstra per start %.3f ms, one run %.3f ms, median%n",
					graph.size(), graph.exitNodes.length, perPair, perNode, once);
		}
	}

	private static double medianMillis(int rounds, Runnable work) {
		long[] nanos = new long[rounds];
		for (int i = -rounds / 2 - 1; i < rounds; i++) { // negative rounds warm up the JVM
			long start = System.nanoTime();
			work.run();
			if (i >= 0) {
				nanos[i] = System.nanoTime() - start;
			}
		}
		Arrays.sort(nanos);
		return nanos[rounds / 2] / 1e6;
	}

	private static void searchEveryPair(EvacuationGraph graph, long[] best) {
		for (int start = 0; start < graph.size(); start++) {
			best[start] = Long.MAX_VALUE;
			for (int exit : graph.exitNodes) {
				best[start] = Math.min(best[start], aStar(graph, start, exit));
			}
		}
	}

	private static void searchEveryStart(EvacuationGraph graph, long[] best) {
		boolean[] isExit = new boolean[graph.size()];
		for (int exit : graph.exitNodes) {
			isExit[exit] = true;
		}
		for (int start = 0; start < graph.size(); start++) {
			best[start] = nearestExit(graph, start, isExit);
		}
	}

	private static long nearestExit(EvacuationGraph graph, int start, boolean[] isExit) {
		record Entry(long distance, int node) {
		}
		long[] distance = new long[graph.size()];
		Arrays.fill(distance, Long.MAX_VALUE);
		distance[start] = 0;
		var queue = new PriorityQueue<Entry>((a, b) -> Long.compare(a.distance(), b.distance()));
		queue.add(new Entry(0, start));
		while (!queue.isEmpty()) {
			Entry entry = queue.poll();
			if (isExit[entry.node()]) {
				return entry.distance();
			}
			if (entry.distance() > distance[entry.node()]) {
				continue;
			}
			for (int link = graph.firstLink[entry.node()]; link < graph.firstLink[entry.node() + 1]; link++) {
				int to = graph.target[link];
				long candidate = entry.distance() + graph.lengthMm[link];
				if (candidate < distance[to]) {
					distance[to] = candidate;
					queue.add(new Entry(candidate, to));
				}
			}
		}
		return Long.MAX_VALUE;
	}

	private static long aStar(EvacuationGraph graph, int start, int goal) {
		record Entry(double estimate, long distance, int node) {
		}
		long[] distance = new long[graph.size()];
		Arrays.fill(distance, Long.MAX_VALUE);
		distance[start] = 0;
		var queue = new PriorityQueue<Entry>((a, b) -> Double.compare(a.estimate(), b.estimate()));
		queue.add(new Entry(estimate(graph, start, goal), 0, start));
		while (!queue.isEmpty()) {
			Entry entry = queue.poll();
			if (entry.node() == goal) {
				return entry.distance();
			}
			if (entry.distance() > distance[entry.node()]) {
				continue;
			}
			for (int link = graph.firstLink[entry.node()]; link < graph.firstLink[entry.node() + 1]; link++) {
				int to = graph.target[link];
				long candidate = entry.distance() + graph.lengthMm[link];
				if (candidate < distance[to]) {
					distance[to] = candidate;
					queue.add(new Entry(candidate + estimate(graph, to, goal), candidate, to));
				}
			}
		}
		return Long.MAX_VALUE;
	}

	/** Straight line on the plan, a little under the true value so rounding cannot make it too large. */
	private static double estimate(EvacuationGraph graph, int from, int to) {
		Building.Node a = graph.node(from);
		Building.Node b = graph.node(to);
		return Math.hypot(a.x() - b.x(), a.y() - b.y()) * 999;
	}

	/** Puts copies side by side and joins neighbours through their first corridor nodes. */
	private static Building repeat(Building b, int copies) {
		var spaces = new ArrayList<Building.Space>();
		var nodes = new ArrayList<Building.Node>();
		var links = new ArrayList<Building.Link>();
		var exits = new ArrayList<Building.Exit>();
		for (int i = 0; i < copies; i++) {
			String p = i + "/";
			double shift = i * 70.0;
			b.spaces().forEach(s -> spaces.add(new Building.Space(p + s.id(), s.floor(), s.name(), s.kind(), s.polygon())));
			b.nodes().forEach(n -> nodes.add(new Building.Node(p + n.id(), n.floor(), p + n.spaceId(), n.x() + shift, n.y(), n.kind())));
			b.links().forEach(l -> links.add(new Building.Link(p + l.from(), p + l.to(), l.lengthMm(), l.kind())));
			b.exits().forEach(e -> exits.add(new Building.Exit(p + e.id(), p + e.nodeId(), e.name())));
			if (i > 0) {
				links.add(new Building.Link((i - 1) + "/F1:CS@1.5", p + "F1:CS@1.5", 70_000, "WALK"));
			}
		}
		return new Building(b.name(), b.notice(), b.crs(), b.size(), b.floors(), spaces, nodes, links, exits, List.of());
	}
}
