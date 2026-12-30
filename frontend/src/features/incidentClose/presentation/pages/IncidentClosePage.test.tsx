import { fireEvent, render, screen } from '@testing-library/react';
import { beforeEach, describe, expect, test, vi } from 'vitest';

import { ApiHttpError } from '../../../../shared/api/client';
import { useIncidentBoardQuery } from '../../../board/api/incidentBoardApi';
import { useCloseIncidentMutation } from '../../../incident/api/incidentCommandApi';
import {
  useIncidentDetailQuery,
  type ActiveIncidentDetailResponse,
  type IncidentDetailResponse,
  type TerminalIncidentDetailResponse,
} from '../../../incident/api/incidentReadApi';
import { useOperationalPeriodListQuery } from '../../../operationalPeriod/api/operationalPeriodApi';
import { IncidentClosePage } from './IncidentClosePage';

vi.mock('../../../incident/api/incidentReadApi', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../../incident/api/incidentReadApi')>()),
  useIncidentDetailQuery: vi.fn(),
}));

vi.mock('../../../operationalPeriod/api/operationalPeriodApi', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../../operationalPeriod/api/operationalPeriodApi')>()),
  useOperationalPeriodListQuery: vi.fn(),
}));

vi.mock('../../../board/api/incidentBoardApi', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../../board/api/incidentBoardApi')>()),
  useIncidentBoardQuery: vi.fn(),
}));

vi.mock('../../../incident/api/incidentCommandApi', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../../incident/api/incidentCommandApi')>()),
  useCloseIncidentMutation: vi.fn(),
}));

const INCIDENT_ID = '6a28ddad-6a5b-4b2b-a676-fac5c2a35801';

describe('IncidentClosePage', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(useOperationalPeriodListQuery).mockReturnValue({
      data: undefined,
      isLoading: false,
      isError: false,
    } as unknown as ReturnType<typeof useOperationalPeriodListQuery>);
    vi.mocked(useIncidentBoardQuery).mockReturnValue({
      data: undefined,
      isLoading: false,
      isError: false,
    } as unknown as ReturnType<typeof useIncidentBoardQuery>);
    vi.mocked(useCloseIncidentMutation).mockReturnValue({
      mutateAsync: vi.fn(),
      isPending: false,
    } as unknown as ReturnType<typeof useCloseIncidentMutation>);
  });

  test('진행 중 사건의 종료 경고에는 파기 대상이 폴리폰이 아니라 현장 인원 위치로 나온다', () => {
    mockDetail(activeIncidentDetail());

    renderPage();

    const pageText = document.body.textContent ?? '';
    expect(pageText).toContain('실종자 개인정보, 사진, 현장 인원 위치, 경로 좌표는 파기 절차로 전환되며');
    expect(pageText).not.toContain('폴리폰');
  });

  test('종료 사건 요약에는 다시 노출하지 않는 정보가 폴리폰이 아니라 현장 인원 위치로 나온다', () => {
    mockDetail(closedIncidentDetail());

    renderPage();

    const pageText = document.body.textContent ?? '';
    expect(pageText).toContain('실종자 개인정보, 현장 인원 위치, 경로 좌표, 실시간');
    expect(pageText).not.toContain('폴리폰');
  });

  test('확인 문구를 정확히 입력해야 종료를 확정할 수 있고, 성공하면 종료 사건 요약으로 바뀐다', async () => {
    // given: 진행 중 사건의 종료 확인 창을 열었다.
    const mutateAsync = vi.fn().mockResolvedValue(closedIncidentDetail());
    mockCloseMutation(mutateAsync);
    mockDetail(activeIncidentDetail());
    renderPage();
    fireEvent.click(screen.getByRole('button', { name: '사건 종료' }));
    fireEvent.change(screen.getByRole('textbox'), { target: { value: '다른 문구' } });
    expect(screen.getByRole('button', { name: '종료 확정' })).toBeDisabled();

    // when: 확인 문구를 입력하고 종료를 확정한다.
    fireEvent.change(screen.getByRole('textbox'), { target: { value: '하천변 야간 실종자 수색' } });
    fireEvent.click(screen.getByRole('button', { name: '종료 확정' }));

    // then: 종료 명령을 한 번 보내고, 확인 창을 닫은 뒤 종료 시각을 보여 준다.
    expect(await screen.findByText('비식별 종료 요약')).toBeInTheDocument();
    expect(screen.getByText('2026-11-25 19:30')).toBeInTheDocument();
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    expect(mutateAsync).toHaveBeenCalledTimes(1);
    expect(mutateAsync).toHaveBeenCalledWith({
      incidentId: INCIDENT_ID,
      request: { closeReason: 'WEB_FINAL_COMMAND', confirmPersonalDataRemoval: true },
      idempotencyKey: expect.any(String),
    });
  });

  test('종료 명령이 실패하면 확인 창을 유지한 채 오류가 나오고, 확인 창을 다시 열면 오류와 입력이 지워진다', async () => {
    // given: 서버에서 종료 명령이 거절된다.
    mockCloseMutation(vi.fn().mockRejectedValue(new ApiHttpError(403, 'role_denied', {})));
    mockDetail(activeIncidentDetail());
    renderPage();
    fireEvent.click(screen.getByRole('button', { name: '사건 종료' }));
    fireEvent.change(screen.getByRole('textbox'), { target: { value: '하천변 야간 실종자 수색' } });

    // when: 종료를 확정한다.
    fireEvent.click(screen.getByRole('button', { name: '종료 확정' }));

    // then: 오류가 나오고 확인 창은 남는다.
    expect(await screen.findByText('사건 종료 권한이 없습니다.')).toBeInTheDocument();
    expect(screen.getByRole('dialog')).toBeInTheDocument();

    // when: 확인 창을 다시 연다.
    fireEvent.click(screen.getByRole('button', { name: '사건 종료' }));

    // then: 오류와 입력이 지워진다.
    expect(screen.queryByText('사건 종료 권한이 없습니다.')).not.toBeInTheDocument();
    expect(screen.getByRole('textbox')).toHaveValue('');
  });
});

