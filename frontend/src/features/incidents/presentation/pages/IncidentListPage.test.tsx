import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, test, vi } from 'vitest';

import { openAssignedIncidentEventStream, type EventStreamMessage } from '../../../../shared/api/eventStream';
import {
  incidentQueryKeys,
  incidentReadApi,
  type ActiveIncidentDetailResponse,
  type IncidentListResponse,
} from '../../../incident/api/incidentReadApi';
import type { LoginAccount } from '../../../login/presentation/types/login';
import { IncidentListPage } from './IncidentListPage';

vi.mock('../../../../shared/api/eventStream', () => ({
  openAssignedIncidentEventStream: vi.fn(async () => undefined),
}));

const importedIncidentId = 'inc-precinct-first-001';

describe('IncidentListPage', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
    vi.mocked(openAssignedIncidentEventStream).mockReset().mockResolvedValue(undefined);
    vi.spyOn(incidentReadApi, 'list');
    vi.spyOn(incidentReadApi, 'detail');
  });

  test('shows a spinner while the incident list is loading', async () => {
    const deferred = createDeferredPromise<IncidentListResponse>();
    vi.mocked(incidentReadApi.list).mockReturnValueOnce(deferred.promise);

    renderIncidentListPage();

    expect(screen.getByRole('status', { name: '사건 목록을 불러오는 중입니다.' })).toBeInTheDocument();
    expect(screen.queryByText('사건 목록을 불러오는 중입니다.')).not.toBeInTheDocument();

    deferred.resolve(incidentListResponse([]));

    await screen.findByText('진행 중인 운영 사건이 없습니다.');
  });

  test('uses incident detail fields to enrich list cards', async () => {
    vi.mocked(incidentReadApi.list).mockResolvedValueOnce(incidentListResponse([importedIncident()]));
    vi.mocked(incidentReadApi.detail).mockResolvedValueOnce(activeIncidentDetail());

    renderIncidentListPage();

    await screen.findByText('광산구 실종 신고');
    expect(incidentReadApi.detail).toHaveBeenCalledWith(importedIncidentId);
    expect(screen.getByText('마지막 확인 장소')).toBeInTheDocument();
    expect(screen.getByText('광산구 월곡동')).toBeInTheDocument();
    expect(screen.getByText('마지막 확인 시각')).toBeInTheDocument();
    expect(screen.getByText('2026-05-14 10:00')).toBeInTheDocument();
    expect(screen.getByText('실종자 홍길동')).toBeInTheDocument();
    expect(screen.getByText('파출소 1')).toBeInTheDocument();
    expect(screen.getByText('광산 수색팀')).toBeInTheDocument();
    expect(screen.getByText('2026-05-14 09:30')).toBeInTheDocument();
  });

  test('keeps list cards visible when detail enrichment fails', async () => {
    vi.mocked(incidentReadApi.list).mockResolvedValueOnce(incidentListResponse([importedIncident()]));
    vi.mocked(incidentReadApi.detail).mockRejectedValueOnce(new Error('detail failed'));

    renderIncidentListPage();

    await screen.findByText('기존 목록 제목');
    expect(screen.getByText('마지막 확인 장소')).toBeInTheDocument();
    expect(screen.getByText('마지막 확인 시각')).toBeInTheDocument();
    expect(screen.getByText('v1')).toBeInTheDocument();
  });

  test('does not show manual incident import controls in the operational incident list', async () => {
    vi.mocked(incidentReadApi.list).mockResolvedValueOnce(incidentListResponse([]));

    renderIncidentListPage();

    expect(await screen.findByText('mock 112에서 배정된 사건은 자동으로 반영됩니다.')).toBeInTheDocument();
    expect(incidentReadApi.list).toHaveBeenCalledTimes(1);
    expect(screen.queryByRole('button', { name: '사건 가져오기' })).not.toBeInTheDocument();
    expect(screen.queryByRole('dialog', { name: '사건 가져오기' })).not.toBeInTheDocument();
  });

  test.each(['INCIDENT_CREATED', 'INCIDENT_ASSIGNMENT_CHANGED'])(
    '%s 이벤트를 받으면 목록과 상세 Query 캐시가 갱신되고, 기존 카드를 유지한 채 새 카드가 나온다',
    async (type) => {
      // given: 사건 한 건이 표시되어 있고, 새 사건의 상세 응답은 아직 오지 않는다.
      const newIncidentId = 'inc-new-002';
      const newDetail = createDeferredPromise<ActiveIncidentDetailResponse>();
      vi.mocked(incidentReadApi.list).mockResolvedValueOnce(incidentListResponse([importedIncident()]));
      vi.mocked(incidentReadApi.detail).mockResolvedValueOnce(activeIncidentDetail());
      const { queryClient } = renderIncidentListPage();
      await screen.findByText('광산구 실종 신고');
      vi.mocked(incidentReadApi.list).mockResolvedValue(
        incidentListResponse([
          importedIncident(),
          { ...importedIncident(), id: newIncidentId, incidentId: newIncidentId, title: '새 사건 목록 제목' },
        ]),
      );
      vi.mocked(incidentReadApi.detail).mockImplementation((incidentId) =>
        incidentId === newIncidentId
          ? newDetail.promise
          : Promise.resolve({ ...activeIncidentDetail(), title: '바뀐 사건 제목' }),
      );

      // when: 서버에서 사건 이벤트가 온다.
      act(() => sendIncidentEvent({ id: '2', event: type, data: { type } }));

      // then: 상세를 기다리는 동안 기존 카드가 새 값으로 남고, 상세가 오면 새 카드가 나온다.
      await screen.findByText('바뀐 사건 제목');
      await waitFor(() => expect(incidentReadApi.detail).toHaveBeenCalledWith(newIncidentId));
      expect(screen.queryByText('새 사건 목록 제목')).not.toBeInTheDocument();
      newDetail.resolve({ ...activeIncidentDetail(), incidentId: newIncidentId, title: '새 사건 제목' });
      await screen.findByText('새 사건 제목');
      expect(queryClient.getQueryData<IncidentListResponse>(incidentQueryKeys.list())?.items).toHaveLength(2);
      expect(queryClient.getQueryData(incidentQueryKeys.detail(newIncidentId))).toMatchObject({
        title: '새 사건 제목',
      });
    },
  );

  test.each(['INCIDENT_CREATED', 'INCIDENT_ASSIGNMENT_CHANGED'])(
    '%s 이벤트 뒤 목록에 새 사건만 있으면, 새 상세를 기다리는 동안 사건 없음 안내와 0건이 나오지 않는다',
    async (type) => {
      // given: 사건 한 건이 표시되어 있고, 다시 조회한 목록에는 다른 사건 한 건만 있다.
      const newIncidentId = 'inc-new-002';
      const newDetail = createDeferredPromise<ActiveIncidentDetailResponse>();
      vi.mocked(incidentReadApi.list).mockResolvedValueOnce(incidentListResponse([importedIncident()]));
      vi.mocked(incidentReadApi.detail).mockResolvedValueOnce(activeIncidentDetail());
      renderIncidentListPage();
      await screen.findByText('광산구 실종 신고');
      vi.mocked(incidentReadApi.list).mockResolvedValue(
        incidentListResponse([{ ...importedIncident(), id: newIncidentId, incidentId: newIncidentId }]),
      );
      vi.mocked(incidentReadApi.detail).mockImplementation((incidentId) =>
        incidentId === newIncidentId ? newDetail.promise : Promise.resolve(activeIncidentDetail()),
      );

      // when: 서버에서 사건 이벤트가 온다.
      act(() => sendIncidentEvent({ id: '2', event: type, data: { type } }));

      // then: 새 상세를 기다리는 동안 불러오는 중 표시가 나오고, 상세가 오면 새 카드가 나온다.
      await waitFor(() => expect(incidentReadApi.detail).toHaveBeenCalledWith(newIncidentId));
      expect(screen.queryByText('진행 중인 운영 사건이 없습니다.')).not.toBeInTheDocument();
      expect(screen.queryByText('0건')).not.toBeInTheDocument();
      expect(screen.queryByText('0건 표시')).not.toBeInTheDocument();
      expect(screen.getByRole('status', { name: '사건 목록을 불러오는 중입니다.' })).toBeInTheDocument();
      newDetail.resolve({ ...activeIncidentDetail(), incidentId: newIncidentId, title: '새 사건 제목' });
      await screen.findByText('새 사건 제목');
      expect(screen.getAllByText('1건')).toHaveLength(2);
    },
  );

  test('목록 조회가 실패하면 오류 안내가 나오고, 새로고침에 성공하면 사건 카드가 나온다', async () => {
    // given: 첫 목록 조회가 실패했다.
    vi.mocked(incidentReadApi.list).mockRejectedValueOnce(new Error('list failed'));
    renderIncidentListPage();
    await screen.findByText('사건 목록을 불러오지 못했습니다.');
    const detail = createDeferredPromise<ActiveIncidentDetailResponse>();
    vi.mocked(incidentReadApi.list).mockResolvedValueOnce(incidentListResponse([importedIncident()]));
    vi.mocked(incidentReadApi.detail).mockReturnValueOnce(detail.promise);

    // when: 새로고침을 누른다.
    fireEvent.click(screen.getAllByRole('button', { name: '새로고침' })[0]);

    // then: 상세를 기다리는 동안 빈 목록 안내가 나오지 않고, 상세가 오면 사건 카드가 나온다.
    await waitFor(() => expect(incidentReadApi.detail).toHaveBeenCalledTimes(1));
    expect(screen.queryByText('진행 중인 운영 사건이 없습니다.')).not.toBeInTheDocument();
    detail.resolve(activeIncidentDetail());
    await screen.findByText('광산구 실종 신고');
    expect(screen.queryByText('사건 목록을 불러오지 못했습니다.')).not.toBeInTheDocument();
  });

  test('사건 이벤트 연결이 실패하면 오류 안내가 나오고, 새로고침에 성공하면 빈 목록 안내로 바뀐다', async () => {
    // given: 배정된 사건이 없고 이벤트 연결이 실패했다.
    vi.mocked(incidentReadApi.list).mockResolvedValue(incidentListResponse([]));
    vi.mocked(openAssignedIncidentEventStream).mockRejectedValueOnce(new Error('stream failed'));
    renderIncidentListPage();
    await screen.findByText('사건 목록을 불러오지 못했습니다.');
    await waitFor(() => expect(screen.getAllByRole('button', { name: '새로고침' })[0]).toBeEnabled());

    // when: 새로고침을 누른다.
    fireEvent.click(screen.getAllByRole('button', { name: '새로고침' })[0]);

    // then: 빈 목록 안내가 나온다.
    await screen.findByText('진행 중인 운영 사건이 없습니다.');
  });

  test('목록 화면을 다시 열면 캐시된 카드가 먼저 나오고 최신 목록을 다시 조회한다', async () => {
    // given: 목록을 한 번 조회한 뒤 화면을 떠났다. 캐시는 아직 만료되지 않았다.
    vi.mocked(incidentReadApi.list).mockResolvedValue(incidentListResponse([importedIncident()]));
    vi.mocked(incidentReadApi.detail).mockResolvedValueOnce(activeIncidentDetail());
    const { queryClient, unmount } = renderIncidentListPage();
    await screen.findByText('광산구 실종 신고');
    unmount();
    vi.mocked(incidentReadApi.detail).mockResolvedValue({ ...activeIncidentDetail(), title: '바뀐 사건 제목' });

    // when: 목록 화면을 다시 연다.
    renderIncidentListPage({ queryClient });

    // then: 캐시된 카드가 바로 나오고, 다시 조회한 값으로 바뀐다.
    expect(screen.getByText('광산구 실종 신고')).toBeInTheDocument();
    await screen.findByText('바뀐 사건 제목');
    expect(incidentReadApi.list).toHaveBeenCalledTimes(2);
  });

  test('캐시된 목록이 0건일 때 화면을 다시 열고 목록 조회가 실패하면, 빈 목록 안내 대신 오류 안내가 나온다', async () => {
    // given: 빈 목록을 한 번 조회한 뒤 화면을 떠났다.
    vi.mocked(incidentReadApi.list).mockResolvedValueOnce(incidentListResponse([]));
    const { queryClient, unmount } = renderIncidentListPage();
    await screen.findByText('진행 중인 운영 사건이 없습니다.');
    unmount();
    vi.mocked(incidentReadApi.list).mockRejectedValueOnce(new Error('list failed'));

    // when: 목록 화면을 다시 연다.
    renderIncidentListPage({ queryClient });

    // then: 오류 안내가 나온다.
    await screen.findByText('사건 목록을 불러오지 못했습니다.');
    expect(screen.queryByText('진행 중인 운영 사건이 없습니다.')).not.toBeInTheDocument();
  });

  test('캐시된 목록이 1건 이상일 때 화면을 다시 열고 목록 조회가 실패하면, 카드와 오류 안내가 함께 나온다', async () => {
    // given: 사건 한 건을 조회한 뒤 화면을 떠났다.
    vi.mocked(incidentReadApi.list).mockResolvedValueOnce(incidentListResponse([importedIncident()]));
    vi.mocked(incidentReadApi.detail).mockResolvedValue(activeIncidentDetail());
    const { queryClient, unmount } = renderIncidentListPage();
    await screen.findByText('광산구 실종 신고');
    unmount();
    vi.mocked(incidentReadApi.list).mockRejectedValueOnce(new Error('list failed'));

    // when: 목록 화면을 다시 연다.
    renderIncidentListPage({ queryClient });

    // then: 카드를 유지한 채 오류 안내가 나온다.
    await screen.findByText('사건 목록을 불러오지 못했습니다.');
    expect(screen.getByText('광산구 실종 신고')).toBeInTheDocument();

    // when: 새로고침에 성공한다.
    vi.mocked(incidentReadApi.list).mockResolvedValueOnce(incidentListResponse([importedIncident()]));
    fireEvent.click(screen.getAllByRole('button', { name: '새로고침' })[0]);

    // then: 오류 안내가 사라진다.
    await waitFor(() => expect(screen.queryByText('사건 목록을 불러오지 못했습니다.')).not.toBeInTheDocument());
    expect(screen.getByText('광산구 실종 신고')).toBeInTheDocument();
  });

  test('상세를 받은 뒤 다시 조회한 상세가 실패하면, 이전 상세 대신 목록 값으로 카드가 나온다', async () => {
    // given: 상세 값으로 만든 카드가 표시되어 있다.
    vi.mocked(incidentReadApi.list).mockResolvedValueOnce(incidentListResponse([importedIncident()]));
    vi.mocked(incidentReadApi.detail).mockResolvedValueOnce(activeIncidentDetail());
    renderIncidentListPage();
    await screen.findByText('광산 수색팀');
    vi.mocked(incidentReadApi.list).mockResolvedValueOnce(
      incidentListResponse([{ ...importedIncident(), version: 2 }]),
    );
    vi.mocked(incidentReadApi.detail).mockRejectedValueOnce(new Error('detail failed'));

    // when: 배정이 바뀌었다는 이벤트가 온다.
    act(() =>
      sendIncidentEvent({
        id: '2',
        event: 'INCIDENT_ASSIGNMENT_CHANGED',
        data: { type: 'INCIDENT_ASSIGNMENT_CHANGED' },
      }),
    );

    // then: 목록의 제목과 버전이 나오고 이전 배정은 나오지 않는다.
    await screen.findByText('기존 목록 제목');
    expect(await screen.findByText('v2')).toBeInTheDocument();
    expect(screen.queryByText('광산 수색팀')).not.toBeInTheDocument();
  });

  test('passes the active operational period with the board open request', async () => {
    // given: 목록 응답이 진행 중 차수를 준다.
    vi.mocked(incidentReadApi.list).mockResolvedValueOnce(
      incidentListResponse([{ ...importedIncident(), activeOpId: 'op-active-1' }]),
    );
    vi.mocked(incidentReadApi.detail).mockResolvedValueOnce(activeIncidentDetail());
    const onOpenSituationBoard = vi.fn();
    renderIncidentListPage({ onOpenSituationBoard });

    // when: 상황판 열기를 누른다.
    (await screen.findByRole('button', { name: '상황판 열기' })).click();

    // then: 상황판이 경로 조회를 먼저 시작할 수 있도록 차수를 함께 넘긴다.
    expect(onOpenSituationBoard).toHaveBeenCalledWith(importedIncidentId, 'op-active-1');
  });

  test.each([
    { enabled: true, expected: 1 },
    { enabled: false, expected: 0 },
  ])(
    '상황판 계측이 $enabled 일 때 상황판 열기를 누르면, click 이벤트 시각을 시작 시점으로 $expected건 기록한다',
    async ({ enabled, expected }) => {
      // given: 계측 수집기를 연결하고, 처리 코드 실행 시각이 click 발생 시각과 다르게 보이도록 고정한다.
      vi.mocked(incidentReadApi.list).mockResolvedValueOnce(incidentListResponse([importedIncident()]));
      vi.mocked(incidentReadApi.detail).mockResolvedValueOnce(activeIncidentDetail());
      const records: Array<Record<string, unknown>> = [];
      const collect = (event: Event) => {
        if (event instanceof CustomEvent && event.detail.stage === 'board_open_clicked') records.push(event.detail);
      };
      let clickTimeStamp = Number.NaN;
      const captureClick = (event: Event) => {
        clickTimeStamp = event.timeStamp;
      };
      window.__SURI_MAP_MEASUREMENT_ENABLED__ = enabled;
      window.addEventListener('suri-map:board-measurement', collect);
      document.addEventListener('click', captureClick, true);
      const onOpenSituationBoard = vi.fn();
      const now = vi.spyOn(performance, 'now');
      try {
        renderIncidentListPage({ onOpenSituationBoard });
        const button = await screen.findByRole('button', { name: '상황판 열기' });
        now.mockReturnValue(-1);

        // when: 상황판 열기를 누른다.
        button.click();

        // then: 처리 코드 실행 시각이 아니라 click 이벤트의 timeStamp를 남기고, 화면 이동은 그대로 요청한다.
        expect(records).toHaveLength(expected);
        if (enabled) {
          expect(records[0]).toMatchObject({ incidentId: importedIncidentId, atMs: clickTimeStamp });
          expect(clickTimeStamp).not.toBe(-1);
        }
        expect(onOpenSituationBoard).toHaveBeenCalledWith(importedIncidentId, null);
      } finally {
        now.mockRestore();
        delete window.__SURI_MAP_MEASUREMENT_ENABLED__;
        window.removeEventListener('suri-map:board-measurement', collect);
        document.removeEventListener('click', captureClick, true);
      }
    },
  );
});

