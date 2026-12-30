import { ApiHttpError } from '../../../shared/api/client';
import { readSlotRows, readString } from '../../../shared/model/boardSlotRows';
import type { IncidentBoardResponse } from '../../../shared/api/incidentBoardResponse';
import type { CloseIncidentResponse } from '../../incident/api/incidentCommandApi';
import type { IncidentDetailResponse } from '../../incident/api/incidentReadApi';
import type { OperationalPeriodListResponse } from '../../operationalPeriod/api/operationalPeriodApi';
import { formatFieldStaffCount } from './fieldStaffCount';

export type IncidentCloseViewModel = {
  status: 'active' | 'closed' | null;
  statusLabel: '진행중' | '종료';
  incidentTitle: string;
  missingPersonLabel: string;
  lastSeenLocationLabel: string;
  openedAtLabel: string;
  closedAtLabel: string;
  currentOperationalPeriodLabel: string;
  operationalPeriodCountLabel: string;
  fieldStaffCountLabel: string;
  markerCountLabel: string;
  markerSummaryLabel: string;
  timestampLabel: string;
  expectedConfirmText: string;
};

type IncidentCloseViewModelSource = {
  incidentId: string;
  detail: IncidentDetailResponse | null;
  closeResponse: CloseIncidentResponse | null;
  operationalPeriods: OperationalPeriodListResponse | undefined;
  board: IncidentBoardResponse | null;
  now: Date;
};

type MarkerSummary = {
  total: number;
  clue: number;
  found: number;
  field: number;
  support: number;
  note: number;
};

export function createIncidentCloseViewModel({
  incidentId,
  detail,
  closeResponse,
  operationalPeriods,
  board,
  now,
}: IncidentCloseViewModelSource): IncidentCloseViewModel {
  const activeDetail = detail?.status === 'OPEN' ? detail : null;
  const terminalDetail = closeResponse ?? (detail?.status === 'CLOSED' ? detail : null);
  const isClosed = Boolean(terminalDetail);
  const missingPerson = activeDetail?.missingPerson ?? null;
  const markerSummary = createMarkerSummary(board);

  return {
    status: isClosed ? 'closed' : activeDetail ? 'active' : null,
    statusLabel: isClosed ? '종료' : '진행중',
    incidentTitle: activeDetail?.title ?? (terminalDetail ? '종료 사건' : '사건 종료 확인'),
    missingPersonLabel: missingPerson?.displayName?.trim() || '-',
    lastSeenLocationLabel: missingPerson?.lastSeenLocationText?.trim() || '-',
    openedAtLabel: formatNullableDate(activeDetail?.openedAt),
    closedAtLabel: formatNullableDate(terminalDetail?.closedAt ?? terminalDetail?.terminalSnapshot.closedAt),
    currentOperationalPeriodLabel: formatCurrentOperationalPeriod(operationalPeriods),
    operationalPeriodCountLabel: formatCount(operationalPeriods?.items.length ?? null, '차'),
    fieldStaffCountLabel: formatFieldStaffCount(board, isClosed),
    markerCountLabel: formatCount(markerSummary?.total ?? null, '개'),
    markerSummaryLabel: formatMarkerSummary(markerSummary),
    timestampLabel: formatKstDateTime(board?.serverTs ? new Date(board.serverTs) : now),
    expectedConfirmText: missingPerson?.displayName?.trim() || activeDetail?.title?.trim() || incidentId,
  };
}

export function getCloseErrorMessage(error: unknown) {
  if (error instanceof ApiHttpError) {
    if (error.code === 'write_conflict') {
      return '사건 종료 상태가 변경되었습니다. 새로고침 후 다시 시도하세요.';
    }

    if (error.code === 'role_denied') {
      return '사건 종료 권한이 없습니다.';
    }

    if (error.code === 'incident_closed') {
      return '이미 종료된 사건입니다.';
    }

    return `사건 종료 처리에 실패했습니다. (${error.code})`;
  }

  return '사건 종료 처리에 실패했습니다.';
}

function formatCurrentOperationalPeriod(response: OperationalPeriodListResponse | undefined) {
  const periods = response?.items ?? [];
  if (periods.length === 0) return '-';

  const current =
    periods.find((period) => period.id === response?.currentOpId) ??
    periods.find((period) => period.status === 'ACTIVE') ??
    [...periods].sort((left, right) => right.sequenceNumber - left.sequenceNumber)[0];

  if (!current) return '-';
  return `OP ${current.sequenceNumber}차 - ${formatOperationalPeriodReason(current.reason)}`;
}

function formatOperationalPeriodReason(reason: string) {
  if (reason === 'INITIAL') return '초기 수색';
  if (reason === 'RE_SEARCH') return '재수색';
  if (reason === 'AREA_CHANGED') return '구역 변경';
  if (reason === 'OTHER') return '기타';
  return '수색';
}

function createMarkerSummary(board: IncidentBoardResponse | null): MarkerSummary | null {
  if (!board) return null;

  const rows = readSlotRows(board, 'marker');
  const summary: MarkerSummary = { total: rows.length, clue: 0, found: 0, field: 0, support: 0, note: 0 };
  rows.forEach((row) => {
    const markerType = readString(row, 'markerType') ?? readString(row, 'marker_type') ?? readString(row, 'type');
    switch (markerType) {
      case 'CLUE':
        summary.clue += 1;
        break;
      case 'PERSON_FOUND':
        summary.found += 1;
        break;
      case 'FIELD_CONDITION':
        summary.field += 1;
        break;
      case 'SUPPORT_REQUEST':
        summary.support += 1;
        break;
      default:
        summary.note += 1;
        break;
    }
  });
  return summary;
}

function formatMarkerSummary(summary: MarkerSummary | null) {
  if (!summary) return '-';
  return `${summary.total}개 (단서 ${summary.clue}, 발견 ${summary.found}, 지형 ${summary.field}, 지원 ${summary.support}, 메모 ${summary.note})`;
}

function formatCount(value: number | null, unit: string) {
  return typeof value === 'number' ? `${value}${unit}` : '-';
}

function formatNullableDate(value: string | null | undefined) {
  return value ? formatKstDateTime(new Date(value)) : '-';
}

function formatKstDateTime(date: Date) {
  if (Number.isNaN(date.getTime())) return '-';

  const parts = new Intl.DateTimeFormat('en-CA', {
    timeZone: 'Asia/Seoul',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
    hourCycle: 'h23',
  })
    .formatToParts(date)
    .reduce<Record<string, string>>((dateParts, part) => {
      dateParts[part.type] = part.value;
      return dateParts;
    }, {});

  return `${parts.year}-${parts.month}-${parts.day} ${parts.hour}:${parts.minute}`;
}
