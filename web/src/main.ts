import './ds-tokens.css';
import './styles.css';
import { building } from './building';
import { FloorPlan } from './floorPlan';
import { createGraph, describePath, exitFrom, pathFrom, planRoutes } from './routing';
import type { BuildingScene } from './scene';
import { ARROW_TURN, HEADLINE, signDirection } from './signs';
import { ConflictError, LocalSource, ServerSource, type PlanSource, type PlanState } from './source';

const PRESETS = [
  { name: '없음', blocked: [] },
  { name: '1층 로비', blocked: ['F1-S3'] },
  { name: '2층 복도와 홀', blocked: ['F2-CS-C', 'F2-HALL'] },
  { name: '동쪽 계단 전체', blocked: ['F1-ST2', 'F2-ST2', 'F3-ST2'] },
  { name: '3층 계단 양쪽', blocked: ['F3-ST1', 'F3-ST2'] },
];

const byId = <T extends HTMLElement>(id: string) => document.getElementById(id) as T;
const graph = createGraph(building);
const spaceById = new Map(building.spaces.map((space) => [space.id, space]));
const floorName = new Map(building.floors.map((floor) => [floor.id, floor.name]));

// ---- State. The address keeps it, so a link opens the same situation. ----
const query = new URLSearchParams(location.search);
const known = (id: string) => spaceById.has(id);
const initialBlocked = query.has('fire') ? [...new Set(query.get('fire')!.split(','))].filter(known) : ['F1-S3'];
let start = startNodeOf(known(query.get('from') ?? '') ? query.get('from')! : 'F2-N1');
let floor = building.nodes[start].floor;
let signId = '';
let state: PlanState; // missing until the first plan has loaded; the controls stay hidden until then
let scene: BuildingScene | undefined;
let busy = false;

const source: PlanSource = import.meta.env.MODE === 'server' ? new ServerSource(graph) : new LocalSource(graph, initialBlocked);
const floorPlan = new FloorPlan(byId('floor-plan'), graph, { onSpace: chooseSpace, onSign: (id) => { signId = id; render(); } });

/** The middle of a room, or the first point of a corridor piece. */
function startNodeOf(spaceId: string): number {
  const inside = building.nodes.map((node, i) => ({ node, i })).filter(({ node }) => node.spaceId === spaceId);
  return (inside.find(({ node }) => node.kind === 'ROOM' || node.kind === 'STAIR') ?? inside[Math.floor(inside.length / 2)]).i;
}

/** The first sign people pass on their way out, or any sign on the starting floor. */
function signNearStart(): string {
  const onTheWay = pathFrom(state.plan, start).map((i) => building.nodes[i].id);
  const signs = building.signs.filter((sign) => building.nodes[graph.indexOf.get(sign.nodeId)!].floor === floor);
  return (signs.filter((sign) => onTheWay.includes(sign.nodeId))
    .sort((a, b) => onTheWay.indexOf(a.nodeId) - onTheWay.indexOf(b.nodeId))[0] ?? signs[0]).id;
}

function chooseSpace(spaceId: string): void {
  const mode = document.querySelector<HTMLInputElement>('input[name=mode]:checked')!.value;
  showFloor(spaceById.get(spaceId)!.floor);
  if (mode === 'start') {
    start = startNodeOf(spaceId);
    signId = signNearStart();
    render();
    return;
  }
  const blocked = new Set(state.blocked);
  if (!blocked.delete(spaceId)) blocked.add(spaceId);
  void setHazards([...blocked]);
}

function showFloor(id: string): void {
  if (floor === id) return;
  floor = id;
  signId = signId.replace(/^F\d+/, id);
}

async function setHazards(blocked: string[]): Promise<void> {
  if (busy) return; // the previous change has not been confirmed yet
  busy = true;
  const slow = setTimeout(() => { byId('blocked').textContent = '저장하는 중…'; }, 200);
  try {
    state = await source.replaceHazards(state.revision, blocked);
  } catch (error) {
    // After a timeout the server may have saved it or not, so its current state decides in every case.
    try {
      state = await source.load();
      toast(error instanceof ConflictError
        ? '다른 사람이 먼저 바꿨습니다. 최신 상태를 불러왔으니 확인하고 다시 지정하세요.'
        : '저장 결과를 확인하지 못했습니다. 서버의 현재 상태를 불러왔으니 확인하고 다시 지정하세요.');
    } catch {
      setConnected(false);
    }
  } finally {
    clearTimeout(slow);
    busy = false;
    render();
  }
}

