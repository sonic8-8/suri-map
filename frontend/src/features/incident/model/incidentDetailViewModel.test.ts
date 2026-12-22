import { describe, expect, test } from 'vitest';

import type { ActiveIncidentDetailResponse, TerminalIncidentDetailResponse } from '../api/incidentReadApi';
import { createIncidentDetailViewModel } from './incidentDetailViewModel';

const NOW = new Date('2026-05-14T03:05:00Z');

describe('createIncidentDetailViewModel', () => {
  test('진행 중 사건 응답을 넣으면 사건 정보, 실종자 정보, 참여 계정, 요약의 표시 값이 나온다', () => {
    // given: 실종자와 참여 계정이 있는 진행 중 사건이다.
    const detail = activeIncidentDetail();

    // when: 화면 모델을 만든다.
    const viewModel = createIncidentDetailViewModel({ detail, searchRoundLabel: '2차', now: NOW });

    // then: 화면에 표시할 값만 남고 종료 정보는 없다.
    expect(viewModel).toEqual({
      incidentId: 'incident-1',
      infoRows: [
        { label: '진행 상태', value: '진행 중', tone: 'active' },
        { label: '수색 차수', value: '2차' },
        { label: '접수 시각', value: '2026-05-14 09:30' },
        { label: '사건명', value: '하천변 야간 실종자 수색' },
        { label: '참여 계정', value: '1개' },
      ],
      additionalNotice: null,
      missingPerson: {
        person: {
          displayName: '홍길동',
          photoUrl: null,
          rows: [
            { label: '이름', value: '홍길동' },
            { label: '사진', value: '등록됨' },
            { label: '최종 목격 시각', value: '2026-05-14 10:00' },
            { label: '최종 목격 장소', value: '하천변 산책로' },
            { label: '인상착의', value: '검은 상의' },
          ],
        },
        additionalNotice: null,
      },
      terminalRows: null,
      assignments: [
        {
          key: 'account-1-FIELD_COMMANDER',
          displayName: '실종팀 팀 현장 지휘',
          roleLabel: '현장 지휘',
          accountTypeLabel: '팀',
          organizationLabel: '실종팀',
          assignedAtLabel: '2026-05-14 09:35',
        },
      ],
      summary: {
        openedDateLabel: '2026-05-14',
        openedTimeLabel: '09:30',
        lastSeenDateLabel: '2026-05-14',
        lastSeenTimeLabel: '10:00',
        elapsedLabel: '2시간 35분',
        elapsedBaseLabel: '기준: 2026-05-14 12:05',
        assignmentCountLabel: '1개',
        assignmentRoleSummary: '현장 1',
        versionLabel: '정보 버전 4',
      },
    });
  });

  test('종료 사건 응답을 넣으면 종료 정보가 나오고 실종자 정보와 참여 계정은 없다', () => {
    // given: 종료 응답에는 접수 시각, 사건명, 실종자, 참여 계정이 없다.
    const detail = closedIncidentDetail();

    // when: 화면 모델을 만든다.
    const viewModel = createIncidentDetailViewModel({ detail, searchRoundLabel: '3차', now: NOW });

    // then: 응답에 있는 값만 행으로 나온다.
    expect(viewModel.infoRows).toEqual([
      { label: '진행 상태', value: '종료', tone: 'closed' },
      { label: '수색 차수', value: '3차' },
      { label: '종료 시각', value: '2026-05-14 19:30' },
      { label: '수정 제한', value: '사건 종료 후 수정 불가' },
    ]);
    expect(viewModel.terminalRows).toEqual([
      { label: '진행 상태', value: '종료', tone: 'closed' },
      { label: '기록 상태', value: '데이터 삭제 완료' },
      { label: '종료 시각', value: '2026-05-14 19:31' },
      { label: '수정 제한', value: '데이터 삭제 완료' },
    ]);
    expect(viewModel.missingPerson).toBeNull();
    expect(viewModel.assignments).toBeNull();
    expect(viewModel.summary).toMatchObject({
      openedDateLabel: '-',
      elapsedLabel: '-',
      assignmentCountLabel: '0개',
      assignmentRoleSummary: '역할 확인 필요',
    });
  });

  test('실종자 정보가 비어 있으면 실종자 표시 값 없이 패널만 남는다', () => {
    // given: 진행 중 사건에 실종자 정보가 없다.
    const detail = { ...activeIncidentDetail(), missingPerson: null };

    // when: 화면 모델을 만든다.
    const viewModel = createIncidentDetailViewModel({ detail, searchRoundLabel: '미지정', now: NOW });

    // then: 빈 안내를 보여 줄 수 있도록 패널 값은 있고 실종자 값은 없다.
    expect(viewModel.missingPerson).toEqual({ person: null, additionalNotice: null });
  });
});

function activeIncidentDetail(): ActiveIncidentDetailResponse {
  return {
    id: 'incident-1',
    incidentId: 'incident-1',
    title: '하천변 야간 실종자 수색',
    status: 'OPEN',
    openedAt: '2026-05-14T00:30:00Z',
    version: 4,
    missingPerson: {
      incidentId: 'incident-1',
      displayName: '홍길동',
      photoObjectKey: 'private/hong.jpg',
      photoUrl: null,
      appearanceText: '검은 상의',
      lastSeenLocationText: '하천변 산책로',
      lastSeenAt: '2026-05-14T01:00:00Z',
    },
    assignments: [
      {
        accountId: 'account-1',
        accountDisplayName: null,
        accountType: 'TEAM',
        organizationType: 'MISSING_TEAM',
        incidentRole: 'FIELD_COMMANDER',
        assignedAt: '2026-05-14T00:35:00Z',
      },
    ],
  };
}

function closedIncidentDetail(): TerminalIncidentDetailResponse {
  return {
    id: 'incident-2',
    incidentId: 'incident-2',
    status: 'CLOSED',
    version: 5,
    closedAt: '2026-05-14T10:30:00Z',
    writeDisabledReason: 'incident_closed',
    terminalSnapshot: {
      id: 'snapshot-2',
      incidentId: 'incident-2',
      status: 'PURGED',
      version: 5,
      closedAt: '2026-05-14T10:31:00Z',
      writeDisabledReason: 'purged',
    },
  };
}
