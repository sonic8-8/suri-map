import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { act, cleanup, renderHook, waitFor } from '@testing-library/react';
import { createElement, type ReactNode } from 'react';
import type { Map as MapLibreMap } from 'maplibre-gl';
import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest';

import { ApiHttpError } from '../../shared/api/client';
import type { IncidentBoardResponse } from '../../shared/api/incidentBoardResponse';
import { markBoardPathSourceCurrent, recordBoardOpenClicked } from '../../shared/model/boardMeasurement';
import { createIncidentScopedFallbackBoard } from '../../features/situationBoard/presentation/constants/mockSituationBoard';
import {
  openIncidentBoardEventStream,
  type BoardEventEnvelope,
} from '../../features/board/api/incidentBoardEventStream';
import { incidentBoardQueryKeys, boardSlotsWithoutPaths } from '../../features/board/api/incidentBoardApi';
import { refreshSituationBoards } from './refreshSituationBoards';
import { shouldSubscribeIncidentBoardEvents, useSituationBoardData } from './useSituationBoardData';

const { pathPageState } = vi.hoisted(() => ({ pathPageState: { paths: [] as unknown[], hasMoreSegments: false } }));

// HTTP 페이지 실행은 별도 QueryClient 검사로 다루고, 여기서는 수신 자료의 화면 연결을 검증한다.
vi.mock('../../features/path/api/searchPathPagesApi', async () => {
  const { useQueryClient } = await import('@tanstack/react-query');
  return {
    // 실제 훅처럼 받은 자료를 Query cache에 둔다. 계측은 idle 때 이 캐시가 render의 자료와 같은지 확인한다.
    useSearchPathPages: (incidentId: string) => {
      const client = useQueryClient();
      const key = ['searchPathPages', incidentId];
      const cached = client.getQueryData<{ paths: unknown[]; hasMoreSegments: boolean }>(key);
      const data =
        cached?.paths === pathPageState.paths && cached.hasMoreSegments === pathPageState.hasMoreSegments
          ? cached
          : client.setQueryData(key, { paths: pathPageState.paths, hasMoreSegments: pathPageState.hasMoreSegments });
      return { data, isError: false };
    },
    searchPathPagesKey: (incidentId: string) => ['searchPathPages', incidentId],
    refreshSearchPathPages: vi.fn(),
    restrictSearchPathPages: vi.fn(),
  };
});

const { fetchBoard } = vi.hoisted(() => {
  const fetchBoard = vi.fn<typeof fetch>();
  vi.stubGlobal('fetch', fetchBoard);
  return { fetchBoard };
});
vi.mock('../../features/board/api/incidentBoardEventStream', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../features/board/api/incidentBoardEventStream')>()),
  openIncidentBoardEventStream: vi.fn(),
}));

let queryClient: QueryClient;

beforeEach(() => {
  pathPageState.paths = [];
  pathPageState.hasMoreSegments = false;
  queryClient = new QueryClient({
    defaultOptions: { queries: { staleTime: Infinity, gcTime: Infinity, retry: false } },
  });
  vi.spyOn(queryClient, 'invalidateQueries');
  queryClient.setQueryData(
    incidentBoardQueryKeys.detail({ incidentId: 'incident-001', includeSlots: boardSlotsWithoutPaths }),
    boardResponse({}),
  );
  fetchBoard.mockImplementation(() => new Promise<Response>(() => {}));
});

function renderBoardHook<Result, Props>(callback: (props: Props) => Result, options?: { initialProps: Props }) {
  return renderHook(callback, {
    ...options,
    wrapper: ({ children }: { children: ReactNode }) =>
      createElement(QueryClientProvider, { client: queryClient }, children),
  });
}

afterEach(() => {
  cleanup();
  queryClient.clear();
  vi.useRealTimers();
  vi.unstubAllGlobals();
  vi.resetAllMocks();
});

test('조회 중 여러 변경을 받으면, 현재 요청을 유지하고 성공 후 한 번 더 조회한다', async () => {
  // given: 실제 QueryClient와 상황판을 연결하고 HTTP 응답만 보류한다.
  const responses: Array<(response: Response) => void> = [];
  fetchBoard.mockImplementation(() => new Promise<Response>((resolve) => responses.push(resolve)));
  vi.mocked(openIncidentBoardEventStream).mockReturnValue({ closed: new Promise<void>(() => {}), close: vi.fn() });
  const { result, rerender } = renderBoardHook(
    ({ refreshVersion }) => useSituationBoardData('incident-001', [], refreshVersion),
    {
      initialProps: { refreshVersion: 0 },
    },
  );
  const subscription = vi.mocked(openIncidentBoardEventStream).mock.calls[0][0];

  // when: 이벤트 48건과 구역 저장이 첫 재조회가 끝나기 전에 겹친다.
  act(() => {
    for (let index = 0; index < 48; index += 1) {
      subscription.onEvent(
        { ...boardEvent(), eventId: `event-${index}` },
        { lastEventId: `${index + 1}`, eventType: 'PERSON_FOUND' },
      );
    }
  });
  rerender({ refreshVersion: 1 });

  // then: HTTP 요청은 하나만 진행하고, 완료 뒤 후속 조회로 최신 버전을 반영한다.
  expect(fetchBoard).toHaveBeenCalledTimes(1);
  await act(async () => responses[0](Response.json({ ...boardResponse({}), boardResponseVersion: 2 })));
  await waitFor(() => expect(fetchBoard).toHaveBeenCalledTimes(2));
  await act(async () => responses[1](Response.json({ ...boardResponse({}), boardResponseVersion: 3 })));
  await waitFor(() => expect(result.current.apiBoard?.boardResponseVersion).toBe(3));
  expect(fetchBoard).toHaveBeenCalledTimes(2);
});

test('조회 중 화면을 떠나면, HTTP 요청을 취소하고 대기 중 변경을 다시 조회하지 않는다', async () => {
  // given: 변경 알림을 받아 재조회 중인 화면이다.
  vi.mocked(openIncidentBoardEventStream).mockReturnValue({ closed: new Promise<void>(() => {}), close: vi.fn() });
  const { unmount } = renderBoardHook(() => useSituationBoardData('incident-001', []));
  const subscription = vi.mocked(openIncidentBoardEventStream).mock.calls[0][0];
  act(() => {
    subscription.onEvent(boardEvent(), { lastEventId: '901', eventType: 'PERSON_FOUND' });
  });
  const signal = fetchBoard.mock.calls[0][1]?.signal;

  // when: 같은 조회를 쓰는 마지막 화면을 닫는다.
  await act(async () => unmount());

  // then: 브라우저 요청도 취소하며 후속 요청을 남기지 않는다.
  expect(signal?.aborted).toBe(true);
  expect(fetchBoard).toHaveBeenCalledTimes(1);
});

