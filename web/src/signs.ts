import type { Building, Sign } from './building';
import type { Graph, Plan } from './routing';

export type SignDirection = 'FORWARD' | 'RIGHT' | 'BACK' | 'LEFT' | 'UP' | 'DOWN' | 'NO_ROUTE';

export const HEADLINE: Record<SignDirection, string> = {
  FORWARD: '앞으로 가세요',
  RIGHT: '오른쪽으로 가세요',
  BACK: '뒤로 돌아가세요',
  LEFT: '왼쪽으로 가세요',
  UP: '위층으로 가세요',
  DOWN: '아래층으로 가세요',
  NO_ROUTE: '안전한 경로 없음',
};

/** Clockwise turn of the arrow on the sign, in degrees. */
export const ARROW_TURN: Record<Exclude<SignDirection, 'NO_ROUTE'>, number> = {
  FORWARD: 0, RIGHT: 90, BACK: 180, LEFT: 270, UP: 0, DOWN: 180,
};

/** Direction as seen by the person reading the sign. */
export function signDirection(graph: Graph, plan: Plan, sign: Sign): SignDirection {
  const { nodes, floors }: Building = graph.building;
  const from = graph.indexOf.get(sign.nodeId)!;
  if (plan.next[from] < 0) return 'NO_ROUTE';
  const a = nodes[from];
  const b = nodes[plan.next[from]];
  if (a.floor !== b.floor) {
    const elevation = (id: string) => floors.find((floor) => floor.id === id)!.elevation;
    return elevation(b.floor) > elevation(a.floor) ? 'UP' : 'DOWN';
  }
  const bearing = (Math.atan2(b.x - a.x, b.y - a.y) * 180) / Math.PI;
  const relative = (((bearing - sign.facing) % 360) + 360) % 360;
  return (['FORWARD', 'RIGHT', 'BACK', 'LEFT'] as const)[Math.round(relative / 90) % 4];
}
