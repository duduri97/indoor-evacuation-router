import { planRoutes, type Graph, type Plan } from './routing';

export interface PlanState { revision: number; blocked: string[]; plan: Plan }

export interface WatchEvents {
  /** Hazards were changed elsewhere, or this is the first plan after a failed start. */
  onChange(state: PlanState): void;
  onConnection(connected: boolean): void;
  /** Signs that have not confirmed the current plan. */
  onSigns(missing: number, total: number): void;
}

/** Where plans come from: calculated in the browser (public demo) or by the server. */
export interface PlanSource {
  load(): Promise<PlanState>;
  /** Rejects with `ConflictError` when someone else changed the hazards first. */
  replaceHazards(expectedRevision: number, blocked: string[]): Promise<PlanState>;
  watch(currentRevision: () => number | undefined, events: WatchEvents): void;
  boardUrl?(signId: string, revision: number): string;
}

export class ConflictError extends Error {}

export class LocalSource implements PlanSource {
  private revision = 0;

  constructor(private readonly graph: Graph, private blocked: string[] = []) {}

  load = async (): Promise<PlanState> => this.state();

  async replaceHazards(_expected: number, blocked: string[]): Promise<PlanState> {
    this.blocked = blocked;
    this.revision += 1;
    return this.state();
  }

  watch(): void {} // nobody else can change it

  private state(): PlanState {
    return { revision: this.revision, blocked: [...this.blocked], plan: planRoutes(this.graph, this.blocked) };
  }
}

interface PlanView {
  revision: number;
  blockedSpaceIds: string[];
  nodes: { id: string; distanceMm: number | null; nextNodeId: string | null }[];
}

export class ServerSource implements PlanSource {
  /** Goes up when a save starts and when it ends, so answers that crossed a save can be dropped. */
  private saves = 0;

  constructor(private readonly graph: Graph, private readonly base = '/api', private readonly timeoutMs = 5000) {}

  async load(): Promise<PlanState> {
    return this.toState(await this.request<PlanView>('/plan'));
  }

  async replaceHazards(expectedRevision: number, blocked: string[]): Promise<PlanState> {
    this.saves += 1;
    try {
      return this.toState(await this.request<PlanView>('/hazards', {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ expectedRevision, blockedSpaceIds: blocked }),
      }));
    } finally {
      this.saves += 1;
    }
  }

  watch(currentRevision: () => number | undefined, events: WatchEvents, everyMs = 2000): void {
    const repeat = async () => {
      if (!document.hidden) await this.check(currentRevision, events);
      setTimeout(repeat, everyMs);
    };
    setTimeout(repeat, everyMs);
    document.addEventListener('visibilitychange', () => {
      if (!document.hidden) void this.check(currentRevision, events);
    });
  }

  async check(currentRevision: () => number | undefined, events: WatchEvents): Promise<void> {
    const saves = this.saves;
    try {
      const { revision } = await this.request<{ revision: number }>('/hazards');
      const changed = revision !== currentRevision() ? await this.load() : undefined;
      const signs = await this.request<{ upToDate: boolean }[]>('/signs');
      events.onConnection(true);
      if (saves !== this.saves) return;
      if (changed) events.onChange(changed);
      events.onSigns(signs.filter((sign) => !sign.upToDate).length, signs.length);
    } catch {
      events.onConnection(false); // the next check tries again
    }
  }

  boardUrl = (signId: string, revision: number): string => `${this.base}/boards/${signId}.png?width=960&r=${revision}`;

  private async request<T>(path: string, init?: RequestInit): Promise<T> {
    const response = await fetch(this.base + path, { ...init, signal: AbortSignal.timeout(this.timeoutMs) });
    if (response.status === 409) throw new ConflictError();
    if (!response.ok) throw new Error(`HTTP ${response.status}`);
    return response.json();
  }

  private toState(view: PlanView): PlanState {
    const byId = new Map(view.nodes.map((node) => [node.id, node]));
    const nodes = this.graph.building.nodes.map((node) => byId.get(node.id)!);
    return {
      revision: view.revision,
      blocked: view.blockedSpaceIds,
      plan: {
        distanceMm: nodes.map((node) => node.distanceMm),
        next: nodes.map((node) => (node.nextNodeId === null ? -1 : this.graph.indexOf.get(node.nextNodeId)!)),
      },
    };
  }
}