test('같은 조회를 쓰는 화면이 남아 있으면, 진행 중 요청과 후속 갱신을 유지한다', async () => {
  // given: 두 화면이 같은 캐시를 사용하고 일반 재조회가 이미 진행 중이다.
  const responses: Array<(response: Response) => void> = [];
  fetchBoard.mockImplementation(() => new Promise<Response>((resolve) => responses.push(resolve)));
  vi.mocked(openIncidentBoardEventStream).mockReturnValue({ closed: new Promise<void>(() => {}), close: vi.fn() });
  const first = renderBoardHook(() => useSituationBoardData('incident-001', []));
  const second = renderBoardHook(() => useSituationBoardData('incident-001', []));
  void queryClient.refetchQueries({
    queryKey: incidentBoardQueryKeys.detail({ incidentId: 'incident-001', includeSlots: boardSlotsWithoutPaths }),
    exact: true,
  });
  const subscription = vi.mocked(openIncidentBoardEventStream).mock.calls[0][0];
  act(() => subscription.onEvent(boardEvent(), { lastEventId: '901', eventType: 'PERSON_FOUND' }));
  const signal = fetchBoard.mock.calls[0][1]?.signal;

  // when: 한 화면만 나간 뒤 기존 요청을 완료한다.
  first.unmount();
  expect(signal?.aborted).toBe(false);
  expect(fetchBoard).toHaveBeenCalledTimes(1);
  await act(async () => responses[0](Response.json({ ...boardResponse({}), boardResponseVersion: 2 })));

  // then: 남은 화면이 같은 요청을 이어받고 추가 변경도 후속 조회로 반영한다.
  await waitFor(() => expect(fetchBoard).toHaveBeenCalledTimes(2));
  await act(async () => responses[1](Response.json({ ...boardResponse({}), boardResponseVersion: 3 })));
  await waitFor(() => expect(second.result.current.apiBoard?.boardResponseVersion).toBe(3));
  expect(fetchBoard).toHaveBeenCalledTimes(2);
});

test('후속 조회 중 새 변경이 와도, 이미 반영한 저장 작업의 완료를 미루지 않는다', async () => {
  // given: SSE 재조회 중 저장 작업도 상황판 갱신을 기다린다.
  const responses: Array<(response: Response) => void> = [];
  fetchBoard.mockImplementation(() => new Promise<Response>((resolve) => responses.push(resolve)));
  vi.mocked(openIncidentBoardEventStream).mockReturnValue({ closed: new Promise<void>(() => {}), close: vi.fn() });
  const { result } = renderBoardHook(() => useSituationBoardData('incident-001', []));
  const subscription = vi.mocked(openIncidentBoardEventStream).mock.calls[0][0];
  act(() =>
    subscription.onEvent(
      { ...boardEvent(), eventId: 'event-before-save' },
      { lastEventId: '900', eventType: 'PERSON_FOUND' },
    ),
  );
  let saveRefreshCompleted = false;
  void refreshSituationBoards(queryClient, { incidentId: 'incident-001' }).then(() => {
    saveRefreshCompleted = true;
  });
  await act(async () => responses[0](Response.json({ ...boardResponse({}), boardResponseVersion: 2 })));
  await waitFor(() => expect(fetchBoard).toHaveBeenCalledTimes(2));
  expect(saveRefreshCompleted).toBe(false);

  // when: 저장 이후의 후속 조회 중에 또 다른 변경이 도착한다.
  act(() => subscription.onEvent(boardEvent(), { lastEventId: '901', eventType: 'PERSON_FOUND' }));
  expect(fetchBoard).toHaveBeenCalledTimes(2);
  await act(async () => responses[1](Response.json({ ...boardResponse({}), boardResponseVersion: 3 })));

  // then: 저장 결과는 완료하고, 새 변경만 세 번째 조회로 반영한다.
  await waitFor(() => expect(saveRefreshCompleted).toBe(true));
  expect(fetchBoard).toHaveBeenCalledTimes(3);
  await act(async () => responses[2](Response.json({ ...boardResponse({}), boardResponseVersion: 4 })));
  await waitFor(() => expect(result.current.apiBoard?.boardResponseVersion).toBe(4));
  expect(fetchBoard).toHaveBeenCalledTimes(3);
});

test.each([401, 403])(
  '재조회 대기 중 SSE가 HTTP %s로 거부되면, 진행 중 요청과 후속 조회를 취소한다',
  async (status) => {
    // given: 현재 요청 뒤에 변경 반영용 후속 조회가 대기한다.
    vi.mocked(openIncidentBoardEventStream).mockReturnValue({ closed: new Promise<void>(() => {}), close: vi.fn() });
    renderBoardHook(() => useSituationBoardData('incident-001', []));
    const subscription = vi.mocked(openIncidentBoardEventStream).mock.calls[0][0];
    act(() => {
      subscription.onEvent(boardEvent(), { lastEventId: '901', eventType: 'PERSON_FOUND' });
    });
    const signal = fetchBoard.mock.calls[0][1]?.signal;

    // when: SSE 인증과 권한 검사가 거부된다.
    await act(async () => subscription.onError?.(new ApiHttpError(status, 'forbidden', {})));

    // then: 늦게 남은 갱신 요청도 시작하지 않는다.
    expect(signal?.aborted).toBe(true);
    expect(fetchBoard).toHaveBeenCalledTimes(1);
  },
);

test('조회가 실패하면, 대기 중 변경으로 즉시 재요청하지 않고 이전 자료와 오류를 표시한다', async () => {
  // given: 첫 재조회 중 여러 변경이 도착했다.
  const responses: Array<(response: Response) => void> = [];
  fetchBoard.mockImplementation(() => new Promise<Response>((resolve) => responses.push(resolve)));
  vi.mocked(openIncidentBoardEventStream).mockReturnValue({ closed: new Promise<void>(() => {}), close: vi.fn() });
  const { result } = renderBoardHook(() => useSituationBoardData('incident-001', []));
  const subscription = vi.mocked(openIncidentBoardEventStream).mock.calls[0][0];
  act(() => {
    subscription.onEvent(boardEvent(), { lastEventId: '901', eventType: 'PERSON_FOUND' });
  });

  // when: 진행 중이던 조회가 HTTP 500으로 실패한다.
  await act(async () => responses[0](Response.json({ error: 'server_error' }, { status: 500 })));

  // then: 새 이벤트가 재시도 대기를 우회하지 않고, 자동 복구 후 미반영 변경도 조회한다.
  await waitFor(() => expect(result.current.syncStatus?.tone).toBe('error'));
  expect(result.current.apiBoard?.boardResponseVersion).toBe(1);
  expect(fetchBoard).toHaveBeenCalledTimes(1);
  act(() =>
    subscription.onEvent({ ...boardEvent(), eventId: 'next-event' }, { lastEventId: '902', eventType: 'PERSON_FOUND' }),
  );
  expect(fetchBoard).toHaveBeenCalledTimes(1);
  await waitFor(() => expect(fetchBoard).toHaveBeenCalledTimes(2), { timeout: 2500 });
  await act(async () => responses[1](Response.json({ ...boardResponse({}), boardResponseVersion: 2 })));
  await waitFor(() => expect(fetchBoard).toHaveBeenCalledTimes(3));
  await act(async () => responses[2](Response.json({ ...boardResponse({}), boardResponseVersion: 3 })));
  await waitFor(() => expect(result.current.apiBoard?.boardResponseVersion).toBe(3));
  expect(result.current.syncStatus).toBeNull();
  expect(fetchBoard).toHaveBeenCalledTimes(3);
});

