import { apiClient, createIdempotencyKey } from '../../../shared/api/client';

export type ImportIncidentResponseDto = {
  id: string;
  incidentId: string;
  status: 'OPEN' | 'CLOSED' | string;
  version: number;
  assignmentAccountIds: string[];
};

export async function importIncident(sourceIncidentId: string) {
  return apiClient.request<ImportIncidentResponseDto>('/incidents/import', {
    method: 'POST',
    idempotencyKey: createIdempotencyKey('incident-import'),
    body: {
      sourceIncidentId,
    },
  });
}
