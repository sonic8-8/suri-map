import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { renderHook, waitFor } from '@testing-library/react';
import { createElement, type ReactNode } from 'react';
import { afterAll, beforeEach, expect, test, vi } from 'vitest';

import type { ActiveIncidentDetailResponse } from '../../features/incident/api/incidentReadApi';
import type { IncidentBoardResponse } from '../../shared/api/incidentBoardResponse';
import { useSituationBoardPageState } from './useSituationBoardPageState';

const { fetchMock } = vi.hoisted(() => {
  const fetchMock = vi.fn<typeof fetch>();
  vi.stubGlobal('fetch', fetchMock);
  return { fetchMock };
});

vi.mock('../../features/board/api/incidentBoardEventStream', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../features/board/api/incidentBoardEventStream')>()),
  openIncidentBoardEventStream: vi.fn(() => ({ closed: new Promise<void>(() => {}), close: vi.fn() })),
}));

beforeEach(() => {
  fetchMock.mockReset();
});

afterAll(() => {
  vi.unstubAllGlobals();
});

test('사건 상세와 상황판을 받으면, 헤더에 보일 사건 문맥과 한국 시각을 만든다', async () => {
  fetchMock.mockImplementation(async (input) => {
    const path = new URL(String(input), 'http://localhost').pathname;
    if (path === '/api/incidents/incident-001') return Response.json(incidentDetail());
    if (path === '/api/incidents/incident-001/board') return Response.json(boardResponse());
    return new Promise<Response>(() => {});
  });

  const { result } = renderPageState();

  await waitFor(() => expect(result.current.timestampLabel).toBe('2026-05-14 11:00'));
  await waitFor(() =>
    expect(result.current.incidentContext).toMatchObject({
      title: '광산구 실종 신고',
      eyebrow: '정보 버전 9',
      statusLabel: '진행 중 • OP 9차',
    }),
  );
  expect(result.current.assignmentCandidates.map((candidate) => candidate.accountId)).toEqual(['account-001']);
});

test('아직 응답을 받지 못했으면, 헤더 시각에 동기화 전으로 보인다', () => {
  fetchMock.mockImplementation(() => new Promise<Response>(() => {}));

  const { result } = renderPageState();

  expect(result.current.timestampLabel).toBe('동기화 전');
  expect(result.current.assignmentCandidates).toEqual([]);
});

function renderPageState() {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return renderHook(
    () =>
      useSituationBoardPageState({
        incidentId: 'incident-001',
        onSaveAssignedAreas: vi.fn(),
        refreshVersion: 0,
        savedAreaDrafts: [],
      }),
    {
      wrapper: ({ children }: { children: ReactNode }) =>
        createElement(QueryClientProvider, { client: queryClient }, children),
    },
  );
}

function incidentDetail(): ActiveIncidentDetailResponse {
  return {
    id: 'incident-001',
    incidentId: 'incident-001',
    title: '광산구 실종 신고',
    status: 'OPEN',
    openedAt: '2026-05-14T00:30:00Z',
    version: 9,
    missingPerson: null,
    assignments: [
      {
        accountId: 'account-001',
        accountDisplayName: '현장1팀',
        accountType: 'TEAM',
        organizationType: 'MISSING_TEAM',
        incidentRole: 'FIELD',
        assignedAt: '2026-05-14T00:30:00Z',
      },
    ],
  };
}

function boardResponse(): IncidentBoardResponse {
  return {
    incidentId: 'incident-001',
    boardResponseVersion: 1,
    serverTs: '2026-05-14T02:00:00Z',
    activeOpId: 'op-009',
    selectedOpIds: ['op-009'],
    geometryHash: '',
    slots: { op_history: [{ opId: 'op-009', sequenceNo: 9 }] },
    slotSources: {},
    sourceVersions: {},
    sourceHashes: {},
  };
}
