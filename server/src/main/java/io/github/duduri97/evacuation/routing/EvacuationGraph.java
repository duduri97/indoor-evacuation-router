package io.github.duduri97.evacuation.routing;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.duduri97.evacuation.building.Building;

/** The building as plain arrays. Links are walkable both ways. Immutable, so requests can share it. */
public final class EvacuationGraph {

	final int[] spaceOf;
	/** Links of node {@code i} are at {@code firstLink[i]} (inclusive) to {@code firstLink[i + 1]} (exclusive). */
	final int[] firstLink;
	final int[] target;
	final int[] lengthMm;
	final int[] exitNodes;
	private final List<Building.Node> nodes;
	private final List<Building.Exit> exits;
	private final Map<String, Integer> nodeIndex = new HashMap<>();
	private final Map<String, Integer> spaceIndex = new HashMap<>();

	public EvacuationGraph(Building building) {
		nodes = building.nodes();
		exits = building.exits();
		building.spaces().forEach(space -> register(spaceIndex, space.id(), "space"));
		nodes.forEach(node -> register(nodeIndex, node.id(), "node"));
		if (exits.isEmpty()) {
			throw new IllegalArgumentException("A building needs at least one exit");
		}
		spaceOf = nodes.stream().mapToInt(node -> lookUp(spaceIndex, node.spaceId(), "space")).toArray();
		exitNodes = exits.stream().mapToInt(exit -> lookUp(nodeIndex, exit.nodeId(), "node")).toArray();
		building.signs().forEach(sign -> lookUp(nodeIndex, sign.nodeId(), "node"));

		int size = nodes.size();
		firstLink = new int[size + 1];
		for (Building.Link link : building.links()) {
			if (link.lengthMm() <= 0) {
				throw new IllegalArgumentException("Link " + link.from() + " - " + link.to() + " needs a length above 0");
			}
			firstLink[lookUp(nodeIndex, link.from(), "node") + 1]++;
			firstLink[lookUp(nodeIndex, link.to(), "node") + 1]++;
		}
		for (int i = 0; i < size; i++) {
			firstLink[i + 1] += firstLink[i];
		}
		target = new int[firstLink[size]];
		lengthMm = new int[firstLink[size]];
		int[] cursor = firstLink.clone();
		for (Building.Link link : building.links()) {
			int from = nodeIndex.get(link.from());
			int to = nodeIndex.get(link.to());
			target[cursor[from]] = to;
			lengthMm[cursor[from]++] = link.lengthMm();
			target[cursor[to]] = from;
			lengthMm[cursor[to]++] = link.lengthMm();
		}
	}

	public int size() {
		return nodes.size();
	}

	public Building.Node node(int index) {
		return nodes.get(index);
	}

	public Building.Exit exit(int index) {
		return exits.get(index);
	}

	public int indexOfNode(String nodeId) {
		return lookUp(nodeIndex, nodeId, "node");
	}

	public int indexOfSpace(String spaceId) {
		return lookUp(spaceIndex, spaceId, "space");
	}

	int spaceCount() {
		return spaceIndex.size();
	}

	private static void register(Map<String, Integer> index, String id, String type) {
		if (index.putIfAbsent(id, index.size()) != null) {
			throw new IllegalArgumentException("Duplicate " + type + " id: " + id);
		}
	}

	private static int lookUp(Map<String, Integer> index, String id, String type) {
		Integer found = index.get(id);
		if (found == null) {
			throw new UnknownIdException(type, id);
		}
		return found;
	}
}
