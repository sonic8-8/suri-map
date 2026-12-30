import { describe, expect, test } from 'vitest';

import { ApiHttpError } from '../../../shared/api/client';
import type { IncidentBoardResponse } from '../../../shared/api/incidentBoardResponse';
import type { ActiveIncidentDetailResponse } from '../../incident/api/incidentReadApi';
import type { OperationalPeriodListResponse } from '../../operationalPeriod/api/operationalPeriodApi';
import { createIncidentCloseViewModel, getCloseErrorMessage } from './incidentCloseViewModel';

const NOW = new Date('2026-11-25T03:00:00Z');

describe('createIncidentCloseViewModel', () => {
  test('진행 중 사건이면 마커를 종류별로 세고, 종류를 모르는 마커는 메모로 센다', () => {
    // given: 마커마다 종류 필드의 이름이 다르고, 모르는 종류도 하나 있다.
    const board = boardResponse([
      { markerType: 'CLUE' },
      { marker_type: 'PERSON_FOUND' },
      { type: 'FIELD_CONDITION' },
      { markerType: 'SUPPORT_REQUEST' },
      { markerType: 'NOTE' },
      { markerType: 'NEW_TYPE' },
    ]);

    // when: 화면 모델을 만든다.
    const viewModel = createIncidentCloseViewModel({
      incidentId: 'incident-1',
      detail: activeIncidentDetail(),
      closeResponse: null,
      operationalPeriods: operationalPeriods(),
      board,
      now: NOW,
    });

    // then: 마커 집계와 사건 표시 값이 나온다.
    expect(viewModel).toEqual({
      status: 'active',
      statusLabel: '진행중',
      incidentTitle: '하천변 야간 실종자 수색',
      missingPersonLabel: '홍길동',
      lastSeenLocationLabel: '하천변 산책로',
      openedAtLabel: '2026-11-25 09:30',
      closedAtLabel: '-',
      currentOperationalPeriodLabel: 'OP 2차 - 재수색',
      operationalPeriodCountLabel: '2차',
      fieldStaffCountLabel: '1명',
      markerCountLabel: '6개',
      markerSummaryLabel: '6개 (단서 1, 발견 1, 지형 1, 지원 1, 메모 2)',
      timestampLabel: '2026-11-25 11:00',
      expectedConfirmText: '홍길동',
    });
  });

  test('종료 명령의 응답이 오면 상세를 다시 조회하기 전에도 종료 표시로 바뀐다', () => {
    // given: 상세 캐시는 아직 진행 중이고, 종료 응답에는 종료 시각이 있다.
    const closeResponse = {
      id: 'incident-1',
      incidentId: 'incident-1',
      status: 'CLOSED' as const,
      version: 2,
      closedAt: '2026-11-25T10:30:00Z',
      writeDisabledReason: 'incident_closed',
      terminalSnapshot: {
        id: 'snapshot-1',
        incidentId: 'incident-1',
        status: 'CLOSED',
        version: 2,
        closedAt: '2026-11-25T10:30:00Z',
        writeDisabledReason: 'incident_closed',
      },
    };

    // when: 화면 모델을 만든다.
    const viewModel = createIncidentCloseViewModel({
      incidentId: 'incident-1',
      detail: activeIncidentDetail(),
      closeResponse,
      operationalPeriods: operationalPeriods(),
      board: boardResponse([]),
      now: NOW,
    });

    // then: 종료 시각이 나오고 현장 인원 수는 나오지 않는다.
    expect(viewModel).toMatchObject({
      status: 'closed',
      statusLabel: '종료',
      closedAtLabel: '2026-11-25 19:30',
      fieldStaffCountLabel: '-',
      markerCountLabel: '0개',
    });
  });

  test('조회 결과가 아직 없으면 상태 없이 빈 표시 값이 나온다', () => {
    // when: 조회 결과 없이 화면 모델을 만든다.
    const viewModel = createIncidentCloseViewModel({
      incidentId: 'incident-1',
      detail: null,
      closeResponse: null,
      operationalPeriods: undefined,
      board: null,
      now: NOW,
    });

    // then: 수를 0으로 표시하지 않는다.
    expect(viewModel).toMatchObject({
      status: null,
      incidentTitle: '사건 종료 확인',
      currentOperationalPeriodLabel: '-',
      operationalPeriodCountLabel: '-',
      markerCountLabel: '-',
      markerSummaryLabel: '-',
      timestampLabel: '2026-11-25 12:00',
    });
  });

  test.each([
    { missingPersonName: ' 홍길동 ', title: '사건명', expected: '홍길동' },
    { missingPersonName: ' ', title: ' 사건명 ', expected: '사건명' },
    { missingPersonName: null, title: ' ', expected: 'incident-1' },
  ])(
    '실종자 이름이 "$missingPersonName", 사건명이 "$title"이면 확인 문구는 "$expected"이다',
    ({ missingPersonName, title, expected }) => {
      // given: 실종자 이름과 사건명이 일부 비어 있을 수 있다.
      const base = activeIncidentDetail();
      const detail = {
        ...base,
        title,
        missingPerson:
          missingPersonName === null || !base.missingPerson
            ? null
            : { ...base.missingPerson, displayName: missingPersonName },
      };

      // when: 화면 모델을 만든다.
      const viewModel = createIncidentCloseViewModel({
        incidentId: 'incident-1',
        detail,
        closeResponse: null,
        operationalPeriods: undefined,
        board: null,
        now: NOW,
      });

      // then: 비어 있지 않은 첫 값을 확인 문구로 쓴다.
      expect(viewModel.expectedConfirmText).toBe(expected);
    },
  );
});

