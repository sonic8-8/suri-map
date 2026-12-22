import { formatIncidentContextEyebrow, type SuriMapPageHeaderIncidentContext } from '../../../shared/ui';
import type { OperationalPeriodListResponse } from '../../operationalPeriod/api/operationalPeriodApi';
import type {
  IncidentAssignmentSummary,
  IncidentDetailResponse,
  IncidentMissingPersonSummary,
} from '../api/incidentReadApi';

export type IncidentStatusTone = 'active' | 'closed';

export type DetailRowViewModel = {
  label: string;
  value: string | null | undefined;
  tone?: IncidentStatusTone;
};

export type MissingPersonViewModel = {
  person: { displayName: string; photoUrl: string | null; rows: DetailRowViewModel[] } | null;
  additionalNotice: string | null;
};

export type AssignmentRowViewModel = {
  key: string;
  displayName: string;
  roleLabel: string;
  accountTypeLabel: string;
  organizationLabel: string;
  assignedAtLabel: string;
};

export type IncidentSummaryViewModel = {
  openedDateLabel: string;
  openedTimeLabel: string;
  lastSeenDateLabel: string;
  lastSeenTimeLabel: string;
  elapsedLabel: string;
  elapsedBaseLabel: string;
  assignmentCountLabel: string;
  assignmentRoleSummary: string;
  versionLabel: string;
};

export type IncidentDetailViewModel = {
  incidentId: string;
  infoRows: DetailRowViewModel[];
  additionalNotice: string | null;
  missingPerson: MissingPersonViewModel | null;
  terminalRows: DetailRowViewModel[] | null;
  assignments: AssignmentRowViewModel[] | null;
  summary: IncidentSummaryViewModel;
};

type IncidentDetailViewModelSource = {
  detail: IncidentDetailResponse;
  searchRoundLabel: string;
  now: Date;
};

export function createIncidentDetailViewModel({
  detail,
  searchRoundLabel,
  now,
}: IncidentDetailViewModelSource): IncidentDetailViewModel {
  return {
    incidentId: detail.incidentId,
    infoRows: createInfoRows(detail, searchRoundLabel),
    additionalNotice: readAdditionalNotice(detail),
    missingPerson: 'missingPerson' in detail ? createMissingPersonViewModel(detail.missingPerson) : null,
    terminalRows: 'missingPerson' in detail ? null : createTerminalRows(detail),
    assignments: 'assignments' in detail ? detail.assignments.map(createAssignmentRow) : null,
    summary: createIncidentSummary(detail, now),
  };
}

function createInfoRows(detail: IncidentDetailResponse, searchRoundLabel: string): DetailRowViewModel[] {
  const rows: DetailRowViewModel[] = [
    detail.status === 'CLOSED'
      ? { label: '진행 상태', value: '종료', tone: 'closed' }
      : { label: '진행 상태', value: '진행 중', tone: 'active' },
    { label: '수색 차수', value: searchRoundLabel },
  ];
  if ('openedAt' in detail) rows.push({ label: '접수 시각', value: formatNullableDate(detail.openedAt) });
  if ('closedAt' in detail) rows.push({ label: '종료 시각', value: formatNullableDate(detail.closedAt) });
  if ('title' in detail) rows.push({ label: '사건명', value: detail.title });
  if ('writeDisabledReason' in detail) {
    rows.push({ label: '수정 제한', value: formatWriteDisabledReason(detail.writeDisabledReason) });
  }
  if ('assignments' in detail) rows.push({ label: '참여 계정', value: `${detail.assignments.length}개` });
  return rows;
}

function createMissingPersonViewModel(missingPerson: IncidentMissingPersonSummary | null): MissingPersonViewModel {
  return {
    person: missingPerson
      ? {
          displayName: missingPerson.displayName,
          photoUrl: missingPerson.photoUrl,
          rows: [
            { label: '이름', value: missingPerson.displayName },
            { label: '사진', value: formatPhotoStatus(missingPerson) },
            { label: '최종 목격 시각', value: formatNullableDate(missingPerson.lastSeenAt) },
            { label: '최종 목격 장소', value: missingPerson.lastSeenLocationText },
            { label: '인상착의', value: missingPerson.appearanceText },
          ],
        }
      : null,
    additionalNotice: readAdditionalNotice(missingPerson),
  };
}