function setConnected(connected: boolean): void {
  const host = byId('offline');
  host.hidden = connected;
  if (connected) return;
  host.textContent = state
    ? '서버와 연결이 끊겼습니다. 표시된 경로가 최신이 아닐 수 있습니다.'
    : '서버에 연결하지 못했습니다. 연결되면 경로를 표시합니다.';
}

function render(): void {
  const blocked = new Set(state.blocked);
  scene?.update({ plan: state.plan, blocked, start });
  floorPlan.render({ floor, plan: state.plan, blocked, start, signId });
  renderHazards(blocked);
  renderRoute(blocked);
  renderBoard();
  document.querySelectorAll<HTMLInputElement>('input[name=floor]').forEach((input) => { input.checked = input.value === floor; });
  const link = new URLSearchParams({ fire: state.blocked.join(','), from: building.nodes[start].spaceId });
  history.replaceState(null, '', `?${link.toString().replaceAll('%2C', ',')}`);
}

function renderHazards(blocked: ReadonlySet<string>): void {
  const same = (ids: string[]) => ids.length === blocked.size && ids.every((id) => blocked.has(id));
  byId('presets').querySelectorAll('button').forEach((button, i) => button.setAttribute('aria-pressed', String(same(PRESETS[i].blocked))));
  const names = state.blocked.map(spaceLabel);
  byId('blocked').replaceChildren(...(names.length ? [node('b', `${names.length}곳`), ` ${names.join(', ')}`] : ['지정한 곳이 없습니다.']));
}

function renderRoute(blocked: ReadonlySet<string>): void {
  const host = node('div', '');
  buildRoute(host, blocked);
  // Screen readers announce this area, so it is left alone when nothing changed.
  if (byId('route').innerHTML !== host.innerHTML) byId('route').replaceChildren(...host.childNodes);
}

function buildRoute(host: HTMLElement, blocked: ReadonlySet<string>): void {
  const from = building.nodes[start].spaceId;
  const parts: HTMLElement[] = [node('p', `${spaceLabel(from)}에서 출발`, 'route-from')];
  const exit = exitFrom(graph, state.plan, start);
  if (!exit) {
    const box = node('div', '안전한 경로가 없습니다', 'route-none');
    box.append(node('small', '위험 구역을 지나지 않고 나갈 수 있는 길이 없습니다.'));
    host.replaceChildren(...parts, box);
    return;
  }
  const main = node('p', '', 'route-main');
  main.append(node('strong', `${metres(state.plan.distanceMm[start]!)} m`), node('span', exit.name));
  parts.push(main);
  if (blocked.has(from)) parts.push(node('p', '위험 구역 안에서 출발합니다. 밖으로 나가는 길만 안내합니다.', 'warn'));

  const steps = node('ol', '', 'steps');
  for (const { floor: name, spaces } of describePath(building, pathFrom(state.plan, start))) {
    const item = node('li', '');
    item.append(node('b', name), node('span', spaces.join(' → ')));
    steps.append(item);
  }
  parts.push(steps, comparison());
  host.replaceChildren(...parts);
}

/** What the same search gives when it counts links instead of metres. */
function comparison(): HTMLElement {
  const byLinks = planRoutes(graph, state.blocked, 'links');
  const extra = byLinks.distanceMm[start]! - state.plan.distanceMm[start]!;
  const line = node('p', '', 'compare');
  if (extra === 0) {
    line.textContent = '길이 대신 구간 수가 가장 적은 길을 골라도 여기서는 같은 거리입니다.';
  } else {
    line.append('길이 대신 구간 수가 가장 적은 길을 고르면 ', node('b', `${metres(extra)} m 더 멉니다`), ` (${exitFrom(graph, byLinks, start)!.name}, ${metres(byLinks.distanceMm[start]!)} m).`);
  }
  return line;
}

