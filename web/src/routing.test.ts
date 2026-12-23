import { describe, expect, it } from 'vitest';
import expectedPlans from '../../data/expected-plans.json';
import { building, type Building } from './building';
import { createGraph, describePath, exitFrom, pathFrom, planRoutes, runsOnFloor } from './routing';
import { signDirection } from './signs';
import { buildWalls } from './walls';

const graph = createGraph(building);
const at = (id: string) => graph.indexOf.get(id)!;

describe('planRoutes', () => {
  // The Java tests check the same file.
  it.each(expectedPlans)('matches the shared answer file: $name', (expected) => {
    const plan = planRoutes(graph, expected.blocked);
    const ids = building.nodes.map((node) => node.id);

    expect(Object.fromEntries(ids.map((id, i) => [id, plan.distanceMm[i]]))).toEqual(expected.distanceMm);
    expect(Object.fromEntries(ids.map((id, i) => [id, ids[plan.next[i]] ?? null]))).toEqual(expected.nextNodeId);
    expect(Object.fromEntries(building.signs.map((sign) => [sign.id, signDirection(graph, plan, sign)]))).toEqual(expected.signs);
  });

  it('lets people leave a hazard but never sends anyone into it', () => {
    const plan = planRoutes(graph, ['F1-S3']);

    expect(exitFrom(graph, plan, at('F1:S3@centre'))?.name).toBe('정문');
    const path = pathFrom(plan, at('F1:S2@centre'));
    expect(path.length).toBeGreaterThan(1);
    expect(path.map((i) => building.nodes[i].spaceId)).not.toContain('F1-S3');
  });

  it('compares with the shortest of the routes that have the fewest links', () => {
    // Both exits are 7 links away from here; the front gate is the nearer one.
    const start = at('F1:S2@centre');
    expect(planRoutes(graph, [], 'links').distanceMm[start]).toBe(planRoutes(graph, []).distanceMm[start]);
  });

  it('counting links instead of metres never gives a shorter way and sometimes a longer one', () => {
    const small: Building = {
      ...building,
      nodes: ['a', 'b', 'c', 'd'].map((id, x) => ({ id, floor: 'F1', spaceId: 'F1-S1', x, y: 0, kind: 'ROOM' })),
      links: [['a', 'b', 100_000], ['a', 'c', 10_000], ['c', 'd', 10_000]].map(([from, to, mm]) => (
        { from: String(from), to: String(to), lengthMm: Number(mm), kind: 'WALK' })),
      exits: [{ id: '1', nodeId: 'b', name: 'far' }, { id: '2', nodeId: 'd', name: 'near' }],
    };
    const g = createGraph(small);

    expect(planRoutes(g, []).distanceMm[0]).toBe(20_000);
    expect(planRoutes(g, [], 'links').distanceMm[0]).toBe(100_000);
    for (const { blocked } of expectedPlans) {
      const byLength = planRoutes(graph, blocked).distanceMm;
      const byLinks = planRoutes(graph, blocked, 'links').distanceMm;
      byLength.forEach((mm, i) => {
        if (mm === null) expect(byLinks[i]).toBeNull();
        else expect(byLinks[i]).toBeGreaterThanOrEqual(mm);
      });
    }
  });
});

describe('describePath', () => {
  it('groups spaces by floor and joins corridor pieces', () => {
    const plan = planRoutes(graph, []);
    const steps = describePath(building, pathFrom(plan, at('F3:S3@centre')));

    expect(steps.map((step) => step.floor)).toEqual(['3층', '2층']);
    expect(steps[0].spaces[0]).toBe('회의실');
    for (const { spaces } of steps) spaces.slice(1).forEach((name, i) => expect(name).not.toBe(spaces[i]));
    expect(describePath(building, [])).toEqual([]);
  });
});

describe('runsOnFloor', () => {
  it('splits a route that leaves a floor and comes back', () => {
    const blocked = ['F1-ST1', 'F2-CS-C', 'F2-CN-C', 'F2-HALL'];
    const path = pathFrom(planRoutes(graph, blocked), at('F2:N1@centre'));

    const runs = runsOnFloor(building, path, 'F2');

    expect(describePath(building, path).map((step) => step.floor)).toEqual(['2층', '3층', '2층']);
    expect(runs).toHaveLength(2);
    // Every drawn piece is a real link, so no line crosses the closed hall.
    for (const run of runs) {
      run.slice(1).forEach((node, i) => expect(graph.links[at(run[i].id)].map((l) => l.to)).toContain(at(node.id)));
    }
  });
});

describe('signDirection', () => {
  const stairSign = { id: 'STAIR', nodeId: 'F2:ST1@centre', facing: 0 };

  it('shows DOWN at the stairs, and UP when the way out is over the next floor', () => {
    expect(signDirection(graph, planRoutes(graph, []), stairSign)).toBe('DOWN');
    expect(signDirection(graph, planRoutes(graph, ['F1-ST1', 'F2-P1']), stairSign)).toBe('UP');
  });
});

describe('buildWalls', () => {
  const walls = buildWalls(building);

  it('leaves every door and exit open', () => {
    for (const node of building.nodes.filter((n) => n.kind === 'DOOR' || n.kind === 'EXIT')) {
      const covering = walls.filter((w) => w.floor === node.floor && (w.alongX
        ? w.y === node.y && Math.abs(w.x - node.x) < w.length / 2
        : w.x === node.x && Math.abs(w.y - node.y) < w.length / 2));
      expect(covering, node.id).toEqual([]);
    }
  });

  it('draws shared walls once', () => {
    const keys = walls.map((w) => `${w.floor} ${w.alongX} ${w.x} ${w.y}`);
    expect(new Set(keys).size).toBe(keys.length);
  });
});