test.each(['INCIDENT_CLOSED', 'INCIDENT_PURGED'])(
  '조회 중 %s가 도착하면, 구독은 바로 닫고 후속 조회에서 종료 상태를 반영한다',
  async (eventType) => {
    // given: 지도 재조회 응답을 기다리고 있다.
    const responses: Array<(response: Response) => void> = [];
    fetchBoard.mockImplementation(() => new Promise<Response>((resolve) => responses.push(resolve)));
    const close = vi.fn();
    vi.mocked(openIncidentBoardEventStream).mockReturnValue({ closed: new Promise<void>(() => {}), close });
    const { result } = renderBoardHook(() => useSituationBoardData('incident-001', []));
    const subscription = vi.mocked(openIncidentBoardEventStream).mock.calls[0][0];
    act(() =>
      subscription.onEvent(
        { ...boardEvent(), eventId: 'event-before-close' },
        { lastEventId: '900', eventType: 'PERSON_FOUND' },
      ),
    );

    // when: 기존 응답보다 늦게 종료 이벤트가 도착한다.
    act(() => subscription.onEvent({ ...boardEvent(), type: eventType }, { lastEventId: '901', eventType }));

    // then: 구독을 즉시 닫고, 종료 전 응답 뒤에 최종 상태를 한 번 더 조회한다.
    expect(close).toHaveBeenCalledTimes(1);
    expect(fetchBoard).toHaveBeenCalledTimes(1);
    await act(async () => responses[0](Response.json(boardResponse({}))));
    await waitFor(() => expect(fetchBoard).toHaveBeenCalledTimes(2));
    await act(async () =>
      responses[1](
        Response.json(
          boardResponse({
            incident_terminal: [
              {
                incidentId: 'incident-001',
                terminalStatus: eventType === 'INCIDENT_PURGED' ? 'PURGED' : 'CLOSED',
                closedStatus: eventType === 'INCIDENT_PURGED' ? 'purged' : 'closed',
                writeDisabledReason: eventType === 'INCIDENT_PURGED' ? 'purged' : 'incident_closed',
                localPurgeState: 'not_started',
              },
            ],
          }),
        ),
      ),
    );
    await waitFor(() => expect(shouldSubscribeIncidentBoardEvents(result.current.apiBoard)).toBe(false));
    expect(fetchBoard).toHaveBeenCalledTimes(2);
  },
);

test('SSE 계측을 켜면 중복 수신도 기록하되 같은 이벤트의 재조회는 반복하지 않는다', () => {
  // given: 계측 수집기를 연결한 상황판이다.
  vi.mocked(openIncidentBoardEventStream).mockReturnValue({ closed: new Promise<void>(() => {}), close: vi.fn() });
  const records: Array<{ stage: string; duplicate: boolean; eventId: string }> = [];
  const collect = (event: Event) => {
    if (event instanceof CustomEvent && event.detail.stage === 'sse_received') records.push(event.detail);
  };
  window.__SURI_MAP_MEASUREMENT_ENABLED__ = true;
  window.addEventListener('suri-map:board-measurement', collect);
  try {
    renderBoardHook(() => useSituationBoardData('incident-001', []));
    const subscription = vi.mocked(openIncidentBoardEventStream).mock.calls[0][0];
    const event = { ...boardEvent(), payload: { version: 7, coordinates: [127, 35] } };

    // when: 같은 SSE 이벤트를 두 번 수신한다.
    subscription.onEvent(event, { lastEventId: '901', eventType: event.type });
    subscription.onEvent(event, { lastEventId: '901', eventType: event.type });

    // then: 수신 2회와 실제 재조회 요청 1회를 구분하고 payload를 기록하지 않는다.
    expect(records.map((record) => record.duplicate)).toEqual([false, true]);
    expect(records.every((record) => record.stage === 'sse_received' && record.eventId === event.eventId)).toBe(true);
    expect(queryClient.invalidateQueries).toHaveBeenCalledTimes(1);
    expect(records[0]).toMatchObject({ sourceEntityType: 'marker', sourceEntityId: 'marker-001', sourceVersion: 7 });
    expect(JSON.stringify(records)).not.toContain('payload');
    expect(JSON.stringify(records)).not.toContain('coordinates');
  } finally {
    delete window.__SURI_MAP_MEASUREMENT_ENABLED__;
    window.removeEventListener('suri-map:board-measurement', collect);
  }
});

test.each([
  { hasMoreSegments: true, expected: 0 },
  { hasMoreSegments: false, expected: 1 },
])(
  '상황판 열기 뒤 남은 최초 이력이 $hasMoreSegments 이면, 경로 반영 뒤 idle에서 끝 시점을 $expected건 기록한다',
  ({ hasMoreSegments, expected }) => {
    // given: 계측을 켜고 상황판 열기를 누른 뒤, 경로 source가 이미 받은 자료를 반영한 지도다.
    vi.mocked(openIncidentBoardEventStream).mockReturnValue({ closed: new Promise<void>(() => {}), close: vi.fn() });
    pathPageState.hasMoreSegments = hasMoreSegments;
    const stages: string[] = [];
    const collect = (event: Event) => {
      if (event instanceof CustomEvent) stages.push(event.detail.stage);
    };
    const idleListeners: Array<() => void> = [];
    const map = {
      once: (name: string, listener: () => void) => {
        if (name === 'idle') idleListeners.push(listener);
      },
      triggerRepaint: vi.fn(),
    } as unknown as MapLibreMap;
    window.__SURI_MAP_MEASUREMENT_ENABLED__ = true;
    window.addEventListener('suri-map:board-measurement', collect);
    try {
      recordBoardOpenClicked('incident-001', 1);
      markBoardPathSourceCurrent(map, true);

      // when: 상황판 화면이 경로 조회 상태를 렌더하고 지도가 idle이 된다.
      renderBoardHook(() => useSituationBoardData('incident-001', []));
      idleListeners.splice(0).forEach((listener) => listener());

      // then: 이력을 모두 받은 상태일 때만 끝 시점이 남는다.
      expect(stages.filter((stage) => stage === 'all_paths_map_idle')).toHaveLength(expected);
    } finally {
      delete window.__SURI_MAP_MEASUREMENT_ENABLED__;
      window.removeEventListener('suri-map:board-measurement', collect);
    }
  },
);

