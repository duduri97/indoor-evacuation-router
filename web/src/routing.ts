// The browser version of the server's EvacuationRouter, so the public demo works without a server.
// Both are tested against data/expected-plans.json.
import type { Building, BuildingNode, Exit } from './building';

export type Metric = 'length' | 'links';

/** Larger than any route in millimetres, so links are compared first and metres only break ties. */
const ONE_LINK = 1e9;

export interface Plan {
  /** Metres walked, in whole millimetres, per node. `null` means there is no way out. */
  distanceMm: (number | null)[];
  /** Index of the next node, or -1 at an exit and where there is no way out. */
  next: number[];
}

export interface Graph {
  building: Building;
  indexOf: Map<string, number>;
  links: { to: number; lengthMm: number }[][];
  exitByNode: Map<number, Exit>;
}

export function createGraph(building: Building): Graph {
  const indexOf = new Map(building.nodes.map((node, i) => [node.id, i]));
  const at = (id: string): number => {
    const index = indexOf.get(id);
    if (index === undefined) throw new Error(`Unknown node id: ${id}`);
    return index;
  };
  const links: Graph['links'] = building.nodes.map(() => []);
  for (const { from, to, lengthMm } of building.links) {
    links[at(from)].push({ to: at(to), lengthMm });
    links[at(to)].push({ to: at(from), lengthMm });
  }
  return { building, indexOf, links, exitByNode: new Map(building.exits.map((exit) => [at(exit.nodeId), exit])) };
}

/**
 * One backwards Dijkstra from all exits gives every node its way out.
 * People inside a blocked space may leave it, but nobody is sent into one.
 *
 * `links` takes the fewest links, and the shortest of those. It exists only to show the difference.
 */
export function planRoutes(graph: Graph, blockedSpaceIds: Iterable<string>, metric: Metric = 'length'): Plan {
  const { nodes } = graph.building;
  const blocked = new Set(blockedSpaceIds);
  const mayStep = (from: number, to: number) =>
    !blocked.has(nodes[to].spaceId) || nodes[from].spaceId === nodes[to].spaceId;
  const costOf = (lengthMm: number) => (metric === 'length' ? lengthMm : ONE_LINK + lengthMm);

  const cost = nodes.map((_, i) => (graph.exitByNode.has(i) ? 0 : Infinity));
  const done = nodes.map(() => false);
  // The nearest open node is found by a plain scan: 169 nodes do not need a priority queue.
  for (;;) {
    let to = -1;
    for (let i = 0; i < cost.length; i += 1) {
      if (!done[i] && cost[i] < Infinity && (to < 0 || cost[i] < cost[to])) to = i;
    }
    if (to < 0) break;
    done[to] = true;
    for (const link of graph.links[to]) {
      const candidate = cost[to] + costOf(link.lengthMm);
      if (candidate < cost[link.to] && mayStep(link.to, to)) cost[link.to] = candidate;
    }
  }

  // Ties go to the node listed first, as on the server.
  const next = nodes.map((_, from) => {
    if (cost[from] === 0 || cost[from] === Infinity) return -1;
    const options = graph.links[from]
      .filter(({ to, lengthMm }) => cost[to] + costOf(lengthMm) === cost[from] && mayStep(from, to))
      .map(({ to }) => to);
    return Math.min(...options);
  });
  return { distanceMm: cost.map((c) => (c === Infinity ? null : c % ONE_LINK)), next };
}

/** Node indexes from `start` to the exit, both included. Empty when there is no way out. */
export function pathFrom(plan: Plan, start: number): number[] {
  if (plan.distanceMm[start] === null) return [];
  const path = [start];
  while (plan.next[path[path.length - 1]] >= 0) path.push(plan.next[path[path.length - 1]]);
  return path;
}

export function exitFrom(graph: Graph, plan: Plan, start: number): Exit | undefined {
  return graph.exitByNode.get(pathFrom(plan, start).at(-1) ?? -1);
}

/**
 * The parts of a path on one floor. There can be several: when a corridor is closed, the way out
 * may go up, across and back down. Joining them would draw a line through the closed corridor.
 */
export function runsOnFloor(building: Building, path: number[], floor: string): BuildingNode[][] {
  const runs: BuildingNode[][] = [];
  let open = false;
  for (const index of path) {
    const node = building.nodes[index];
    if (node.floor === floor) {
      if (!open) runs.push([]);
      runs.at(-1)!.push(node);
    }
    open = node.floor === floor;
  }
  return runs;
}

export interface FloorSteps { floor: string; spaces: string[] }

/** Space names along a path, grouped by floor, without repeating the same name twice in a row. */
export function describePath(building: Building, path: number[]): FloorSteps[] {
  const nameOf = new Map(building.spaces.map((space) => [space.id, space.name.replace(/ (서편|중앙|동편)$/, '')]));
  const floorName = new Map(building.floors.map((floor) => [floor.id, floor.name]));
  const steps: FloorSteps[] = [];
  for (const index of path) {
    const node: BuildingNode = building.nodes[index];
    const floor = floorName.get(node.floor)!;
    if (steps.at(-1)?.floor !== floor) steps.push({ floor, spaces: [] });
    const names = steps.at(-1)!.spaces;
    const name = nameOf.get(node.spaceId)!;
    if (names.at(-1) !== name) names.push(name);
  }
  return steps;
}