function renderIncidentListPage({
  onOpenSituationBoard = vi.fn(),
  queryClient = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: 10_000 } } }),
}: { onOpenSituationBoard?: (incidentId: string, activeOpId: string | null) => void; queryClient?: QueryClient } = {}) {
  const view = render(
    <QueryClientProvider client={queryClient}>
      <IncidentListPage
        currentUserAccount={currentUserAccount()}
        onOpenLogin={vi.fn()}
        onOpenSituationBoard={onOpenSituationBoard}
      />
    </QueryClientProvider>,
  );
  return { ...view, queryClient };
}

function sendIncidentEvent(message: EventStreamMessage) {
  const options = vi.mocked(openAssignedIncidentEventStream).mock.calls.at(-1)?.[0];
  if (!options) throw new Error('사건 이벤트 연결이 없다.');
  options.onMessage(message);
}

function currentUserAccount(): LoginAccount {
  return {
    id: 'acct-missing-team-commander',
    name: '광주경찰청 여성청소년과 실종팀 경감 정서윤',
    organization: '광주경찰청 여성청소년과 실종팀',
    rank: '경감',
    accountType: 'COMMAND',
    organizationType: 'MISSING_TEAM',
    role: 'MISSING_TEAM_COMMANDER',
    roles: ['MISSING_TEAM_COMMANDER'],
    description: '실종팀 지휘 계정',
  };
}