describe('상황판 열기 추적의 정리', () => {
  let ends: Array<Record<string, unknown>> = [];
  let idleListeners: Array<() => void> = [];
  const collect = (event: Event) => {
    if (event instanceof CustomEvent && event.detail.stage === 'all_paths_map_idle') ends.push(event.detail);
  };
  const map = {
    once: (name: string, listener: () => void) => {
      if (name === 'idle') idleListeners.push(listener);
    },
    triggerRepaint: () => {},
  } as unknown as MapLibreMap;
  const idle = () => idleListeners.splice(0).forEach((listener) => listener());
  beforeEach(() => {
    ends = [];
    idleListeners = [];
    vi.mocked(openIncidentBoardEventStream).mockReturnValue({ closed: new Promise<void>(() => {}), close: vi.fn() });
    window.__SURI_MAP_MEASUREMENT_ENABLED__ = true;
    window.addEventListener('suri-map:board-measurement', collect);
  });
  afterEach(() => {
    delete window.__SURI_MAP_MEASUREMENT_ENABLED__;
    window.removeEventListener('suri-map:board-measurement', collect);
  });

  test('이력을 다 받기 전에 상황판을 떠나면, 클릭 없이 다시 연 상황판의 시각을 끝 시점으로 기록하지 않는다', async () => {
    // given: 상황판 열기를 누르고, 이력을 다 받기 전에 상황판을 떠났다.
    recordBoardOpenClicked('incident-001', 1);
    pathPageState.hasMoreSegments = true;
    const first = renderBoardHook(() => useSituationBoardData('incident-001', []));
    first.unmount();
    await Promise.resolve();

    // when: 상세 화면 이동처럼 클릭 없이 같은 상황판을 다시 열고, 이력을 모두 받아 지도가 idle이 된다.
    pathPageState.hasMoreSegments = false;
    markBoardPathSourceCurrent(map, true);
    renderBoardHook(() => useSituationBoardData('incident-001', []));
    idle();

    // then: 이전 열기의 끝 시점으로 남기지 않는다.
    expect(ends).toHaveLength(0);
  });

  test('열어 둔 상황판이 다른 사건으로 바뀌면, 바뀐 사건의 시각을 이전 사건의 끝 시점으로 기록하지 않는다', () => {
    // given: 사건 1의 상황판 열기를 누르고, 이력을 다 받기 전이다.
    queryClient.setQueryData(
      incidentBoardQueryKeys.detail({ incidentId: 'incident-002', includeSlots: boardSlotsWithoutPaths }),
      { ...boardResponse({}), incidentId: 'incident-002' },
    );
    recordBoardOpenClicked('incident-001', 1);
    pathPageState.hasMoreSegments = true;
    const { rerender } = renderBoardHook(({ incidentId }) => useSituationBoardData(incidentId, []), {
      initialProps: { incidentId: 'incident-001' },
    });

    // when: 사건 2로 바뀐 뒤 이력을 모두 받아 지도가 idle이 된다.
    pathPageState.hasMoreSegments = false;
    markBoardPathSourceCurrent(map, true);
    rerender({ incidentId: 'incident-002' });
    idle();

    // then: 사건 1의 끝 시점으로 남기지 않는다.
    expect(ends).toHaveLength(0);
  });

  test('개발 모드 StrictMode가 상황판을 바로 다시 마운트해도, 클릭한 열기의 끝 시점을 기록한다', async () => {
    // given: 상황판 열기를 누르고 source가 마지막 자료를 반영했다.
    recordBoardOpenClicked('incident-001', 1);
    markBoardPathSourceCurrent(map, true);

    // when: StrictMode로 상황판을 열고 이력을 모두 받은 뒤 지도가 idle이 된다.
    renderHook(() => useSituationBoardData('incident-001', []), {
      reactStrictMode: true,
      wrapper: ({ children }: { children: ReactNode }) =>
        createElement(QueryClientProvider, { client: queryClient }, children),
    });
    await Promise.resolve();
    idle();

    // then: 마운트, 해제, 재마운트 뒤에도 같은 열기의 끝 시점을 남긴다.
    expect(ends).toHaveLength(1);
    expect(ends[0]).toMatchObject({ incidentId: 'incident-001' });
  });
});

test('다른 사건으로 이동하면, 이전 구독을 닫고 수신 순번 없이 연결한다', () => {
  // given: 첫 사건에서 순번 901을 수신한 상황판이다.
  const openStream = vi.mocked(openIncidentBoardEventStream);
  const close = vi.fn();
  openStream.mockImplementation(() => ({ closed: new Promise<void>(() => {}), close }));
  const { rerender } = renderBoardHook(({ incidentId }) => useSituationBoardData(incidentId, []), {
    initialProps: { incidentId: 'incident-001' },
  });
  openStream.mock.calls[0][0].onEvent(boardEvent(), { lastEventId: '901', eventType: 'PERSON_FOUND' });

  // when: 이미 조회된 다른 사건의 상황판으로 이동한다.
  queryClient.setQueryData(
    incidentBoardQueryKeys.detail({ incidentId: 'incident-002', includeSlots: boardSlotsWithoutPaths }),
    { ...boardResponse({}), incidentId: 'incident-002' },
  );
  rerender({ incidentId: 'incident-002' });

  // then: 이전 사건의 순번을 새 사건에 보내지 않는다.
  expect(close).toHaveBeenCalledTimes(1);
  expect(openStream.mock.calls[1][0]).toMatchObject({ incidentId: 'incident-002', lastEventId: null });
});

test('상황판 재연결 대기 중 화면을 떠나면, 타이머와 구독을 정리한다', async () => {
  // given: 첫 연결이 정상 종료돼 재연결을 기다린다.
  vi.useFakeTimers();
  const close = vi.fn();
  vi.mocked(openIncidentBoardEventStream).mockReturnValue({ closed: Promise.resolve(), close });
  const { unmount } = renderBoardHook(() => useSituationBoardData('incident-001', []));
  await act(async () => {
    await vi.advanceTimersByTimeAsync(0);
  });
  expect(vi.getTimerCount()).toBe(1);

  // when: 상황판에서 나간다.
  unmount();

  // then: 예약된 재연결도 남기지 않는다.
  expect(close).toHaveBeenCalledTimes(1);
  expect(vi.getTimerCount()).toBe(0);
});

