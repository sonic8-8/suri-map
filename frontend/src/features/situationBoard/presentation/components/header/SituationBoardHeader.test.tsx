import { render, screen } from '@testing-library/react';
import { describe, expect, test, vi } from 'vitest';

import { createSharedIncidentContext } from '../../../../../shared/ui';
import { SituationBoardHeader } from './SituationBoardHeader';

describe('SituationBoardHeader', () => {
  test('shows readable incident context without exposing the incident UUID', () => {
    const incidentId = '11111111-2222-3333-4444-555555555555';
    const incidentDetail = {
      id: incidentId,
      incidentId,
      title: '광산구 실종 신고',
      status: 'OPEN',
      version: 9,
      missingPerson: { displayName: '박민수', lastSeenLocationText: '', lastSeenAt: '' },
      assignments: [],
    };

    render(
      <SituationBoardHeader
        activeTab="situationBoard"
        currentAccountLabel="광산구 실종 사건 지휘"
        incidentContext={createSharedIncidentContext({ ...incidentDetail, activeOperationalPeriodLabel: 'OP 9차' })}
        markerNotificationIndex={0}
        markerNotifications={[]}
        timestampLabel="2026-05-14 11:00"
        onCloseMarkerNotifications={vi.fn()}
        onMoveMarkerNotification={vi.fn()}
        onOpenLogin={vi.fn()}
        onOpenIncidentList={vi.fn()}
      />,
    );

    expect(screen.getByText('정보 버전 9')).toBeInTheDocument();
    expect(screen.getByText('광산구 실종 신고')).toBeInTheDocument();
    expect(screen.getByText('진행 중 • OP 9차')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '로그아웃' })).toBeInTheDocument();
    expect(screen.queryByText(new RegExp(incidentId))).not.toBeInTheDocument();
  });

  test('지휘관은 오프라인 패키지 상태를 확인하지 않아 헤더에 오프라인 패키지 메뉴와 배지가 없다', () => {
    render(
      <SituationBoardHeader
        activeTab="situationBoard"
        currentAccountLabel="광산구 실종 사건 지휘"
        incidentContext={createSharedIncidentContext({ activeOperationalPeriodLabel: 'OP 9차' })}
        markerNotificationIndex={0}
        markerNotifications={[]}
        timestampLabel="2026-05-14 11:00"
        onCloseMarkerNotifications={vi.fn()}
        onMoveMarkerNotification={vi.fn()}
        onOpenIncidentList={vi.fn()}
        onOpenSearchHistory={vi.fn()}
      />,
    );

    expect(screen.getByRole('button', { name: '수색 이력' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '오프라인 패키지' })).not.toBeInTheDocument();
    expect(screen.queryByText(/오프라인 패키지/)).not.toBeInTheDocument();
  });
});