test.each([
  [new ApiHttpError(409, 'write_conflict', {}), '사건 종료 상태가 변경되었습니다. 새로고침 후 다시 시도하세요.'],
  [new ApiHttpError(403, 'role_denied', {}), '사건 종료 권한이 없습니다.'],
  [new ApiHttpError(409, 'incident_closed', {}), '이미 종료된 사건입니다.'],
  [new ApiHttpError(500, 'internal_error', {}), '사건 종료 처리에 실패했습니다. (internal_error)'],
  [new Error('network'), '사건 종료 처리에 실패했습니다.'],
])('종료 명령이 %s 오류로 실패하면 맞는 안내 문구가 나온다', (error, message) => {
  expect(getCloseErrorMessage(error)).toBe(message);
});

function activeIncidentDetail(): ActiveIncidentDetailResponse {
  return {
    id: 'incident-1',
    incidentId: 'incident-1',
    title: '하천변 야간 실종자 수색',
    status: 'OPEN',
    openedAt: '2026-11-25T00:30:00Z',
    version: 1,
    missingPerson: {
      incidentId: 'incident-1',
      displayName: '홍길동',
      photoObjectKey: 'private/hong.jpg',
      photoUrl: null,
      appearanceText: '검은 상의',
      lastSeenLocationText: '하천변 산책로',
      lastSeenAt: '2026-11-25T00:00:00Z',
    },
    assignments: [],
  };
}

function operationalPeriods(): OperationalPeriodListResponse {
  const base = { openedAt: '2026-11-25T00:30:00Z', endedAt: null, version: 1 };
  return {
    currentOpId: 'op-2',
    items: [
      { ...base, id: 'op-1', status: 'ENDED', reason: 'INITIAL', sequenceNumber: 1 },
      { ...base, id: 'op-2', status: 'ACTIVE', reason: 'RE_SEARCH', sequenceNumber: 2 },
    ],
  };
}

function boardResponse(markers: Record<string, unknown>[]) {
  return {
    serverTs: '2026-11-25T02:00:00Z',
    slots: { marker: markers, connection_status: [{ accountId: 'account-1' }] },
  } as unknown as IncidentBoardResponse;
}