test.each(['event_stream_error', 'gone_refetch_required'] as const)(
  '%s로 연결이 끊기면 재조회한다. 재전송 불가일 때만 다시 조회한 상황판의 순번으로 다시 연결한다',
  async (reason) => {
    // given: 첫 연결에서 이벤트 901을 수신했다. 다시 조회한 상황판 응답에는 순번 950까지 반영돼 있다.
    vi.useFakeTimers();
    fetchBoard.mockImplementation(async () => Response.json({ ...boardResponse({}), lastSseSequence: 950 }));
    const openStream = vi.mocked(openIncidentBoardEventStream);
    openStream
      .mockImplementation(() => ({ closed: new Promise<void>(() => {}), close: vi.fn() }))
      .mockReturnValueOnce({ closed: Promise.resolve(), close: vi.fn() });
    renderBoardHook(() => useSituationBoardData('incident-001', []));
    const connection = openStream.mock.calls[0][0];
    connection.onEvent(boardEvent(), { lastEventId: '901', eventType: 'PERSON_FOUND' });

    // when: 스트림 오류 또는 재전송 불가를 통보받고 재연결한다.
    connection.onRefetchRequired?.({ reason });
    await act(async () => {
      await vi.advanceTimersByTimeAsync(3_000);
    });

    // then: 현재 상태를 다시 조회하고, 네트워크 오류이면 이어서 수신한다.
    expect(queryClient.invalidateQueries).toHaveBeenCalledTimes(2);
    expect(openStream.mock.calls[1][0].lastEventId).toBe(reason === 'gone_refetch_required' ? '950' : '901');
    // 재연결에서 같은 이벤트가 재전송돼도 중복 반영하지 않는다.
    openStream.mock.calls[1][0].onEvent(boardEvent(), { lastEventId: '902', eventType: 'PERSON_FOUND' });
    expect(queryClient.invalidateQueries).toHaveBeenCalledTimes(2);
  },
);

test.each([401, 403])('상황판 SSE가 HTTP %s로 거부되면, 재연결과 불필요한 재조회를 멈춘다', async (status) => {
  // given: 실제 SSE 전송 코드에 인증·권한 오류 응답을 전달한다.
  vi.useFakeTimers();
  const actual = await vi.importActual<typeof import('../../features/board/api/incidentBoardEventStream')>(
    '../../features/board/api/incidentBoardEventStream',
  );
  vi.mocked(openIncidentBoardEventStream).mockImplementation(actual.openIncidentBoardEventStream);
  const fetchStream = vi.fn(async () => new Response('{}', { status }));
  vi.stubGlobal('fetch', fetchStream);

  // when: 거부된 연결 이후 9초가 지난다.
  renderBoardHook(() => useSituationBoardData('incident-001', []));
  await act(async () => {
    await vi.advanceTimersByTimeAsync(9_000);
  });

  // then: 권한 없는 요청을 반복하지 않는다.
  expect(fetchStream).toHaveBeenCalledTimes(1);
  expect(queryClient.invalidateQueries).not.toHaveBeenCalled();
});

test('재전송 불가 후 다시 연결해도, 연결이 열렸다는 이유로 상황판을 다시 조회하지 않는다', async () => {
  // given: 재전송 불가로 전체 상태를 다시 조회했다. 그 응답에는 순번 950까지 반영돼 있다.
  vi.useFakeTimers();
  fetchBoard.mockImplementation(async () => Response.json({ ...boardResponse({}), lastSseSequence: 950 }));
  const openStream = vi.mocked(openIncidentBoardEventStream);
  openStream
    .mockImplementation(() => ({ closed: new Promise<void>(() => {}), close: vi.fn() }))
    .mockReturnValueOnce({ closed: Promise.resolve(), close: vi.fn() });
  renderBoardHook(() => useSituationBoardData('incident-001', []));
  openStream.mock.calls[0][0].onRefetchRequired?.({ reason: 'gone_refetch_required' });
  expect(queryClient.invalidateQueries).toHaveBeenCalledTimes(1);

  // when: 재연결이 완료된다.
  await act(async () => {
    await vi.advanceTimersByTimeAsync(3_000);
  });
  openStream.mock.calls[1][0].onOpen?.();

  // then: 다시 연결한 요청의 Last-Event-ID는 950이다. 연결이 열렸다는 이유로 상황판 조회가 다시 나가지 않는다.
  expect(openStream.mock.calls[1][0].lastEventId).toBe('950');
  expect(queryClient.invalidateQueries).toHaveBeenCalledTimes(1);
});

test.each(['INCIDENT_CLOSED', 'INCIDENT_PURGED'])(
  '상황판이 %s를 수신하면, 마지막 상태를 조회하고 구독을 중단한다',
  async (eventType) => {
    // given: 연결은 종료되지만 상황판 재조회 응답은 아직 도착하지 않았다.
    vi.useFakeTimers();
    const close = vi.fn();
    const openStream = vi.mocked(openIncidentBoardEventStream);
    openStream.mockReturnValue({ closed: Promise.resolve(), close });
    renderBoardHook(() => useSituationBoardData('incident-001', []));

    // when: 종료 이벤트를 받고 재연결 대기 시간이 지난다.
    openStream.mock.calls[0][0].onEvent({ ...boardEvent(), type: eventType }, { lastEventId: '901', eventType });
    await act(async () => {
      await vi.advanceTimersByTimeAsync(9_000);
    });

    // then: 화면 종료 상태를 갱신하되 연결을 반복하지 않는다.
    expect(queryClient.invalidateQueries).toHaveBeenCalledTimes(1);
    expect(close).toHaveBeenCalledTimes(1);
    expect(openStream).toHaveBeenCalledTimes(1);
  },
);

