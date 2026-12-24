import { apiRequest } from '../../../shared/api/client';
import type { IncidentBoardResponse } from '../../../shared/api/incidentBoardResponse';

export function getAreaEditBoard(incidentId: string) {
  return apiRequest<IncidentBoardResponse>(`/incidents/${encodeURIComponent(incidentId)}/board`);
}
