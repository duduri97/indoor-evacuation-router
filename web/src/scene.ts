import * as THREE from 'three';
import { OrbitControls } from 'three/addons/controls/OrbitControls.js';
import { CSS2DObject, CSS2DRenderer } from 'three/addons/renderers/CSS2DRenderer.js';
import type { Building, BuildingNode } from './building';
import { pathFrom, type Graph, type Plan } from './routing';
import { buildWalls } from './walls';

export interface SceneView { plan: Plan; blocked: ReadonlySet<string>; start: number }

/** Floors are drawn far apart, so that no floor hides the one below. */
const FLOOR_GAP = 26;
const WALL_HEIGHT = 1.5;
const COLOR = { room: 0xffffff, corridor: 0xdedad5, stair: 0xf1efec, hazard: 0xf43f5e, wall: 0xb9b3ac, route: 0x047857, flow: 0x10b981, start: 0x18181b };

export class BuildingScene {
  private readonly renderer: THREE.WebGLRenderer;
  private readonly labels = new CSS2DRenderer();
  private readonly scene = new THREE.Scene();
  private readonly camera = new THREE.PerspectiveCamera(28, 1, 1, 900);
  private readonly controls: OrbitControls;
  private readonly tiles = new Map<string, THREE.Mesh<THREE.BoxGeometry, THREE.MeshLambertMaterial>>();
  private readonly flow: THREE.InstancedMesh;
  private readonly flowNodes: number[];
  private readonly runners: THREE.InstancedMesh;
  private readonly pin = new THREE.Mesh(new THREE.SphereGeometry(1.1, 20, 14), new THREE.MeshLambertMaterial({ color: COLOR.start }));
  private readonly hoverLabel = label('hover', '');
  private route?: THREE.Mesh;
  private curve?: THREE.CurvePath<THREE.Vector3>;
  private readonly still = matchMedia('(prefers-reduced-motion: reduce)');
  private readonly raycaster = new THREE.Raycaster();
  private hovered = '';