describe('통신 상태 SSE와 화면 시간 계산', () => {
  // 서버 시각은 브라우저 시각보다 10분 빠르다.
  const BROWSER_NOW = '2026-11-20T00:00:00Z';
  const SERVER_NOW = '2026-11-20T00:10:00Z';
  const NO_ID = '';

  function connectionRow(accountId: string, lastHeartbeatAt: string | null) {
    return {
      id: accountId,
      accountId,
      status: 'ONLINE',
      freshnessStatus: 'ONLINE',
      freshness: 'normal',
      version: 1,
      sequence: 1,
      lastHeartbeatAt,
      lastSyncAt: null,
    };
  }

  function renderConnectionBoard(rows: ReturnType<typeof connectionRow>[], firstClosed?: Promise<void>) {
    vi.useFakeTimers();
    vi.setSystemTime(new Date(BROWSER_NOW));
    queryClient.setQueryData(
      incidentBoardQueryKeys.detail({ incidentId: 'incident-001', includeSlots: boardSlotsWithoutPaths }),
      { ...boardResponse({ connection_status: rows }), serverTs: SERVER_NOW, lastSseSequence: 901 },
    );
    const openStream = vi.mocked(openIncidentBoardEventStream);
    openStream.mockImplementation(() => ({ closed: new Promise<void>(() => {}), close: vi.fn() }));
    if (firstClosed) openStream.mockReturnValueOnce({ closed: firstClosed, close: vi.fn() });
    const hook = renderBoardHook(() => useSituationBoardData('incident-001', []));
    return { ...hook, openStream, connection: () => openStream.mock.calls.at(-1)![0] };
  }

  function rowOf(board: IncidentBoardResponse | null, accountId: string) {
    const rows = (board?.slots.connection_status ?? []) as Array<Record<string, unknown>>;
    return rows.find((row) => row.accountId === accountId);
  }

  function heartbeatEvent(accountId: string, lastHeartbeatAt: string): BoardEventEnvelope {
    return {
      eventId: `heartbeat-${accountId}-${lastHeartbeatAt}`,
      incidentId: 'incident-001',
      type: 'ACCOUNT_HEARTBEAT_UPDATED',
      payloadFormatVersion: 1,
      sourceEntityType: 'account_heartbeat',
      sourceEntityId: accountId,
      occurredAt: lastHeartbeatAt,
      payload: { id: accountId, status: 'ONLINE', version: 2, accountId, lastHeartbeatAt, lastSyncAt: lastHeartbeatAt },
    };
  }

  function snapshotEvent(
    eventId: string,
    serverTime: string,
    accounts: Array<{ accountId: string; lastHeartbeatAt: string | null }>,
  ): BoardEventEnvelope {
    return {
      eventId,
      incidentId: 'incident-001',
      type: 'CONNECTION_STATUS_SNAPSHOT',
      payloadFormatVersion: 1,
      sourceEntityType: 'incident',
      sourceEntityId: 'incident-001',
      occurredAt: serverTime,
      payload: { serverTime, accounts: accounts.map((account) => ({ ...account, lastSyncAt: null })) },
    };
  }

  test('ACCOUNT_HEARTBEAT_UPDATED를 받으면 다시 조회하지 않고 그 계정의 행만 바뀐다. 다른 이벤트는 다시 조회한다', () => {
    // given: 끊김으로 보이는 계정 A와 정상인 계정 B가 있다.
    const { result, connection } = renderConnectionBoard([
      connectionRow('account-a', '2026-11-20T00:00:00Z'),
      connectionRow('account-b', '2026-11-20T00:09:50Z'),
    ]);
    expect(rowOf(result.current.apiBoard, 'account-a')?.freshnessStatus).toBe('LOST');
    const rowB = rowOf(result.current.apiBoard, 'account-b');

    // when: 계정 A의 heartbeat 이벤트를 받는다.
    act(() =>
      connection().onEvent(heartbeatEvent('account-a', SERVER_NOW), {
        lastEventId: NO_ID,
        eventType: 'ACCOUNT_HEARTBEAT_UPDATED',
      }),
    );

    // then: 다시 조회하지 않는다. 계정 A의 행만 정상으로 바뀐다.
    expect(queryClient.invalidateQueries).not.toHaveBeenCalled();
    expect(fetchBoard).not.toHaveBeenCalled();
    expect(rowOf(result.current.apiBoard, 'account-a')).toMatchObject({
      freshnessStatus: 'ONLINE',
      lastHeartbeatAt: SERVER_NOW,
    });
    expect(rowOf(result.current.apiBoard, 'account-b')).toBe(rowB);

    // when & then: 다른 이벤트는 지금처럼 다시 조회한다.
    act(() => connection().onEvent(boardEvent(), { lastEventId: '902', eventType: 'PERSON_FOUND' }));
    expect(queryClient.invalidateQueries).toHaveBeenCalledTimes(1);
  });

  test('새 이벤트 없이 시간이 지나면 60초 뒤 지연, 5분 뒤 끊김으로 바뀐다. 브라우저 시계가 서버와 달라도 서버 시각으로 계산된다', async () => {
    // given: 서버 시각 기준 10초 전에 heartbeat를 받은 계정이다. 브라우저 시계는 서버보다 10분 느리다.
    const { result } = renderConnectionBoard([connectionRow('account-a', '2026-11-20T00:09:50Z')]);
    expect(rowOf(result.current.apiBoard, 'account-a')?.freshnessStatus).toBe('ONLINE');

    // when & then: 49초 뒤에는 정상이고, 50초 뒤(heartbeat에서 60초)에는 지연이다.
    await act(async () => {
      await vi.advanceTimersByTimeAsync(49_000);
    });
    expect(rowOf(result.current.apiBoard, 'account-a')?.freshnessStatus).toBe('ONLINE');
    await act(async () => {
      await vi.advanceTimersByTimeAsync(1_000);
    });
    expect(rowOf(result.current.apiBoard, 'account-a')).toMatchObject({ freshnessStatus: 'STALE', freshness: 'stale' });

    // when & then: heartbeat에서 5분이 지나면 끊김이다.
    await act(async () => {
      await vi.advanceTimersByTimeAsync(239_000);
    });
    expect(rowOf(result.current.apiBoard, 'account-a')?.freshnessStatus).toBe('STALE');
    await act(async () => {
      await vi.advanceTimersByTimeAsync(1_000);
    });
    expect(rowOf(result.current.apiBoard, 'account-a')).toMatchObject({ freshnessStatus: 'LOST', freshness: 'lost' });
  });

  test('상황판 응답보다 이른 heartbeat 시각을 받아도 행이 돌아가지 않는다. 이른 서버 시각을 받아도 시계 보정값은 줄지 않는다', async () => {
    // given: 서버 시각 기준 10초 전에 heartbeat를 받은 계정이다.
    const { result, connection } = renderConnectionBoard([connectionRow('account-a', '2026-11-20T00:09:50Z')]);

    // when: 상황판 응답보다 9분 이른 heartbeat 시각을 담은 이벤트를 받는다.
    act(() =>
      connection().onEvent(heartbeatEvent('account-a', '2026-11-20T00:00:50Z'), {
        lastEventId: NO_ID,
        eventType: 'ACCOUNT_HEARTBEAT_UPDATED',
      }),
    );

    // then: 행의 마지막 heartbeat 시각은 그대로다.
    expect(rowOf(result.current.apiBoard, 'account-a')).toMatchObject({
      lastHeartbeatAt: '2026-11-20T00:09:50Z',
      freshnessStatus: 'ONLINE',
    });

    // then: 보정값이 이른 서버 시각으로 줄었다면 지연 전환이 9분 늦어진다. 그대로면 50초 뒤에 지연이다.
    await act(async () => {
      await vi.advanceTimersByTimeAsync(50_000);
    });
    expect(rowOf(result.current.apiBoard, 'account-a')?.freshnessStatus).toBe('STALE');
  });

  test('CONNECTION_STATUS_SNAPSHOT을 받으면 끊김이던 행이 payload 값으로 바뀐다. 다시 연결할 때 받은 snapshot도 반영된다', async () => {
    // given: 끊김으로 보이는 계정이 있다. 첫 연결은 곧 끊긴다.
    const { result, openStream, connection } = renderConnectionBoard(
      [connectionRow('account-a', null)],
      Promise.resolve(),
    );
    expect(rowOf(result.current.apiBoard, 'account-a')?.freshnessStatus).toBe('LOST');

    // when: 연결 직후 snapshot을 받는다.
    act(() =>
      connection().onEvent(
        snapshotEvent('snapshot-1', SERVER_NOW, [{ accountId: 'account-a', lastHeartbeatAt: '2026-11-20T00:09:40Z' }]),
        { lastEventId: NO_ID, eventType: 'CONNECTION_STATUS_SNAPSHOT' },
      ),
    );

    // then: 다시 조회하지 않고 payload 값으로 정상이 된다.
    expect(rowOf(result.current.apiBoard, 'account-a')).toMatchObject({
      lastHeartbeatAt: '2026-11-20T00:09:40Z',
      freshnessStatus: 'ONLINE',
    });
    expect(queryClient.invalidateQueries).not.toHaveBeenCalled();

    // when: 5분 동안 끊겼다가 다시 연결해 같은 이벤트 ID의 snapshot을 받는다.
    await act(async () => {
      await vi.advanceTimersByTimeAsync(300_000);
    });
    expect(rowOf(result.current.apiBoard, 'account-a')?.freshnessStatus).toBe('LOST');
    act(() =>
      connection().onEvent(
        snapshotEvent('snapshot-1', '2026-11-20T00:15:00Z', [
          { accountId: 'account-a', lastHeartbeatAt: '2026-11-20T00:14:50Z' },
        ]),
        { lastEventId: NO_ID, eventType: 'CONNECTION_STATUS_SNAPSHOT' },
      ),
    );

    // then: 다시 연결할 때 받은 snapshot도 버려지지 않는다.
    expect(openStream).toHaveBeenCalledTimes(2);
    expect(rowOf(result.current.apiBoard, 'account-a')).toMatchObject({
      lastHeartbeatAt: '2026-11-20T00:14:50Z',
      freshnessStatus: 'ONLINE',
    });
  });

  test('통신 상태 두 이벤트를 받아도 마지막 순번과 재연결 때 보내는 Last-Event-ID가 바뀌지 않는다', async () => {
    // given: 순번 901까지 반영한 상황판이다. 첫 연결은 이벤트를 받은 뒤 끊긴다.
    let closeFirst: () => void = () => {};
    const firstClosed = new Promise<void>((resolve) => {
      closeFirst = resolve;
    });
    const { openStream, connection } = renderConnectionBoard([connectionRow('account-a', null)], firstClosed);
    expect(openStream.mock.calls[0][0].lastEventId).toBe('901');

    // when: 두 이벤트를 id 줄 없이 받은 뒤 연결이 끊긴다.
    act(() => {
      connection().onEvent(snapshotEvent('snapshot-1', SERVER_NOW, []), {
        lastEventId: NO_ID,
        eventType: 'CONNECTION_STATUS_SNAPSHOT',
      });
      connection().onEvent(heartbeatEvent('account-a', SERVER_NOW), {
        lastEventId: NO_ID,
        eventType: 'ACCOUNT_HEARTBEAT_UPDATED',
      });
    });
    closeFirst();
    await act(async () => {
      await vi.advanceTimersByTimeAsync(3_000);
    });

    // then: 다시 연결할 때도 순번 901부터 이어 받는다.
    expect(openStream.mock.calls.at(-1)![0].lastEventId).toBe('901');
  });
});

