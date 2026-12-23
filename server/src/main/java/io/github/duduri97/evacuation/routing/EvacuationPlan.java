package io.github.duduri97.evacuation.routing;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;

import io.github.duduri97.evacuation.building.Building;

/** The way out from every node for one set of blocked spaces. */
public final class EvacuationPlan {

	static final long UNREACHABLE = Long.MAX_VALUE;
	static final int NONE = -1;

	private final EvacuationGraph graph;
	private final long[] distanceMm;
	private final int[] next;

	EvacuationPlan(EvacuationGraph graph, long[] distanceMm, int[] next) {
		this.graph = graph;
		this.distanceMm = distanceMm;
		this.next = next;
	}

	public OptionalLong distanceMm(int node) {
		return distanceMm[node] == UNREACHABLE ? OptionalLong.empty() : OptionalLong.of(distanceMm[node]);
	}

	public OptionalInt next(int node) {
		return next[node] == NONE ? OptionalInt.empty() : OptionalInt.of(next[node]);
	}

	/** Nodes from {@code start} to the exit, both included. Empty when there is no way out. */
	public List<Building.Node> path(int start) {
		if (distanceMm[start] == UNREACHABLE) {
			return List.of();
		}
		var path = new ArrayList<Building.Node>();
		for (int node = start; node != NONE; node = next[node]) {
			path.add(graph.node(node));
		}
		return path;
	}

	public Optional<Building.Exit> exit(int start) {
		List<Building.Node> path = path(start);
		if (path.isEmpty()) {
			return Optional.empty();
		}
		int last = graph.indexOfNode(path.getLast().id());
		for (int i = 0; i < graph.exitNodes.length; i++) {
			if (graph.exitNodes[i] == last) {
				return Optional.of(graph.exit(i));
			}
		}
		throw new IllegalStateException("Route from " + graph.node(start).id() + " does not end at an exit");
	}
}