function createTerminalRows(detail: Extract<IncidentDetailResponse, { status: 'CLOSED' }>): DetailRowViewModel[] {
  return [
    { label: '진행 상태', value: '종료', tone: 'closed' },
    { label: '기록 상태', value: formatTerminalRecordStatus(detail.terminalSnapshot.status) },
    { label: '종료 시각', value: formatNullableDate(detail.terminalSnapshot.closedAt) },
    { label: '수정 제한', value: formatWriteDisabledReason(detail.terminalSnapshot.writeDisabledReason) },
  ];
}

function createAssignmentRow(assignment: IncidentAssignmentSummary): AssignmentRowViewModel {
  return {
    key: `${assignment.accountId}-${assignment.incidentRole}`,
    displayName: formatAssignmentDisplayName(assignment),
    roleLabel: formatIncidentRole(assignment.incidentRole),
    accountTypeLabel: formatAccountType(assignment.accountType),
    organizationLabel: formatOrganizationType(assignment.organizationType),
    assignedAtLabel: formatNullableDate(assignment.assignedAt),
  };
}

function createIncidentSummary(detail: IncidentDetailResponse, now: Date): IncidentSummaryViewModel {
  const openedAt = 'openedAt' in detail ? detail.openedAt : null;
  const lastSeenAt = 'missingPerson' in detail ? detail.missingPerson?.lastSeenAt : null;
  const assignments = 'assignments' in detail ? detail.assignments : [];

  return {
    openedDateLabel: formatDateOnly(openedAt),
    openedTimeLabel: formatTimeOnly(openedAt),
    lastSeenDateLabel: formatDateOnly(lastSeenAt),
    lastSeenTimeLabel: formatTimeOnly(lastSeenAt),
    elapsedLabel: formatElapsedSince(openedAt, now),
    elapsedBaseLabel: `기준: ${formatKstDateTime(now)}`,
    assignmentCountLabel: `${assignments.length}개`,
    assignmentRoleSummary: formatAssignmentRoleSummary(assignments),
    versionLabel: formatIncidentContextEyebrow(detail.version),
  };
}

export function createIncidentContext(detail: IncidentDetailResponse | null): SuriMapPageHeaderIncidentContext {
  if (detail?.status === 'CLOSED') {
    return {
      avatarLabel: '종료',
      eyebrow: formatIncidentContextEyebrow(detail.version),
      title: '종료된 실종 사건',
      metrics: [
        { label: '종료 시각', value: formatNullableDate(detail.closedAt) },
        { label: '수정 제한', value: formatWriteDisabledReason(detail.writeDisabledReason) },
        { label: '기록 상태', value: formatTerminalRecordStatus(detail.terminalSnapshot.status) },
      ],
      statusLabel: '종료',
      statusTone: 'terminal',
    };
  }

  const missingPerson = detail?.missingPerson ?? null;
  const displayName = missingPerson?.displayName?.trim() || null;

  return {
    avatarLabel: displayName ? displayName.slice(0, 4) : '사건',
    eyebrow: formatIncidentContextEyebrow(detail?.version),
    title: detail?.title || (displayName ? `${displayName} 실종 사건` : '실종 사건'),
    metrics: [
      { label: '실종자', value: displayName ?? '-' },
      {
        label: '최종 목격',
        value: createLastSeenLabel(missingPerson?.lastSeenAt, missingPerson?.lastSeenLocationText),
      },
      { label: '참여 계정', value: detail ? `${detail.assignments.length}개` : '-' },
    ],
    statusLabel: '진행 중',
    statusTone: 'active',
  };
}

export function createPageTitle(detail: IncidentDetailResponse | null) {
  if (!detail) return '사건 정보를 불러오는 중';
  if (detail.status === 'CLOSED') return '종료된 실종 사건';
  return detail.title || `${detail.missingPerson?.displayName ?? '실종자'} 실종 사건`;
}

export function formatSearchRound(
  response: OperationalPeriodListResponse | undefined,
  isLoading: boolean,
  isError: boolean,
) {
  if (isLoading) return '확인 중';
  if (isError) return '확인 실패';

  const periods = response?.items ?? [];
  if (periods.length === 0) return '미지정';

  const currentPeriod =
    periods.find((period) => period.id === response?.currentOpId) ??
    periods.find((period) => period.status === 'ACTIVE') ??
    [...periods].sort((left, right) => right.sequenceNumber - left.sequenceNumber)[0];

  return currentPeriod ? `${currentPeriod.sequenceNumber}차` : '미지정';
}

function readAdditionalNotice(source: unknown) {
  if (!source || typeof source !== 'object') return null;
  const record = source as Record<string, unknown>;
  const keys = [
    'additionalNotice',
    'additionalNote',
    'additionalNotes',
    'additionalInformation',
    'additionalMessage',
    'notice',
    'memo',
    'remark',
  ];

  for (const key of keys) {
    const value = record[key];
    if (typeof value === 'string' && value.trim()) return value.trim();
  }

  return null;
}

