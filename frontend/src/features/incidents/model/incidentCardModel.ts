import type {
  ActiveIncidentDetailResponse,
  IncidentAssignmentSummary,
  IncidentDetailResponse,
  IncidentListItem,
} from '../../incident/api/incidentReadApi';
import type { IncidentCard, IncidentStatus } from '../domain/entities/Incident';

export function createIncidentCard(item: IncidentListItem, detail: IncidentDetailResponse | null): IncidentCard {
  if (isActiveIncidentDetail(detail)) {
    return createActiveIncidentCard(item, detail);
  }

  return {
    id: item.incidentId,
    title: item.title,
    status: getIncidentStatus(item.status),
    lastSeenLocationLabel: '-',
    lastSeenAtLabel: '-',
    timeKind: item.closedAt ? '종료 시각' : '접수 시각',
    timeLabel: item.closedAt ? formatKstDateTime(new Date(item.closedAt)) : '-',
    currentPhase: `v${item.version}`,
    assignedOrganization: '-',
    assignedTeam: '-',
    activeOpId: item.activeOpId ?? null,
  };
}

function createActiveIncidentCard(item: IncidentListItem, detail: ActiveIncidentDetailResponse): IncidentCard {
  const missingPerson = detail.missingPerson;
  const assignmentSummary = summarizeAssignments(detail.assignments);
  const displayName = missingPerson?.displayName?.trim() || null;
  const lastSeenLocation = missingPerson?.lastSeenLocationText?.trim() || null;
  const lastSeenAt = missingPerson?.lastSeenAt ? formatKstDateTime(new Date(missingPerson.lastSeenAt)) : null;

  return {
    id: item.incidentId,
    title: detail.title || item.title,
    status: getIncidentStatus(detail.status),
    lastSeenLocationLabel: lastSeenLocation ?? '-',
    lastSeenAtLabel: lastSeenAt ?? '-',
    timeKind: '접수 시각',
    timeLabel: detail.openedAt ? formatKstDateTime(new Date(detail.openedAt)) : '-',
    currentPhase: displayName ? `실종자 ${displayName}` : `v${detail.version}`,
    assignedOrganization: assignmentSummary.organization,
    assignedTeam: assignmentSummary.team,
    activeOpId: item.activeOpId ?? null,
  };
}

function getIncidentStatus(status: string): IncidentStatus {
  return status === 'CLOSED' ? '종료됨' : '진행 중';
}

function summarizeAssignments(assignments: readonly IncidentAssignmentSummary[]) {
  if (assignments.length === 0) {
    return {
      organization: '배정 없음',
      team: '배정 없음',
    };
  }

  const displayNames = assignments
    .map((assignment) => assignment.accountDisplayName?.trim())
    .filter((value): value is string => Boolean(value));
  const roleCounts = countBy(assignments.map((assignment) => formatIncidentRole(assignment.incidentRole)));
  const organizationCounts = countBy(
    assignments.map((assignment) => formatOrganizationType(assignment.organizationType)),
  );

  return {
    organization: formatCountSummary(organizationCounts),
    team:
      displayNames.length > 0 ? formatNameSummary(displayNames, assignments.length) : formatCountSummary(roleCounts),
  };
}

function countBy(values: readonly string[]) {
  return values.reduce<Record<string, number>>((counts, value) => {
    counts[value] = (counts[value] ?? 0) + 1;
    return counts;
  }, {});
}

function formatCountSummary(counts: Record<string, number>) {
  return Object.entries(counts)
    .map(([label, count]) => `${label} ${count}`)
    .join(', ');
}

function formatNameSummary(displayNames: readonly string[], totalCount: number) {
  const [firstName] = displayNames;
  if (!firstName) return `${totalCount}명 배정`;
  const extraCount = totalCount - 1;
  return extraCount > 0 ? `${firstName} 외 ${extraCount}명` : firstName;
}

function formatIncidentRole(role: string) {
  if (role === 'MEMBER') return '대원';
  if (role === 'FIELD_COMMANDER') return '현장지휘';
  if (role === 'INCIDENT_COMMANDER') return '사건지휘';
  return role || '역할미상';
}

function formatOrganizationType(type: string | null) {
  if (type === 'MISSING_TEAM') return '실종팀';
  if (type === 'SUPPORT_UNIT') return '지원부서';
  if (type === 'POLICE_SUBSTATION') return '파출소';
  return type || '조직미상';
}

function isActiveIncidentDetail(detail: IncidentDetailResponse | null): detail is ActiveIncidentDetailResponse {
  return detail?.status === 'OPEN' && 'assignments' in detail;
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
  })
    .formatToParts(date)
    .reduce<Record<string, string>>((dateParts, part) => {
      dateParts[part.type] = part.value;
      return dateParts;
    }, {});

  return `${parts.year}-${parts.month}-${parts.day} ${parts.hour}:${parts.minute}`;
}