  constructor(private readonly host: HTMLElement, private readonly graph: Graph, onSpace: (spaceId: string) => void) {
    this.renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true });
    this.renderer.setPixelRatio(Math.min(devicePixelRatio, 2));
    this.renderer.domElement.setAttribute('aria-hidden', 'true'); // the floor plan has the same information
    this.labels.domElement.style.cssText = 'position:absolute;inset:0;pointer-events:none';
    this.labels.domElement.setAttribute('aria-hidden', 'true');
    host.append(this.renderer.domElement, this.labels.domElement);

    const sun = new THREE.DirectionalLight(0xffffff, 1.7);
    sun.position.set(-40, 90, 60);
    this.scene.add(new THREE.HemisphereLight(0xffffff, 0xd6d3d1, 2.1), sun);
    this.addBuilding(graph.building);

    const arrow = new THREE.ConeGeometry(0.55, 1.7, 4).rotateX(Math.PI / 2); // tip towards +z, as lookAt expects
    this.flowNodes = graph.building.nodes.flatMap((node, i) => (node.kind === 'CORRIDOR' ? [i] : []));
    this.flow = new THREE.InstancedMesh(arrow, new THREE.MeshLambertMaterial({ color: COLOR.flow }), this.flowNodes.length);
    this.runners = new THREE.InstancedMesh(arrow.clone().scale(1.5, 1.5, 1.5), new THREE.MeshLambertMaterial({ color: 0xffffff, emissive: 0x065f46 }), 12);
    this.flow.frustumCulled = false;
    this.runners.frustumCulled = false;
    this.pin.add(label('start', '출발'));
    this.pin.children[0].position.y = 3;
    this.scene.add(this.flow, this.runners, this.pin, this.hoverLabel);
    this.hoverLabel.visible = false;

    this.controls = new OrbitControls(this.camera, this.renderer.domElement);
    this.controls.maxPolarAngle = Math.PI / 2 - 0.05;
    this.controls.enablePan = false;
    this.controls.enableZoom = matchMedia('(min-width: 981px)').matches; // on phones the page scrolls instead
    this.renderer.domElement.style.touchAction = '';
    this.bindPointer(onSpace);

    new ResizeObserver(() => this.resize()).observe(host);
    this.resize();
    this.home();
    this.renderer.setAnimationLoop((time) => this.frame(time));
  }

  update(view: SceneView): void {
    const { building } = this.graph;
    for (const space of building.spaces) {
      const tile = this.tiles.get(space.id)!;
      const blocked = view.blocked.has(space.id);
      tile.material.color.set(blocked ? COLOR.hazard : tile.userData.color);
      tile.scale.y = blocked ? 5 : 1;
    }
    this.pin.position.copy(this.position(building.nodes[view.start], 1.6));

    const matrix = new THREE.Object3D();
    this.flowNodes.forEach((index, i) => {
      const next = view.plan.next[index];
      matrix.position.copy(this.position(building.nodes[index], 0.9));
      matrix.scale.setScalar(next < 0 ? 0 : 1);
      if (next >= 0) matrix.lookAt(this.position(building.nodes[next], 0.9));
      matrix.updateMatrix();
      this.flow.setMatrixAt(i, matrix.matrix);
    });
    this.flow.instanceMatrix.needsUpdate = true;

    if (this.route) {
      this.scene.remove(this.route);
      this.route.geometry.dispose();
      (this.route.material as THREE.Material).dispose();
    }
    this.route = undefined;
    this.curve = undefined;
    const points = pathFrom(view.plan, view.start).map((i) => this.position(building.nodes[i], 1.6));
    this.runners.visible = points.length > 1;
    if (points.length > 1) {
      this.curve = new THREE.CurvePath<THREE.Vector3>();
      for (let i = 1; i < points.length; i += 1) this.curve.add(new THREE.LineCurve3(points[i - 1], points[i]));
      const tubes = new THREE.TubeGeometry(this.curve as unknown as THREE.Curve<THREE.Vector3>, points.length * 14, 0.42, 8);
      this.route = new THREE.Mesh(tubes, new THREE.MeshLambertMaterial({ color: COLOR.route }));
      this.scene.add(this.route);
    }
  }

  /** Fits the whole building into the free part of the screen, between the side panels. */
  home(): void {
    const { floors, size } = this.graph.building;
    const top = (floors.length - 1) * FLOOR_GAP + 4;
    const middle = new THREE.Vector3(0, top / 2, 0);
    const direction = new THREE.Vector3(-0.42, 0.6, 0.9).normalize();
    const { left, right } = this.freeArea();
    const camera = new THREE.PerspectiveCamera(this.camera.fov, (right - left) / this.host.clientHeight, 1, 900);
    // 9 m more on the east side leaves room for the floor names.
    const corners = [-size.width / 2, size.width / 2 + 9].flatMap((x) => [-1, 1].flatMap((z) => [0, top].map((y) => (
      new THREE.Vector3(x, y, (z * size.depth) / 2)))));
    let distance = 200;
    for (let i = 0; i < 6; i += 1) { // perspective makes this inexact, so it is repeated a few times
      camera.position.copy(middle).addScaledVector(direction, distance);
      camera.lookAt(middle);
      camera.updateMatrixWorld();
      const reach = Math.max(...corners.map((corner) => {
        const p = corner.clone().project(camera);
        return Math.max(Math.abs(p.x), Math.abs(p.y));
      }));
      distance *= reach / 0.92;
    }
    this.controls.target.copy(middle);
    this.camera.position.copy(camera.position);
    this.controls.minDistance = distance * 0.35;
    this.controls.maxDistance = distance * 1.6;
    this.controls.update();
  }

  /** Left and right edge of the part that no panel covers, in pixels from the left of the canvas. */
  private freeArea(): { left: number; right: number } {
    const box = this.host.getBoundingClientRect();
    const left = document.querySelector('.col-left')!.getBoundingClientRect().right - box.left;
    const right = document.querySelector('.col-right')!.getBoundingClientRect().left - box.left;
    return right - left > 100 ? { left, right } : { left: 0, right: box.width };
  }

  private addBuilding(building: Building): void {
    const tileMaterial = (color: number) => new THREE.MeshLambertMaterial({ color });
    for (const space of building.spaces) {
      const xs = space.polygon.map(([x]) => x);
      const ys = space.polygon.map(([, y]) => y);
      const w = Math.max(...xs) - Math.min(...xs);
      const d = Math.max(...ys) - Math.min(...ys);
      const color = space.kind === 'CORRIDOR' ? COLOR.corridor : space.kind === 'STAIR' ? COLOR.stair : COLOR.room;
      const tile = new THREE.Mesh(new THREE.BoxGeometry(w, 0.3, d).translate(0, 0.15, 0), tileMaterial(color));
      const centre = { floor: space.floor, x: Math.min(...xs) + w / 2, y: Math.min(...ys) + d / 2 };
      tile.position.copy(this.position(centre, 0));
      tile.userData = { spaceId: space.id, name: space.name, color };
      this.tiles.set(space.id, tile);
      this.scene.add(tile);
    }
    const walls = buildWalls(building);
    const mesh = new THREE.InstancedMesh(new THREE.BoxGeometry(1, 1, 1), tileMaterial(COLOR.wall), walls.length);
    const matrix = new THREE.Object3D();
    walls.forEach((wall, i) => {
      matrix.position.copy(this.position(wall, WALL_HEIGHT / 2 + 0.3));
      matrix.scale.set(wall.alongX ? wall.length : 0.25, WALL_HEIGHT, wall.alongX ? 0.25 : wall.length);
      matrix.updateMatrix();
      mesh.setMatrixAt(i, matrix.matrix);
    });
    mesh.frustumCulled = false;
    this.scene.add(mesh);

    for (const floor of building.floors) {
      const text = label('floor', floor.name);
      text.position.copy(this.position({ floor: floor.id, x: building.size.width + 3, y: -2 }, 1));
      this.scene.add(text);
    }
    for (const exit of building.exits) {
      const text = label('exit', exit.name);
      text.position.copy(this.position(building.nodes[this.graph.indexOf.get(exit.nodeId)!], 4));
      this.scene.add(text);
    }
  }

  /** Local metres to scene units: x to the east, z to the south, floors stacked along y. */
  private position(at: Pick<BuildingNode, 'floor' | 'x' | 'y'>, height: number): THREE.Vector3 {
    const { size, floors } = this.graph.building;
    const level = floors.findIndex((floor) => floor.id === at.floor);
    return new THREE.Vector3(at.x - size.width / 2, level * FLOOR_GAP + height, size.depth / 2 - at.y);
  }

  private bindPointer(onSpace: (spaceId: string) => void): void {
    const canvas = this.renderer.domElement;
    let down: { x: number; y: number } | undefined;
    canvas.addEventListener('pointerdown', (event) => { down = { x: event.clientX, y: event.clientY }; });
    canvas.addEventListener('pointerup', (event) => {
      if (event.button !== 0) return;
      const moved = !down || Math.hypot(event.clientX - down.x, event.clientY - down.y) > 6;
      down = undefined;
      const hit = moved ? undefined : this.pick(event);
      if (hit) onSpace(hit.userData.spaceId);
    });
    canvas.addEventListener('pointermove', (event) => {
      const hit = event.pointerType === 'mouse' && !event.buttons ? this.pick(event) : undefined;
      const id: string = hit?.userData.spaceId ?? '';
      if (id === this.hovered) return;
      this.hovered = id;
      canvas.style.cursor = id ? 'pointer' : 'grab';
      this.hoverLabel.visible = Boolean(id);
      if (hit) {
        this.hoverLabel.element.textContent = hit.userData.name;
        this.hoverLabel.position.copy(hit.position);
      }
    });
    canvas.addEventListener('pointerleave', () => {
      this.hovered = '';
      this.hoverLabel.visible = false;
    });
  }

  private pick(event: PointerEvent): THREE.Object3D | undefined {
    const box = this.renderer.domElement.getBoundingClientRect();
    const point = new THREE.Vector2(((event.clientX - box.left) / box.width) * 2 - 1, 1 - ((event.clientY - box.top) / box.height) * 2);
    this.raycaster.setFromCamera(point, this.camera);
    return this.raycaster.intersectObjects([...this.tiles.values()], false)[0]?.object;
  }

  private resize(): void {
    const { clientWidth, clientHeight } = this.host;
    if (!clientWidth || !clientHeight) return;
    this.renderer.setSize(clientWidth, clientHeight);
    this.labels.setSize(clientWidth, clientHeight);
    this.camera.aspect = clientWidth / clientHeight;
    // The side panels differ in width, so the picture is shifted to the middle of the free part.
    const { left, right } = this.freeArea();
    this.camera.setViewOffset(clientWidth, clientHeight, (clientWidth - left - right) / 2, 0, clientWidth, clientHeight);
    this.camera.updateProjectionMatrix();
  }

  private frame(time: number): void {
    if (this.curve) {
      const length = this.curve.getLength();
      const matrix = new THREE.Object3D();
      const spacing = Math.max(length / this.runners.count, 7);
      for (let i = 0; i < this.runners.count; i += 1) {
        const offset = this.still.matches ? spacing / 2 : ((time / 1000) * 6) % spacing;
        const at = i * spacing + offset;
        matrix.scale.setScalar(at < length ? 1 : 0);
        if (at < length) {
          matrix.position.copy(this.curve.getPointAt(at / length));
          matrix.lookAt(matrix.position.clone().add(this.curve.getTangentAt(at / length)));
        }
        matrix.updateMatrix();
        this.runners.setMatrixAt(i, matrix.matrix);
      }
      this.runners.instanceMatrix.needsUpdate = true;
    }
    this.renderer.render(this.scene, this.camera);
    this.labels.render(this.scene, this.camera);
  }
}

function label(kind: string, text: string): CSS2DObject {
  const element = document.createElement('div');
  element.className = `label ${kind}`;
  element.textContent = text;
  return new CSS2DObject(element);
}