function createLastSeenLabel(lastSeenAt: string | undefined, lastSeenLocationText: string | undefined) {
  const timeLabel = lastSeenAt ? formatKstDateTime(new Date(lastSeenAt)) : null;
  const locationLabel = lastSeenLocationText?.trim() || null;

  if (timeLabel && locationLabel) return `${timeLabel} / ${locationLabel}`;
  return timeLabel ?? locationLabel ?? '-';
}

function formatNullableDate(value: string | null | undefined) {
  return value ? formatKstDateTime(new Date(value)) : '-';
}

function formatDateOnly(value: string | null | undefined) {
  if (!value) return '-';
  const formatted = formatKstDateTime(new Date(value));
  return formatted === '-' ? '-' : formatted.slice(0, 10);
}

function formatTimeOnly(value: string | null | undefined) {
  if (!value) return '-';
  const formatted = formatKstDateTime(new Date(value));
  return formatted === '-' ? '-' : formatted.slice(11);
}

function formatElapsedSince(value: string | null | undefined, now: Date) {
  if (!value) return '-';
  const startedAt = new Date(value).getTime();
  if (Number.isNaN(startedAt)) return '-';
  const diffMs = Math.max(0, now.getTime() - startedAt);
  const totalMinutes = Math.floor(diffMs / 60000);
  const days = Math.floor(totalMinutes / 1440);
  const hours = Math.floor((totalMinutes % 1440) / 60);
  const minutes = totalMinutes % 60;
  if (days > 0) return `${days}일 ${hours}시간`;
  if (hours > 0) return `${hours}시간 ${minutes}분`;
  return `${minutes}분`;
}

function formatAssignmentRoleSummary(assignments: IncidentAssignmentSummary[]) {
  const field = assignments.filter((assignment) => assignment.incidentRole === 'FIELD_COMMANDER').length;
  const support = assignments.filter((assignment) => assignment.incidentRole === 'MEMBER').length;
  const commander = assignments.filter((assignment) => assignment.incidentRole === 'INCIDENT_COMMANDER').length;
  const values = [
    commander > 0 ? `지휘 ${commander}` : null,
    field > 0 ? `현장 ${field}` : null,
    support > 0 ? `지원 ${support}` : null,
  ].filter(Boolean);
  return values.join(' · ') || '역할 확인 필요';
}

export function formatKstDateTime(date: Date) {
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

function formatPhotoStatus(missingPerson: IncidentMissingPersonSummary) {
  if (missingPerson.photoUrl || missingPerson.photoObjectKey) return '등록됨';
  return '없음';
}

function formatAssignmentDisplayName(assignment: IncidentAssignmentSummary) {
  const displayName = assignment.accountDisplayName?.trim();
  if (displayName) return displayName;

  const values = [
    formatOrganizationType(assignment.organizationType),
    formatAccountType(assignment.accountType),
    formatIncidentRole(assignment.incidentRole),
  ].filter((value) => value !== '-');

  return values.join(' ') || '참여 계정';
}

function formatAccountType(value: string | null) {
  if (value === 'TEAM') return '팀';
  if (value === 'PATROL_CAR') return '순찰차';
  if (value === 'COMMAND') return '지휘';
  return value ? '기타 계정' : '-';
}

function formatOrganizationType(value: string | null) {
  if (value === 'MISSING_TEAM') return '실종팀';
  if (value === 'SUPPORT_UNIT') return '지원부대';
  if (value === 'POLICE_SUBSTATION') return '파출소';
  return value ? '기타 조직' : '-';
}

function formatIncidentRole(value: string) {
  if (value === 'MEMBER') return '수색 대원';
  if (value === 'FIELD_COMMANDER') return '현장 지휘';
  if (value === 'INCIDENT_COMMANDER') return '사건 지휘';
  return value ? '참여 계정' : '-';
}

function formatTerminalRecordStatus(value: string) {
  if (value === 'CLOSED') return '종료 기록 보존';
  if (value === 'PURGED') return '데이터 삭제 완료';
  return value ? '기록 확인됨' : '-';
}

function formatWriteDisabledReason(value: string) {
  if (value === 'incident_closed') return '사건 종료 후 수정 불가';
  if (value === 'purged') return '데이터 삭제 완료';
  if (value === 'none') return '제한 없음';
  return value ? '수정 제한' : '-';
}