function renderBoard(): void {
  const sign = building.signs.find(({ id }) => id === signId)!;
  const at = graph.indexOf.get(sign.nodeId)!;
  const direction = signDirection(graph, state.plan, sign);
  const exit = exitFrom(graph, state.plan, at);
  const place = node('p', `${spaceLabel(building.nodes[at].spaceId)} · ${sign.facing === 0 ? '북쪽' : '남쪽'}을 보고 읽는 유도등`, 'board-place');
  const summary = exit ? `${HEADLINE[direction]}. ${exit.name}까지 ${metres(state.plan.distanceMm[at]!)} m` : HEADLINE[direction];

  if (source.boardUrl) {
    const image = new Image(960, 540);
    image.className = 'board-img';
    image.alt = summary;
    image.src = source.boardUrl(sign.id, state.revision);
    byId('board').replaceChildren(place, image);
    return;
  }
  const board = node('div', '', exit ? 'board' : 'board none');
  board.innerHTML = direction === 'NO_ROUTE'
    ? '<svg viewBox="-60 -60 120 120" aria-hidden="true"><path d="M-36-36 36 36M36-36-36 36" stroke="#fff" stroke-width="18"/></svg>'
    : `<svg viewBox="-60 -60 120 120" aria-hidden="true"><path transform="rotate(${ARROW_TURN[direction]})" d="M0-50 43-5H16V50H-16V-5H-43Z" fill="#fff"/></svg>`;
  const text = node('div', '');
  text.append(node('strong', HEADLINE[direction]), exit ? `${exit.name}까지 ${metres(state.plan.distanceMm[at]!)} m` : '관리자의 안내를 따르세요');
  board.append(text);
  byId('board').replaceChildren(place, board);
}

function spaceLabel(id: string): string {
  const space = spaceById.get(id)!;
  return `${floorName.get(space.floor)} ${space.name}`;
}

function metres(mm: number): string {
  return (mm / 1000).toFixed(1).replace(/\.0$/, '');
}

function node<K extends keyof HTMLElementTagNameMap>(tag: K, text: string, className = ''): HTMLElementTagNameMap[K] {
  const element = document.createElement(tag);
  element.textContent = text;
  if (className) element.className = className;
  return element;
}

let toastTimer = 0;
function toast(message: string): void {
  const host = byId('toast');
  host.textContent = message;
  host.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = window.setTimeout(() => { host.hidden = true; }, 5000);
}

function buildControls(): void {
  byId('presets').append(...PRESETS.map(({ name, blocked }) => {
    const button = node('button', name, 'chip');
    button.type = 'button';
    button.addEventListener('click', () => void setHazards(blocked));
    return button;
  }));
  byId('floors').append(...building.floors.toReversed().map(({ id, name }) => {
    const label = node('label', '');
    const input = node('input', '');
    Object.assign(input, { type: 'radio', name: 'floor', value: id });
    input.addEventListener('change', () => { showFloor(id); render(); });
    label.append(input, node('span', name));
    return label;
  }));
  byId('home').addEventListener('click', () => scene?.home());
}

function showSignState(missing: number, total: number): void {
  const host = byId('signs-state');
  const text = missing ? `유도등 ${total}개 중 ${missing}개가 아직 새 방향을 받지 못했습니다.` : `유도등 ${total}개가 모두 새 방향을 받았습니다.`;
  host.hidden = false;
  host.classList.toggle('missing', missing > 0);
  if (host.textContent !== text) host.textContent = text;
}

function showFirst(first: PlanState): void {
  state = first;
  signId = signNearStart();
  document.querySelector('main')!.dataset.state = 'ready';
  render();
}

async function begin(): Promise<void> {
  buildControls();
  source.watch(() => state?.revision, {
    onChange: (latest) => {
      if (!state) showFirst(latest);
      else {
        state = latest;
        render();
      }
    },
    onConnection: setConnected,
    onSigns: showSignState,
  });
  try {
    showFirst(await source.load());
  } catch {
    setConnected(false);
  }
  try {
    const { BuildingScene } = await import('./scene');
    scene = new BuildingScene(byId('scene'), graph, (spaceId) => { if (state) chooseSpace(spaceId); });
    if (state) render();
  } catch (error) {
    console.warn('3D view is not available', error);
    byId('home').hidden = true;
    byId('scene').replaceChildren(node('p', '이 브라우저에서는 3D 화면을 열 수 없습니다. 평면도에서 같은 기능을 쓸 수 있습니다.', 'scene-fallback'));
  }
}

void begin();
