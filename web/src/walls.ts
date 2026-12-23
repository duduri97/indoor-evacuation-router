import type { Building } from './building';

export interface Wall { floor: string; x: number; y: number; length: number; alongX: boolean }

const DOOR_WIDTH = 1.8;

/**
 * Walls for the 3D model: room outlines and the outer wall, joined where they overlap and cut open
 * at doors and exits. All spaces are axis-aligned rectangles.
 */
export function buildWalls(building: Building): Wall[] {
  const { width, depth } = building.size;
  return building.floors.flatMap(({ id: floor }) => {
    const lines = new Map<string, [number, number][]>();
    const add = (alongX: boolean, at: number, from: number, to: number) => {
      const key = `${alongX ? 'x' : 'y'}:${at}`;
      lines.set(key, [...(lines.get(key) ?? []), [from, to]]);
    };
    const outline = (x0: number, y0: number, x1: number, y1: number) => {
      add(true, y0, x0, x1);
      add(true, y1, x0, x1);
      add(false, x0, y0, y1);
      add(false, x1, y0, y1);
    };
    outline(0, 0, width, depth);
    for (const space of building.spaces) {
      if (space.floor !== floor || space.kind === 'CORRIDOR') continue;
      const xs = space.polygon.map(([x]) => x);
      const ys = space.polygon.map(([, y]) => y);
      outline(Math.min(...xs), Math.min(...ys), Math.max(...xs), Math.max(...ys));
    }
    const openings = building.nodes.filter((n) => n.floor === floor && (n.kind === 'DOOR' || n.kind === 'EXIT'));

    return [...lines].flatMap(([key, parts]) => {
      const alongX = key.startsWith('x');
      const at = Number(key.slice(2));
      const gaps = openings
        .filter((n) => (alongX ? n.y : n.x) === at)
        .map((n) => (alongX ? n.x : n.y))
        .sort((a, b) => a - b);
      return merge(parts)
        .flatMap((part) => cut(part, gaps))
        .map(([from, to]): Wall => {
          const middle = (from + to) / 2;
          return { floor, x: alongX ? middle : at, y: alongX ? at : middle, length: to - from, alongX };
        });
    });
  });
}

function merge(parts: [number, number][]): [number, number][] {
  const result: [number, number][] = [];
  for (const [from, to] of [...parts].sort((a, b) => a[0] - b[0])) {
    const last = result.at(-1);
    if (last && from <= last[1]) last[1] = Math.max(last[1], to);
    else result.push([from, to]);
  }
  return result;
}

function cut([from, to]: [number, number], gaps: number[]): [number, number][] {
  const result: [number, number][] = [];
  let start = from;
  for (const gap of gaps) {
    if (gap <= from || gap >= to) continue;
    result.push([start, gap - DOOR_WIDTH / 2]);
    start = gap + DOOR_WIDTH / 2;
  }
  result.push([start, to]);
  return result.filter(([a, b]) => b - a > 0.01);
}