function mockCloseMutation(mutateAsync: ReturnType<typeof vi.fn>) {
  vi.mocked(useCloseIncidentMutation).mockReturnValue({
    mutateAsync,
    isPending: false,
  } as unknown as ReturnType<typeof useCloseIncidentMutation>);
}

function renderPage() {
  render(<IncidentClosePage incidentId={INCIDENT_ID} onBackToIncidents={vi.fn()} onOpenLogin={vi.fn()} />);
}

function mockDetail(data: IncidentDetailResponse) {
  vi.mocked(useIncidentDetailQuery).mockReturnValue({
    data,
    isLoading: false,
    isError: false,
    refetch: vi.fn(),
  } as unknown as ReturnType<typeof useIncidentDetailQuery>);
}

function activeIncidentDetail(): ActiveIncidentDetailResponse {
  return {
    id: INCIDENT_ID,
    incidentId: INCIDENT_ID,
    title: '하천변 야간 실종자 수색',
    status: 'OPEN',
    openedAt: '2026-11-25T00:30:00Z',
    version: 1,
    missingPerson: null,
    assignments: [],
  };
}

function closedIncidentDetail(): TerminalIncidentDetailResponse {
  return {
    id: INCIDENT_ID,
    incidentId: INCIDENT_ID,
    status: 'CLOSED',
    version: 2,
    closedAt: '2026-11-25T10:30:00Z',
    writeDisabledReason: 'incident_closed',
    terminalSnapshot: {
      id: 'terminal-snapshot-5801',
      incidentId: INCIDENT_ID,
      status: 'CLOSED',
      version: 2,
      closedAt: '2026-11-25T10:30:00Z',
      writeDisabledReason: 'incident_closed',
    },
  };
}
