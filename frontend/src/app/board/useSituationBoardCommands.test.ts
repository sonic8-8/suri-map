import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { act, renderHook } from '@testing-library/react';
import { createElement, type ReactNode } from 'react';
import { afterAll, beforeEach, expect, test, vi } from 'vitest';

import { boardSlotsWithoutPaths, incidentBoardQueryKeys } from '../../features/board/api/incidentBoardApi';
import { handoverQueryKeys } from '../../features/operationalPeriod/api/handoverApi';
import { useSituationBoardCommands } from './useSituationBoardCommands';

const { fetchMock } = vi.hoisted(() => {
  const fetchMock = vi.fn<typeof fetch>();
  vi.stubGlobal('fetch', fetchMock);
  return { fetchMock };
});

const boardKey = incidentBoardQueryKeys.detail({ incidentId: 'incident-001', includeSlots: boardSlotsWithoutPaths });
const memoKey = handoverQueryKeys.memos({ incidentId: 'incident-001' });

beforeEach(() => {
  fetchMock.mockReset();
  fetchMock.mockImplementation(async () => Response.json({}));
});

afterAll(() => {
  vi.unstubAllGlobals();
});

test('마커 위치를 정정하면, 버전과 새 좌표를 저장하고 상황판을 다시 조회하게 한다', async () => {
  const { commands, queryClient } = renderCommands();

  await act(() => commands.correctMarkerLocation({ id: 'marker-001', version: 3 }, [126.9134, 35.1631]));

  expect(sentRequest()).toMatchObject({
    method: 'PATCH',
    path: '/api/markers/marker-001',
    body: { version: 3, location: { type: 'Point', coordinates: [126.9134, 35.1631] } },
    idempotencyKey: expect.stringMatching(/^web-reference-marker-correction:marker-001-/),
  });
  expect(queryClient.getQueryState(boardKey)?.isInvalidated).toBe(true);
});

test('지도 메모를 저장한 뒤 새로고침하면, 상황판과 인수인계 메모를 다시 조회하게 한다', async () => {
  const { commands, queryClient } = renderCommands();

  await act(() =>
    commands.createMapMemo({ targetType: 'MARKER', targetId: 'marker-001', opId: 'op-001', content: '남문 확인' }),
  );

  expect(sentRequest()).toMatchObject({
    method: 'POST',
    path: '/api/handover-memos',
    body: {
      incidentId: 'incident-001',
      opId: 'op-001',
      memoTargetType: 'MARKER',
      memoTargetId: 'marker-001',
      content: '남문 확인',
      clientTs: expect.any(String),
    },
    idempotencyKey: expect.stringMatching(/^handover-memo-/),
  });
  expect(queryClient.getQueryState(boardKey)?.isInvalidated).toBe(false);

  await act(() => commands.refreshAfterMapMemo());

  expect(queryClient.getQueryState(boardKey)?.isInvalidated).toBe(true);
  expect(queryClient.getQueryState(memoKey)?.isInvalidated).toBe(true);
});

test('수색 구역 담당을 배정하면, 선택한 계정을 현재 수색 차수에 저장한다', async () => {
  const { commands } = renderCommands();

  await act(() =>
    commands.assignSearchArea({ searchAreaId: 'area-001', opId: 'op-001', assigneeAccountIds: ['account-001'] }),
  );

  expect(sentRequest()).toMatchObject({
    method: 'POST',
    path: '/api/search-areas/area-001/assignments',
    body: {
      incidentId: 'incident-001',
      opId: 'op-001',
      assigneeAccountIds: ['account-001'],
      clientTs: expect.any(String),
    },
    idempotencyKey: expect.stringMatching(/^search-area-assignment-/),
  });
});

test('저장에 실패하면, 화면에서 실패를 알 수 있게 오류를 넘긴다', async () => {
  fetchMock.mockImplementation(async () => Response.json({ error: 'write_conflict' }, { status: 409 }));
  const { commands } = renderCommands();

  await expect(
    commands.assignSearchArea({ searchAreaId: 'area-001', opId: 'op-001', assigneeAccountIds: ['account-001'] }),
  ).rejects.toMatchObject({ status: 409 });
});

function renderCommands() {
  const queryClient = new QueryClient({ defaultOptions: { queries: { staleTime: Infinity, retry: false } } });
  queryClient.setQueryData(boardKey, {});
  queryClient.setQueryData(memoKey, { items: [] });
  const { result } = renderHook(() => useSituationBoardCommands('incident-001'), {
    wrapper: ({ children }: { children: ReactNode }) =>
      createElement(QueryClientProvider, { client: queryClient }, children),
  });
  return { commands: result.current, queryClient };
}

function sentRequest() {
  const [url, init] = fetchMock.mock.calls[0];
  return {
    method: init?.method,
    path: new URL(String(url), 'http://localhost').pathname,
    body: JSON.parse(String(init?.body)),
    idempotencyKey: new Headers(init?.headers).get('Idempotency-Key'),
  };
}
