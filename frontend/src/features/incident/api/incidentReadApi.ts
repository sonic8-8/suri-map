import { queryOptions, useQueries, useQuery } from '@tanstack/react-query';
import { apiClient, type ApiClient } from '../../../shared/api/client';

export interface IncidentListResponse {
  items: IncidentListItem[];
}

export interface IncidentListItem {
  id: string;
  incidentId: string;
  title: string;
  status: string;
  version: number;
  closedAt: string | null;
  // 진행 중 수색 차수. 상황판 진입 때 경로 조회를 상황판 응답과 동시에 시작하는 데 쓴다.
  activeOpId?: string | null;
}

export type IncidentDetailResponse = ActiveIncidentDetailResponse | TerminalIncidentDetailResponse;

export interface ActiveIncidentDetailResponse {
  id: string;
  incidentId: string;
  title: string;
  status: 'OPEN';
  openedAt: string | null;
  version: number;
  missingPerson: IncidentMissingPersonSummary | null;
  assignments: IncidentAssignmentSummary[];
}

export interface TerminalIncidentDetailResponse {
  id: string;
  incidentId: string;
  status: 'CLOSED';
  version: number;
  closedAt: string;
  terminalSnapshot: IncidentTerminalSnapshot;
  writeDisabledReason: string;
}

export interface IncidentMissingPersonSummary {
  incidentId: string;
  displayName: string;
  photoObjectKey: string;
  photoUrl: string | null;
  appearanceText: string;
  lastSeenLocationText: string;
  lastSeenAt: string;
}

export interface IncidentAssignmentSummary {
  accountId: string;
  accountDisplayName: string | null;
  accountType: string | null;
  organizationType: string | null;
  incidentRole: string;
  assignedAt: string;
}

export interface IncidentTerminalSnapshot {
  id: string;
  incidentId: string;
  status: string;
  version: number;
  closedAt: string;
  writeDisabledReason: string;
}

export const incidentQueryKeys = {
  all: ['incidents'] as const,
  list: (status?: string) => [...incidentQueryKeys.all, 'list', status ?? 'all'] as const,
  detail: (incidentId: string) => [...incidentQueryKeys.all, 'detail', incidentId] as const,
};

export function createIncidentReadApi(client: ApiClient = apiClient) {
  return {
    list: (status?: string) =>
      client.get<IncidentListResponse>('/incidents', {
        query: status ? { status } : undefined,
      }),
    detail: (incidentId: string) => client.get<IncidentDetailResponse>(`/incidents/${incidentId}`),
  };
}

export const incidentReadApi = createIncidentReadApi();

export type IncidentDetailDto = IncidentDetailResponse;

export function getIncidentDetail(incidentId: string) {
  return incidentReadApi.detail(incidentId);
}

function incidentDetailQueryOptions(incidentId: string) {
  return queryOptions({
    queryKey: incidentQueryKeys.detail(incidentId),
    queryFn: () => incidentReadApi.detail(incidentId),
  });
}

// 목록 화면을 떠나 있는 동안에는 사건 이벤트를 받지 못하므로, 목록과 상세 모두 화면을 열 때마다 다시 조회한다.
export function useIncidentListQuery(status?: string) {
  return useQuery({
    queryKey: incidentQueryKeys.list(status),
    queryFn: () => incidentReadApi.list(status),
    refetchOnMount: 'always',
  });
}

export function useIncidentDetailQueries(incidentIds: readonly string[]) {
  return useQueries({
    queries: incidentIds.map((incidentId) => ({
      ...incidentDetailQueryOptions(incidentId),
      refetchOnMount: 'always' as const,
    })),
  });
}

export function useIncidentDetailQuery(incidentId: string | null | undefined) {
  return useQuery({ ...incidentDetailQueryOptions(incidentId ?? ''), enabled: Boolean(incidentId) });
}