function incidentListResponse(items: IncidentListResponse['items']): IncidentListResponse {
  return { items };
}

function createDeferredPromise<T>() {
  let resolve!: (value: T) => void;
  let reject!: (reason?: unknown) => void;

  const promise = new Promise<T>((promiseResolve, promiseReject) => {
    resolve = promiseResolve;
    reject = promiseReject;
  });

  return { promise, resolve, reject };
}

function importedIncident(): IncidentListResponse['items'][number] {
  return {
    id: importedIncidentId,
    incidentId: importedIncidentId,
    title: '기존 목록 제목',
    status: 'OPEN',
    version: 1,
    closedAt: null,
  };
}

function activeIncidentDetail(): ActiveIncidentDetailResponse {
  return {
    id: importedIncidentId,
    incidentId: importedIncidentId,
    title: '광산구 실종 신고',
    status: 'OPEN',
    openedAt: '2026-05-14T00:30:00Z',
    version: 3,
    missingPerson: {
      incidentId: importedIncidentId,
      displayName: '홍길동',
      photoObjectKey: 'missing-person/photo.jpg',
      photoUrl: '/mock-upload/missing-person/photo.jpg',
      appearanceText: '검은 상의',
      lastSeenLocationText: '광산구 월곡동',
      lastSeenAt: '2026-05-14T01:00:00Z',
    },
    assignments: [
      {
        accountId: 'acct-team-001',
        accountDisplayName: '광산 수색팀',
        accountType: 'TEAM',
        organizationType: 'POLICE_SUBSTATION',
        incidentRole: 'MEMBER',
        assignedAt: '2026-05-14T00:35:00Z',
      },
    ],
  };
}
