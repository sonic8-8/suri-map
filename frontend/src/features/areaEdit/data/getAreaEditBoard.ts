import { apiClient } from '../../../shared/api/client';
import type { IncidentBoardResponse } from '../../../shared/api/incidentBoardResponse';

export function getAreaEditBoard(incidentId: string) {
  return apiClient.request<IncidentBoardResponse>(`/incidents/${encodeURIComponent(incidentId)}/board`);
}
