// Generates the fictional sample building and the answer file used by both test suites.
//   node data/generate-building.mjs
// Everything here is synthetic. Local coordinates are metres; lengths are whole millimetres
// so that Java and TypeScript add them up without rounding differences.
import { writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const WIDTH = 60;
const STAIR_RUN_MM = 9500;

const FLOORS = [
  { id: 'F1', name: '1층', elevation: 0, height: 4.2 },
  { id: 'F2', name: '2층', elevation: 4.2, height: 4.2 },
  { id: 'F3', name: '3층', elevation: 8.4, height: 4.2 },
];

const ROOM_NAMES = {
  F1: { S: ['안내실', '카페', '로비', '물품보관소', '방재실'], N: ['전시실 1', '전시실 2', '준비실', '체험실', '창고'], M1: '화장실', HALL: '중앙 홀', M3: '사무실' },
  F2: { S: ['강의실 1', '강의실 2', '열람실', '강의실 3', '강의실 4'], N: ['연습실 1', '연습실 2', '휴게실', '녹음실', '기계실'], M1: '화장실', HALL: '다목적 홀', M3: '자료실' },
  F3: { S: ['작업실 1', '작업실 2', '회의실', '작업실 3', '작업실 4'], N: ['세미나실 1', '세미나실 2', '라운지', '서버실', '비품실'], M1: '화장실', HALL: '공연 연습장', M3: '운영실' },
};

const spaces = [];
const nodes = [];
const links = [];
const exits = [];
const signs = [];
const nodeById = new Map();

const rect = (x0, y0, x1, y1) => [[x0, y0], [x1, y0], [x1, y1], [x0, y1]];

function space(floor, key, name, kind, box) {
  const id = `${floor}-${key}`;
  spaces.push({ id, floor, name, kind, polygon: rect(...box) });
  return id;
}

function node(floor, key, spaceId, x, y, kind) {
  const n = { id: `${floor}:${key}`, floor, spaceId, x, y, kind };
  nodes.push(n);
  nodeById.set(n.id, n);
  return n.id;
}

function link(a, b, kind = 'WALK', lengthMm) {
  const p = nodeById.get(a);
  const q = nodeById.get(b);
  const mm = lengthMm ?? Math.round(Math.hypot(p.x - q.x, p.y - q.y) * 1000);
  links.push({ from: a, to: b, lengthMm: mm, kind });
}

for (const { id: f } of FLOORS) {
  const names = ROOM_NAMES[f];

  // Two long corridors, each cut into three pieces so that a fire can close one piece only.
  const segments = [['W', 0, 21], ['C', 21, 39], ['E', 39, WIDTH]];
  for (const [side, y0, label] of [['CS', 10, '남쪽 복도'], ['CN', 23, '북쪽 복도']]) {
    for (const [seg, x0, x1] of segments) {
      const part = { W: '서편', C: '중앙', E: '동편' }[seg];
      space(f, `${side}-${seg}`, `${label} ${part}`, 'CORRIDOR', [x0, y0, x1, y0 + 3]);
    }
  }
  const segmentOf = (side, x) => `${f}-${side}-${x < 21 ? 'W' : x < 39 ? 'C' : 'E'}`;

  // Four short passages join the two corridors.
  const passages = [['P1', 0, '서쪽 끝 통로'], ['P2', 18, '서쪽 통로'], ['P3', 39, '동쪽 통로'], ['P4', 57, '동쪽 끝 통로']];
  const doorXs = [6, 18, 30, 42, 54];
  const passXs = passages.map(([, x0]) => x0 + 1.5);
  const corridorXs = [...new Set([...doorXs, ...passXs])].sort((a, b) => a - b);

  for (const [side, y] of [['CS', 11.5], ['CN', 24.5]]) {
    let previous = null;
    for (const x of corridorXs) {
      const id = node(f, `${side}@${x}`, segmentOf(side, x), x, y, 'CORRIDOR');
      if (previous) link(previous, id);
      previous = id;
    }
  }

  for (const [key, x0, name] of passages) {
    const sid = space(f, key, name, 'CORRIDOR', [x0, 13, x0 + 3, 23]);
    const mid = node(f, `${key}@mid`, sid, x0 + 1.5, 18, 'CORRIDOR');
    link(`${f}:CS@${x0 + 1.5}`, mid);
    link(mid, `${f}:CN@${x0 + 1.5}`);
  }

  // Ten outer rooms: door node on the wall, centre node inside. Both belong to the room.
  for (let i = 0; i < 5; i += 1) {
    for (const [side, y0, doorY, centreY, corridor] of [['S', 0, 10, 5, 'CS'], ['N', 26, 26, 31, 'CN']]) {
      const name = names[side][i];
      const sid = space(f, `${side}${i + 1}`, name, name === '로비' ? 'LOBBY' : 'ROOM', [i * 12, y0, (i + 1) * 12, y0 + 10]);
      const door = node(f, `${side}${i + 1}@door`, sid, doorXs[i], doorY, 'DOOR');
      const centre = node(f, `${side}${i + 1}@centre`, sid, doorXs[i], centreY, 'ROOM');
      link(centre, door);
      link(door, `${f}:${corridor}@${doorXs[i]}`);
    }
  }

  // Middle block: stairs at both ends, two rooms, and a hall that opens on four sides.
  const middle = (key, name, kind, box, doorX, passage) => {
    const sid = space(f, key, name, kind, box);
    const door = node(f, `${key}@door`, sid, doorX, 18, 'DOOR');
    const centre = node(f, `${key}@centre`, sid, (box[0] + box[2]) / 2, 18, kind === 'STAIR' ? 'STAIR' : 'ROOM');
    link(centre, door);
    link(door, `${f}:${passage}@mid`);
  };
  middle('ST1', '서쪽 계단', 'STAIR', [3, 13, 9, 23], 3, 'P1');
  middle('M1', names.M1, 'ROOM', [9, 13, 18, 23], 18, 'P2');
  middle('M3', names.M3, 'ROOM', [42, 13, 51, 23], 42, 'P3');
  middle('ST2', '동쪽 계단', 'STAIR', [51, 13, 57, 23], 57, 'P4');

  const hall = space(f, 'HALL', names.HALL, 'HALL', [21, 13, 39, 23]);
  const centre = node(f, 'HALL@centre', hall, 30, 18, 'ROOM');
  for (const [key, x, y, target] of [['S', 30, 13, 'CS@30'], ['N', 30, 23, 'CN@30'], ['W', 21, 18, 'P2@mid'], ['E', 39, 18, 'P3@mid']]) {
    const door = node(f, `HALL@door${key}`, hall, x, y, 'DOOR');
    link(centre, door);
    link(door, `${f}:${target}`);
  }

  // One guidance sign per junction. `facing` is the compass direction the reader looks in.
  for (const [side, facing] of [['CS', 0], ['CN', 180]]) {
    passXs.forEach((x, i) => signs.push({ id: `${f}-${side}-${i + 1}`, nodeId: `${f}:${side}@${x}`, facing }));
  }
}

for (const stair of ['ST1', 'ST2']) {
  link(`F2:${stair}@centre`, `F1:${stair}@centre`, 'STAIR', STAIR_RUN_MM);
  link(`F3:${stair}@centre`, `F2:${stair}@centre`, 'STAIR', STAIR_RUN_MM);
}

function exit(id, name, floor, spaceId, x, y, from) {
  const nodeId = node(floor, `EXIT-${id}`, spaceId, x, y, 'EXIT');
  link(from, nodeId);
  exits.push({ id, nodeId, name });
}
exit('A', '정문', 'F1', 'F1-S3', 30, 0, 'F1:S3@centre');
exit('B', '서문', 'F1', 'F1-CN-W', 0, 24.5, 'F1:CN@1.5');
exit('C', '동문', 'F1', 'F1-CS-E', WIDTH, 11.5, 'F1:CS@58.5');
exit('D', '2층 외부 계단', 'F2', 'F2-CN-E', WIDTH, 24.5, 'F2:CN@58.5');

const building = {
  name: '샘플 문화센터',
  notice: '코드로 만든 가상 건물입니다. 실제 대피 안내에 쓰지 않습니다.',
  // Placed on open sea, so it never overlaps a real address.
  crs: { srid: 5186, originEasting: 74000, originNorthing: 400000 },
  size: { width: WIDTH, depth: 36 },
  floors: FLOORS,
  spaces,
  nodes,
  links,
  exits,
  signs,
};

// ---- Answer file: a plain Bellman-Ford, written separately from both routers. ----
const CASES = [
  { name: '위험 구역 없음', blocked: [] },
  { name: '1층 로비 화재', blocked: ['F1-S3'] },
  { name: '2층 남쪽 복도 중앙과 다목적 홀', blocked: ['F2-CS-C', 'F2-HALL'] },
  { name: '동쪽 계단 3개 층', blocked: ['F1-ST2', 'F2-ST2', 'F3-ST2'] },
  { name: '3층 양쪽 계단 (3층 고립)', blocked: ['F3-ST1', 'F3-ST2'] },
  { name: '모든 출구 앞', blocked: ['F1-S3', 'F1-CN-W', 'F1-CS-E', 'F2-CN-E'] },
  { name: '맞닿은 두 구역', blocked: ['F1-CS-E', 'F1-P4', 'F1-S5'] },
];

function bellmanFord(blockedIds) {
  const blocked = new Set(blockedIds);
  const distance = new Map(nodes.map((n) => [n.id, Infinity]));
  for (const e of exits) distance.set(e.nodeId, 0);
  const directed = links.flatMap((l) => [[l.from, l.to, l.lengthMm], [l.to, l.from, l.lengthMm]]);
  for (let changed = true; changed; ) {
    changed = false;
    for (const [from, to, mm] of directed) {
      const a = nodeById.get(from);
      const b = nodeById.get(to);
      if (blocked.has(b.spaceId) && a.spaceId !== b.spaceId) continue; // never walk into a hazard
      if (distance.get(to) + mm < distance.get(from)) {
        distance.set(from, distance.get(to) + mm);
        changed = true;
      }
    }
  }
  return Object.fromEntries([...distance].map(([id, mm]) => [id, mm === Infinity ? null : mm]));
}

// Next step: the neighbour with the smallest total; ties go to the node listed first.
function nextSteps(blockedIds, distance) {
  const blocked = new Set(blockedIds);
  const exitNodes = new Set(exits.map((e) => e.nodeId));
  return Object.fromEntries(nodes.map((a) => {
    if (exitNodes.has(a.id) || distance[a.id] === null) return [a.id, null];
    const options = nodes.flatMap((b) => {
      const l = links.find((k) => (k.from === a.id && k.to === b.id) || (k.to === a.id && k.from === b.id));
      const allowed = l && distance[b.id] !== null && (!blocked.has(b.spaceId) || a.spaceId === b.spaceId);
      return allowed ? [{ id: b.id, total: l.lengthMm + distance[b.id] }] : [];
    });
    return [a.id, options.reduce((best, o) => (o.total < best.total ? o : best)).id];
  }));
}

// Direction as the reader sees it: `facing` is subtracted from the compass bearing of the next step.
function signDirections(next) {
  return Object.fromEntries(signs.map((sign) => {
    const a = nodeById.get(sign.nodeId);
    const b = nodeById.get(next[sign.nodeId]);
    if (!b) return [sign.id, 'NO_ROUTE'];
    const bearing = (Math.atan2(b.x - a.x, b.y - a.y) * 180) / Math.PI;
    const turn = Math.round((((bearing - sign.facing) % 360) + 360) % 360 / 90) % 4;
    return [sign.id, ['FORWARD', 'RIGHT', 'BACK', 'LEFT'][turn]];
  }));
}

const answers = CASES.map((c) => {
  const distanceMm = bellmanFord(c.blocked);
  const nextNodeId = nextSteps(c.blocked, distanceMm);
  return { ...c, distanceMm, nextNodeId, signs: signDirections(nextNodeId) };
});

writeFileSync(join(here, 'sample-building.json'), `${JSON.stringify(building, null, 1)}\n`);
writeFileSync(join(here, 'expected-plans.json'), `${JSON.stringify(answers, null, 1)}\n`);
console.log(`spaces ${spaces.length}, nodes ${nodes.length}, links ${links.length}, exits ${exits.length}, signs ${signs.length}`);
for (const a of answers) {
  const values = Object.values(a.distanceMm);
  console.log(`${a.name}: farthest ${Math.max(...values.filter((v) => v !== null)) / 1000} m, isolated nodes ${values.filter((v) => v === null).length}`);
}
