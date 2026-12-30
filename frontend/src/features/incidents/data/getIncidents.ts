import { ApiHttpError, apiClient, getStoredAccessToken } from '../../../shared/api/client';

export type IncidentListItemDto = {
  id: string;
  incidentId: string;
  title: string;
  status: 'OPEN' | 'CLOSED' | string;
  version: number;
  closedAt: string | null;
};

export type IncidentListResponseDto = {
  items: IncidentListItemDto[];
};

export function getIncidents() {
  const accessToken = getStoredAccessToken();
  if (!accessToken) {
    throw new ApiHttpError(401, 'unauthorized', { error: 'unauthorized' });
  }

  return apiClient.request<IncidentListResponseDto>('/incidents', { accessToken });
}
