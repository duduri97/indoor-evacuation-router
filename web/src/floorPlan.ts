import type { Building, Sign, Space } from './building';
import { pathFrom, runsOnFloor, type Graph, type Plan } from './routing';
import { ARROW_TURN, HEADLINE, signDirection } from './signs';

export interface FloorPlanView {
  floor: string;
  plan: Plan;
  blocked: ReadonlySet<string>;
  start: number;
  signId: string;
}

export interface FloorPlanEvents {
  onSpace(spaceId: string): void;
  onSign(signId: string): void;
}

const NS = 'http://www.w3.org/2000/svg';

function el<K extends keyof SVGElementTagNameMap>(name: K, attributes: Record<string, string | number>, parent?: Element) {
  const node = document.createElementNS(NS, name);
  for (const [key, value] of Object.entries(attributes)) node.setAttribute(key, String(value));
  parent?.append(node);
  return node;
}

/** North-up floor plan. It offers everything the 3D view does, also with a keyboard and without WebGL. */
export class FloorPlan {
  constructor(private readonly host: HTMLElement, private readonly graph: Graph, private readonly events: FloorPlanEvents) {}

  render(view: FloorPlanView): void {
    const { building } = this.graph;
    const focused = (document.activeElement as HTMLElement | null)?.closest?.('[data-key]')?.getAttribute('data-key');
    const { width, depth } = building.size;
    const y = (value: number) => depth - value; // SVG y points down
    const svg = el('svg', { viewBox: `-2 -2 ${width + 4} ${depth + 4}`, class: 'plan-svg', role: 'group', 'aria-label': `${floorName(building, view.floor)} 평면도` });
    const startSpace = building.nodes[view.start].spaceId;

    for (const space of building.spaces.filter((s) => s.floor === view.floor)) {
      const blocked = view.blocked.has(space.id);
      const status = `${blocked ? ', 위험 구역' : ''}${space.id === startSpace ? ', 출발 위치' : ''}`;
      const group = this.button(svg, space.id, space.name + status, () => this.events.onSpace(space.id));
      const corridor = space.kind === 'CORRIDOR';
      el('polygon', {
        points: space.polygon.map(([px, py]) => `${px},${y(py)}`).join(' '),
        class: ['space', corridor && 'corridor', blocked && 'blocked', space.id === startSpace && 'start'].filter(Boolean).join(' '),
      }, group);
      if (!corridor || blocked) this.label(group, space, blocked, y);
    }

    for (const run of runsOnFloor(building, pathFrom(view.plan, view.start), view.floor)) {
      el('polyline', { class: 'route', points: run.map((n) => `${n.x},${y(n.y)}`).join(' ') }, svg);
    }

    const nodeById = (id: string) => building.nodes[this.graph.indexOf.get(id)!];
    for (const exit of building.exits) {
      const node = nodeById(exit.nodeId);
      if (node.floor === view.floor) this.exit(svg, exit.name, node.x, y(node.y));
    }
    for (const sign of building.signs.filter((s) => nodeById(s.nodeId).floor === view.floor)) {
      const node = nodeById(sign.nodeId);
      this.sign(svg, sign, node.x, y(node.y), view);
    }
    const start = building.nodes[view.start];
    if (start.floor === view.floor) el('circle', { class: 'me', cx: start.x, cy: y(start.y), r: 1.2 }, svg);

    this.host.replaceChildren(svg);
    if (focused) this.host.querySelector<SVGElement>(`[data-key="${CSS.escape(focused)}"]`)?.focus();
  }

  /** A small green door on the outer wall, with its name outside the building where there is room. */
  private exit(svg: Element, name: string, x: number, y: number): void {
    const onSide = x === 0 || x === this.graph.building.size.width;
    el('rect', { class: 'exit', x: x - (onSide ? 0.5 : 1.4), y: y - (onSide ? 1.4 : 0.5), width: onSide ? 1 : 2.8, height: onSide ? 2.8 : 1 }, svg)
      .append(Object.assign(el('title', {}), { textContent: name }));
  }

  private sign(svg: Element, sign: Sign, x: number, y: number, view: FloorPlanView): void {
    const direction = signDirection(this.graph, view.plan, sign);
    const group = this.button(svg, sign.id, `유도등 ${sign.id}: ${HEADLINE[direction]}`, () => this.events.onSign(sign.id));
    group.classList.add('sign');
    group.classList.toggle('none', direction === 'NO_ROUTE');
    group.classList.toggle('selected', sign.id === view.signId);
    el('circle', { class: 'hit', cx: x, cy: y, r: 2.6 }, group); // easier to tap than the visible sign
    el('circle', { class: 'face', cx: x, cy: y, r: 1.35 }, group);
    // The plan is north-up, so the arrow is turned back from the reader's view to the compass.
    const turn = direction === 'NO_ROUTE' ? 45 : ARROW_TURN[direction] + sign.facing;
    const shape = direction === 'NO_ROUTE' ? 'M0-.75V.75M-.75 0H.75' : 'M0 .75V-.75M-.6-.15 0-.75.6-.15';
    el('path', { d: shape, transform: `translate(${x} ${y}) rotate(${turn})` }, group);
  }

  private label(group: Element, space: Space, blocked: boolean, y: (value: number) => number): void {
    const xs = space.polygon.map(([px]) => px);
    const ys = space.polygon.map(([, py]) => py);
    const middle = { x: (Math.min(...xs) + Math.max(...xs)) / 2, y: y((Math.min(...ys) + Math.max(...ys)) / 2) };
    const narrow = Math.max(...xs) - Math.min(...xs) < 7;
    // Routes run from the middle of a room to its door, so the name moves to the opposite side.
    const shift = middle.y < this.graph.building.size.depth / 3 ? -2.6 : 3;
    const words = blocked ? ['위험'] : narrow ? space.name.split(' ') : [space.name];
    words.forEach((word, i) => {
      const line = middle.y + shift + (i - (words.length - 1) / 2) * 2.3;
      el('text', { x: middle.x, y: line, class: blocked ? 'blocked' : '' }, group).textContent = word;
    });
  }

  private button(parent: Element, key: string, label: string, action: () => void): SVGGElement {
    const group = el('g', { role: 'button', tabindex: 0, 'aria-label': label, 'data-key': key }, parent);
    group.addEventListener('click', action);
    group.addEventListener('keydown', (event) => {
      if (event.key !== 'Enter' && event.key !== ' ') return;
      event.preventDefault();
      action();
    });
    return group;
  }
}

function floorName(building: Building, id: string): string {
  return building.floors.find((floor) => floor.id === id)!.name;
}
