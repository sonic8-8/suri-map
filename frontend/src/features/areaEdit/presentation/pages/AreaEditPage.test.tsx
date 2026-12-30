import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterAll, beforeEach, describe, expect, test, vi } from 'vitest';

import type { LoginAccount } from '../../../login/presentation/types/login';
import type { AreaEditMapCanvasProps } from '../components/AreaEditMapCanvas';
import type { AreaEditPosition } from '../constants/mockAreaEdit';
import { AreaEditPage } from './AreaEditPage';

const fetchMock = vi.hoisted(() => {
  const mock = vi.fn<typeof fetch>();
  vi.stubGlobal('fetch', mock);
  return mock;
});

const INCIDENT_ID = '6a28ddad-6a5b-4b2b-a676-fac5c2a35801';
const OVERALL_RING: AreaEditPosition[] = [
  [126.9, 36.9],
  [127.2, 36.9],
  [127.2, 37.2],
  [126.9, 37.2],
  [126.9, 36.9],
];

describe('AreaEditPage', () => {
  beforeEach(() => {
    fetchMock.mockReset();
  });

  afterAll(() => {
    vi.unstubAllGlobals();
  });

  test.each([
    [409, 'area_state_conflict', '이미 ACTIVE 전체 수색 구역이 존재합니다. 화면을 새로고침한 뒤 다시 확인해주세요.'],
    [400, 'invalid_geometry', '수색 구역 형식이 올바르지 않습니다. 구역을 다시 그려주세요.'],
  ])(
    '전체 수색 구역이 없는 사건에서 그린 구역의 저장이 %i %s로 거절되면, 공통 실패 문구 대신 그 오류에 맞는 안내가 나온다',
    async (status, code, message) => {
      // given
      fetchMock.mockImplementation(async (_input, init) =>
        init?.method === 'POST' ? errorResponse(status, code) : errorResponse(404, 'not_found'),
      );
      const readMapProps = renderPage();
      await waitFor(() => expect(readMapProps().isDrawing).toBe(true));
      act(() => readMapProps().onCloseDraft(closedRing()));
      act(() => readMapProps().onConfirmDraft());

      // when
      fireEvent.click(screen.getByRole('button', { name: '구역 저장' }));

      // then
      expect(await screen.findByText(message)).toBeInTheDocument();
    },
  );

  test('다른 사용자가 먼저 상위 구역을 바꿔 분할 저장이 409 write_conflict로 거절되면, 공통 실패 문구 대신 분할 충돌 안내가 나온다', async () => {
    // given
    fetchMock.mockImplementation(async (input, init) =>
      init?.method === 'POST'
        ? errorResponse(409, 'write_conflict')
        : openIncidentWithOverallAndUnitResponse(String(input)),
    );
    const readMapProps = renderPage();
    await screen.findByRole('button', { name: /^UNIT 1/ });
    for (const newUnitLongitude of [127.03, 127.05]) {
      fireEvent.click(screen.getByRole('button', { name: /^전체 수색 구역/ }));
      fireEvent.click(screen.getByRole('button', { name: '그리기' }));
      act(() => readMapProps().onCloseDraft(closedRing(newUnitLongitude)));
      act(() => readMapProps().onConfirmDraft());
    }

    // when
    fireEvent.click(screen.getByRole('button', { name: '구역 분할 확정' }));

    // then
    expect(
      await screen.findByText(
        '수색 구역 상태가 변경되어 UNIT 구역을 저장하지 못했습니다. 화면을 새로고침한 뒤 다시 시도해 주세요.',
      ),
    ).toBeInTheDocument();
    const postUrls = fetchMock.mock.calls.filter(([, init]) => init?.method === 'POST').map(([input]) => String(input));
    expect(postUrls).toEqual([expect.stringContaining('/search-areas/overall-1/split')]);
  });
});

function renderPage() {
  let mapProps: AreaEditMapCanvasProps | null = null;
  const onSharedMapPropsChange = (props: AreaEditMapCanvasProps | null) => {
    mapProps = props;
  };
  render(
    <AreaEditPage
      embedded
      sharedMapMode
      currentUserAccount={{ id: 'account-1', name: '지휘관' } as unknown as LoginAccount}
      incidentId={INCIDENT_ID}
      markerNotificationIndex={0}
      markerNotifications={[]}
      onBackToSituationBoard={vi.fn()}
      onCloseMarkerNotifications={vi.fn()}
      onMoveMarkerNotification={vi.fn()}
      onOpenHandover={vi.fn()}
      onOpenIncidentList={vi.fn()}
      onSaveAssignedAreas={vi.fn()}
      onSharedMapPropsChange={onSharedMapPropsChange}
    />,
  );
  return () => {
    if (!mapProps) throw new Error('지도에 넘긴 값이 없다.');
    return mapProps;
  };
}

function closedRing(longitude = 127): AreaEditPosition[] {
  const start: AreaEditPosition = [longitude, 37];
  return [start, [longitude + 0.01, 37], [longitude + 0.01, 37.01], start];
}

function openIncidentWithOverallAndUnitResponse(url: string) {
  const { pathname, searchParams } = new URL(url, 'http://localhost');
  if (pathname.endsWith('/operational-periods')) return jsonResponse({ currentOpId: 'op-1', items: [] });
  if (pathname.endsWith(`/incidents/${INCIDENT_ID}`)) {
    return jsonResponse({ incidentId: INCIDENT_ID, status: 'OPEN', version: 1, missingPerson: null, assignments: [] });
  }
  if (!pathname.endsWith('/search-areas')) return errorResponse(404, 'not_found');

  const overall = {
    id: 'overall-1',
    incidentId: INCIDENT_ID,
    areaLevel: 'OVERALL',
    status: 'ACTIVE',
    version: 1,
    geometry: { type: 'Polygon', coordinates: [OVERALL_RING] },
  };
  if (searchParams.get('areaLevel') === 'OVERALL') return jsonResponse(overall);
  const unit = {
    ...overall,
    id: 'unit-1',
    parentAreaId: overall.id,
    areaLevel: 'UNIT',
    geometry: { type: 'Polygon', coordinates: [closedRing()] },
  };
  return jsonResponse({ incidentId: INCIDENT_ID, sourceVersion: 1, areas: [overall, unit] });
}

function jsonResponse(body: unknown) {
  return new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } });
}

function errorResponse(status: number, code: string) {
  return new Response(JSON.stringify({ error: code }), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}
