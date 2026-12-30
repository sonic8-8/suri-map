import { useQuery } from '@tanstack/react-query';
import { apiClient, type ApiClient, type ApiQuery } from '../../../shared/api/client';

export type SearchPathStatus = 'RECORDING' | 'PAUSED' | 'ENDED';
export type MovementType = 'VEHICLE' | 'FOOT' | 'UNKNOWN';

export interface SearchPathListQuery {
  incidentId: string;
  opId?: string;
  accountId?: string;
  includeGeometry?: boolean;
  geometryMode?: string;
  sinceVersion?: number;
  limit?: number;
  sort?: string;
  movementType?: MovementType;
}

export interface SearchPathListResponse {
  paths: SearchPathItem[];
}

export interface SearchPathItem {
  id: string;
  incidentId: string;
  opId: string;
  accountId: string;
  status: SearchPathStatus;
  version: number;
}

export interface SearchPathApi {
  list(query: SearchPathListQuery): Promise<SearchPathListResponse>;
}

export const searchPathQueryKeys = {
  all: ['searchPaths'] as const,
  list: (query: SearchPathListQuery) => [...searchPathQueryKeys.all, 'list', query] as const,
};

export function createSearchPathApi(client: ApiClient = apiClient): SearchPathApi {
  return {
    list: (query) =>
      client.get<SearchPathListResponse>('/search-paths', {
        query: toApiQuery(query),
      }),
  };
}

export const searchPathApi = createSearchPathApi();

export function useSearchPathListQuery(query: SearchPathListQuery, api: SearchPathApi = searchPathApi) {
  return useQuery({
    queryKey: searchPathQueryKeys.list(query),
    queryFn: () => api.list(query),
    enabled: Boolean(query.incidentId),
  });
}

function toApiQuery(query: SearchPathListQuery): ApiQuery {
  return {
    incidentId: query.incidentId,
    opId: query.opId,
    accountId: query.accountId,
    includeGeometry: query.includeGeometry,
    geometryMode: query.geometryMode,
    sinceVersion: query.sinceVersion,
    limit: query.limit,
    sort: query.sort,
    movementType: query.movementType,
  };
}