function boardEvent(): BoardEventEnvelope {
  return {
    eventId: '40000000-0000-4000-8000-000000000811',
    incidentId: 'incident-001',
    type: 'PERSON_FOUND',
    payloadFormatVersion: 1,
    sourceEntityType: 'marker',
    sourceEntityId: 'marker-001',
    occurredAt: '2026-09-14T00:00:00Z',
    payload: {},
  };
}

describe('useSituationBoardData', () => {
  test('경로 페이지가 추가되면, 상황판에서도 변경되지 않은 경로 자료를 재사용한다', () => {
    // given: 두 경로가 있는 상황판을 실제 Hook으로 조립한다.
    vi.mocked(openIncidentBoardEventStream).mockReturnValue({ closed: new Promise<void>(() => {}), close: vi.fn() });
    const first = {
      id: 'path-a',
      accountId: 'account-a',
      opId: 'op-001',
      geometry: {
        type: 'LineString',
        coordinates: [
          [127, 37],
          [127.001, 37],
        ],
      },
    };
    const second = { ...first, id: 'path-b', accountId: 'account-b' };
    pathPageState.paths = [first, second];
    const { result, rerender } = renderBoardHook(() => useSituationBoardData('incident-001', []));
    const previous = result.current.board.movementPaths;

    // when: 첫 경로의 좌표만 갱신하고 다시 렌더링한다.
    pathPageState.paths = [
      {
        ...first,
        geometry: {
          type: 'LineString',
          coordinates: [
            [127, 37],
            [127.002, 37],
          ],
        },
      },
      second,
    ];
    rerender();

    // then: 실제 화면용 자료에서도 첫 경로만 바뀌고, 정상 빈 결과는 과거 경로로 채우지 않는다.
    expect(result.current.board.movementPaths[0].coordinates).toEqual([
      [127, 37],
      [127.002, 37],
    ]);
    expect(result.current.board.movementPaths[1]).toBe(previous[1]);
    pathPageState.paths = [];
    rerender();
    expect(result.current.board.movementPaths).toEqual([]);
  });

  test('fallback board does not include placeholder markers', () => {
    const board = createIncidentScopedFallbackBoard('incident-001');

    expect(board.recentMarkers).toEqual([]);
  });

  describe('마커, 구역, 통신 상태가 보이는 상황판을 다시 조회할 때', () => {
    const shownSlots = {
      marker: [
        {
          id: 'marker-001',
          opId: 'op-001',
          markerType: 'CLUE',
          status: 'ACTIVE',
          occurredAt: '2026-05-01T00:00:00Z',
          location: { type: 'Point', coordinates: [127, 37] },
        },
      ],
      area: [
        {
          id: 'area-001',
          opId: 'op-001',
          areaLevel: 'UNIT',
          status: 'ACTIVE',
          geometry: {
            type: 'Polygon',
            coordinates: [
              [
                [127, 37],
                [127.01, 37],
                [127.01, 37.01],
                [127, 37],
              ],
            ],
          },
        },
      ],
      connection_status: [{ id: 'account-a', accountId: 'account-a', freshnessStatus: 'ONLINE' }],
    };

    async function renderShownBoard() {
      vi.mocked(openIncidentBoardEventStream).mockReturnValue({
        closed: new Promise<void>(() => {}),
        close: vi.fn(),
      });
      pathPageState.paths = [
        {
          id: 'path-a',
          accountId: 'account-a',
          opId: 'op-001',
          geometry: {
            type: 'LineString',
            coordinates: [
              [127, 37],
              [127.001, 37],
            ],
          },
        },
      ];
      queryClient.clear();
      fetchBoard.mockImplementationOnce(async () => Response.json(boardResponse(shownSlots)));
      const hook = renderBoardHook(() => useSituationBoardData('incident-001', []));
      await waitFor(() => expect(hook.result.current.board.recentMarkers).toHaveLength(1));
      expect(hook.result.current.board.searchAreaDrafts).toHaveLength(1);
      expect(hook.result.current.board.movementPaths).toHaveLength(1);
      return hook;
    }

    const refetch = () =>
      act(async () => {
        await refreshSituationBoards(queryClient, { incidentId: 'incident-001' });
      });

    test('정상 응답이 비어 있으면, 이전 값을 지우고 요청하지 않은 수색 경로는 경로 조회 결과로 유지한다', async () => {
      // given: 마지막 마커와 구역이 삭제돼 상황판 응답이 비었다.
      const { result } = await renderShownBoard();
      fetchBoard.mockImplementation(async () =>
        Response.json({
          ...boardResponse({ marker: [], area: [], connection_status: [], path: [] }),
          boardResponseVersion: 2,
        }),
      );

      // when: 상황판을 다시 조회한다.
      await refetch();

      // then: 빈 값이 그대로 보이고, 지연이나 실패로 표시하지 않는다.
      await waitFor(() => expect(result.current.apiBoard?.boardResponseVersion).toBe(2));
      expect(result.current.board.recentMarkers).toEqual([]);
      expect(result.current.board.searchAreaDrafts).toEqual([]);
      expect(result.current.apiBoard?.slots.connection_status).toEqual([]);
      expect(result.current.board.movementPaths).toHaveLength(1);
      expect(result.current.syncStatus).toBeNull();
    });

    test('조회가 실패하면, 이전 값을 유지하고 동기화 실패로 표시한다', async () => {
      // given: 서버가 HTTP 500으로 응답한다.
      const { result } = await renderShownBoard();
      fetchBoard.mockImplementation(async () => Response.json({ error: 'server_error' }, { status: 500 }));

      // when: 상황판을 다시 조회한다. 자동 재시도가 이어지므로 끝날 때까지 기다리지 않는다.
      act(() => void refreshSituationBoards(queryClient, { incidentId: 'incident-001' }));

      // then: 마지막으로 받은 값과 실패 표시가 함께 보인다.
      await waitFor(() => expect(result.current.syncStatus?.tone).toBe('error'));
      expect(result.current.board.recentMarkers).toHaveLength(1);
      expect(result.current.board.searchAreaDrafts).toHaveLength(1);
    });

    test('권한이 거부되면, 이전 마커와 구역과 수색 경로를 다시 보여 주지 않는다', async () => {
      // given: 서버가 HTTP 403으로 응답한다.
      const { result } = await renderShownBoard();
      fetchBoard.mockImplementation(async () => Response.json({ error: 'team_not_assigned' }, { status: 403 }));

      // when: 상황판을 다시 조회한다.
      await refetch();

      // then: 위치 정보가 모두 사라진다.
      await waitFor(() => expect(result.current.board.recentMarkers).toEqual([]));
      expect(result.current.board.searchAreaDrafts).toEqual([]);
      expect(result.current.board.movementPaths).toEqual([]);
    });

    test('사건이 종료된 뒤 조회가 실패해도, 종료 전 마커와 구역과 수색 경로로 돌아가지 않는다', async () => {
      // given: 종료된 사건의 응답을 받아 위치 정보를 지운 상황판이다.
      const { result } = await renderShownBoard();
      fetchBoard.mockImplementationOnce(async () =>
        Response.json(
          boardResponse({
            ...shownSlots,
            incident_terminal: [
              {
                incidentId: 'incident-001',
                terminalStatus: 'CLOSED',
                closedStatus: 'closed',
                writeDisabledReason: 'incident_closed',
                localPurgeState: 'not_started',
              },
            ],
          }),
        ),
      );
      await refetch();
      await waitFor(() => expect(result.current.board.recentMarkers).toEqual([]));

      // when: 다음 조회가 HTTP 500으로 실패한다.
      fetchBoard.mockImplementation(async () => Response.json({ error: 'server_error' }, { status: 500 }));
      act(() => void refreshSituationBoards(queryClient, { incidentId: 'incident-001' }));
      await waitFor(() => expect(fetchBoard).toHaveBeenCalledTimes(3));

      // then: 종료 전 위치 정보를 다시 보여 주지 않는다.
      expect(result.current.board.recentMarkers).toEqual([]);
      expect(result.current.board.searchAreaDrafts).toEqual([]);
      expect(result.current.board.movementPaths).toEqual([]);
    });
  });

  test('subscribes board events while incident terminal is open', () => {
    const board = boardResponse({
      incident_terminal: [
        {
          incidentId: 'incident-001',
          terminalStatus: 'OPEN',
          closedStatus: 'not_closed',
          writeDisabledReason: 'none',
          localPurgeState: 'not_started',
        },
      ],
    });

    expect(shouldSubscribeIncidentBoardEvents(board)).toBe(true);
  });

  test('stops board event subscription after incident terminal is closed', () => {
    const board = boardResponse({
      incident_terminal: [
        {
          incidentId: 'incident-001',
          terminalStatus: 'CLOSED',
          closedStatus: 'closed',
          closedAt: '2026-05-20T06:16:39.613400Z',
          writeDisabledReason: 'incident_closed',
          localPurgeState: 'not_started',
        },
      ],
    });

    expect(shouldSubscribeIncidentBoardEvents(board)).toBe(false);
  });
});

function boardResponse(slots: IncidentBoardResponse['slots']): IncidentBoardResponse {
  return {
    incidentId: 'incident-001',
    boardResponseVersion: 1,
    serverTs: '2026-05-01T00:00:00Z',
    activeOpId: 'op-001',
    selectedOpIds: ['op-001'],
    slots,
    sourceVersions: {},
    geometryHash: '',
    sourceHashes: {},
    slotSources: {},
  };
}
