package io.github.duduri97.evacuation.routing;

import java.util.Arrays;
import java.util.Collection;
import java.util.PriorityQueue;

/**
 * Finds the shortest way out for every node at once.
 *
 * <p>Dijkstra starts from all exits together and walks the links backwards, so one run gives each node its
 * distance, its nearest exit and its next step. Running a search per start and exit would repeat most of that work.
 *
 * <p>Nobody is sent into a blocked space, but people already inside one may still leave it.
 */
public final class EvacuationRouter {

	private final EvacuationGraph graph;

	public EvacuationRouter(EvacuationGraph graph) {
		this.graph = graph;
	}

	public EvacuationPlan plan(Collection<String> blockedSpaceIds) {
		boolean[] blocked = new boolean[graph.spaceCount()];
		blockedSpaceIds.forEach(id -> blocked[graph.indexOfSpace(id)] = true);

		long[] distance = new long[graph.size()];
		Arrays.fill(distance, EvacuationPlan.UNREACHABLE);
		var queue = new PriorityQueue<Entry>();
		for (int exitNode : graph.exitNodes) {
			distance[exitNode] = 0;
			queue.add(new Entry(0, exitNode));
		}
		while (!queue.isEmpty()) {
			Entry entry = queue.poll();
			int to = entry.node;
			if (entry.distance > distance[to]) {
				continue; // a shorter entry for this node was handled already
			}
			for (int link = graph.firstLink[to]; link < graph.firstLink[to + 1]; link++) {
				int from = graph.target[link];
				long candidate = entry.distance + graph.lengthMm[link];
				if (candidate < distance[from] && mayStep(from, to, blocked)) {
					distance[from] = candidate;
					queue.add(new Entry(candidate, from));
				}
			}
		}
		return new EvacuationPlan(graph, distance, nextSteps(distance, blocked));
	}

	/** Picks next steps after all distances are final, so ties always go to the node listed first. */
	private int[] nextSteps(long[] distance, boolean[] blocked) {
		int[] next = new int[graph.size()];
		for (int from = 0; from < next.length; from++) {
			next[from] = EvacuationPlan.NONE;
			if (distance[from] == 0 || distance[from] == EvacuationPlan.UNREACHABLE) {
				continue;
			}
			for (int link = graph.firstLink[from]; link < graph.firstLink[from + 1]; link++) {
				int to = graph.target[link];
				boolean shortest = distance[to] != EvacuationPlan.UNREACHABLE
						&& distance[to] + graph.lengthMm[link] == distance[from] && mayStep(from, to, blocked);
				if (shortest && (next[from] == EvacuationPlan.NONE || to < next[from])) {
					next[from] = to;
				}
			}
		}
		return next;
	}

	private boolean mayStep(int from, int to, boolean[] blocked) {
		return !blocked[graph.spaceOf[to]] || graph.spaceOf[from] == graph.spaceOf[to];
	}

	private record Entry(long distance, int node) implements Comparable<Entry> {

		@Override
		public int compareTo(Entry other) {
			return Long.compare(distance, other.distance);
		}
	}
}
