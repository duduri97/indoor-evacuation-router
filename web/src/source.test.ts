import { afterEach, describe, expect, it, vi } from 'vitest';
import { building } from './building';
import { createGraph, planRoutes } from './routing';
import { ConflictError, ServerSource } from './source';

const graph = createGraph(building);

/** What the server would send for these hazards. */
function planView(revision: number, blockedSpaceIds: string[]) {
  const plan = planRoutes(graph, blockedSpaceIds);
  return {
    revision,
    blockedSpaceIds,
    nodes: building.nodes.map((node, i) => ({
      id: node.id, distanceMm: plan.distanceMm[i], nextNodeId: building.nodes[plan.next[i]]?.id ?? null,
    })),
  };
}

type Answer = { status?: number; body?: unknown } | (() => Promise<Response>);
function answer(routes: Record<string, Answer>) {
  const fetch = vi.fn((url: string, init?: RequestInit) => {
    const found = routes[`${init?.method ?? 'GET'} ${url}`];
    if (!found) return Promise.reject(new TypeError('Failed to fetch'));
    return typeof found === 'function' ? found() : Promise.resolve(Response.json(found.body ?? {}, { status: found.status ?? 200 }));
  });
  vi.stubGlobal('fetch', fetch);
  return fetch;
}
const events = () => ({ onChange: vi.fn(), onConnection: vi.fn(), onSigns: vi.fn() });

afterEach(() => vi.unstubAllGlobals());

describe('ServerSource', () => {
  it('turns the server plan into the same shape as a local plan', async () => {
    answer({ 'GET /api/plan': { body: planView(7, ['F1-S3']) } });

    const state = await new ServerSource(graph).load();

    expect(state).toEqual({ revision: 7, blocked: ['F1-S3'], plan: planRoutes(graph, ['F1-S3']) });
  });

  it('sends the revision it knows and reports a conflict', async () => {
    const fetch = answer({ 'PUT /api/hazards': { status: 409 } });

    await expect(new ServerSource(graph).replaceHazards(3, ['F2-HALL'])).rejects.toBeInstanceOf(ConflictError);
    expect(JSON.parse(String(fetch.mock.calls[0][1]?.body))).toEqual({ expectedRevision: 3, blockedSpaceIds: ['F2-HALL'] });
  });

  it('gives up on a save that is never answered', async () => {
    vi.stubGlobal('fetch', (_: string, init: RequestInit) => new Promise((_resolve, reject) => {
      init.signal!.addEventListener('abort', () => reject(init.signal!.reason));
    }));

    await expect(new ServerSource(graph, '/api', 20).replaceHazards(1, [])).rejects.toThrow();
  });

  it('loads the plan only when the revision changed, and counts signs that lag behind', async () => {
    const fetch = answer({
      'GET /api/hazards': { body: { revision: 8 } },
      'GET /api/plan': { body: planView(8, ['F2-HALL']) },
      'GET /api/signs': { body: [{ upToDate: true }, { upToDate: false }] },
    });
    const source = new ServerSource(graph);
    const first = events();
    await source.check(() => 7, first);
    expect(first.onChange).toHaveBeenCalledWith(expect.objectContaining({ revision: 8, blocked: ['F2-HALL'] }));
    expect(first.onSigns).toHaveBeenCalledWith(1, 2);

    const second = events();
    fetch.mockClear();
    await source.check(() => 8, second);
    expect(second.onChange).not.toHaveBeenCalled();
    expect(fetch.mock.calls.map(([url]) => url)).not.toContain('/api/plan');
  });

  it('says when the server cannot be reached', async () => {
    answer({});
    const seen = events();
    await new ServerSource(graph).check(() => 1, seen);
    expect(seen.onConnection).toHaveBeenCalledExactlyOnceWith(false);
    expect(seen.onChange).not.toHaveBeenCalled();
  });

  it('drops an answer that was on its way while a save finished', async () => {
    let release = () => {};
    const waiting = new Promise<void>((resolve) => { release = resolve; });
    answer({
      'GET /api/hazards': { body: { revision: 5 } },
      'GET /api/plan': async () => { await waiting; return Response.json(planView(5, [])); },
      'GET /api/signs': { body: [] },
      'PUT /api/hazards': { body: planView(6, ['F1-S3']) },
    });
    const source = new ServerSource(graph);
    const seen = events();
    const check = source.check(() => 4, seen);
    await source.replaceHazards(5, ['F1-S3']);
    release();
    await check;
    expect(seen.onChange).not.toHaveBeenCalled();
  });
});
