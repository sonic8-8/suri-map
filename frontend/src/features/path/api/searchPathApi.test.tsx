import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { renderHook, waitFor } from '@testing-library/react';
import type { ReactNode } from 'react';
import { describe, expect, test, vi } from 'vitest';
import type { ApiClient } from '../../../shared/api/client';
import {
  createSearchPathApi,
  searchPathQueryKeys,
  type SearchPathListResponse,
  useSearchPathListQuery,
} from './searchPathApi';

describe('search path API', () => {
  test('requests search paths with canonical query parameters', async () => {
    const response: SearchPathListResponse = { paths: [] };
    const client = fakeApiClient(response);
    const api = createSearchPathApi(client);

    await expect(
      api.list({
        incidentId: INCIDENT_ID,
        opId: OP_ID,
        accountId: ACCOUNT_ID,
        includeGeometry: true,
        geometryMode: 'FULL',
        sinceVersion: 3,
        limit: 50,
        sort: 'clientTs,asc',
        movementType: 'FOOT',
      }),
    ).resolves.toBe(response);

    expect(client.get).toHaveBeenCalledWith('/search-paths', {
      query: {
        incidentId: INCIDENT_ID,
        opId: OP_ID,
        accountId: ACCOUNT_ID,
        includeGeometry: true,
        geometryMode: 'FULL',
        sinceVersion: 3,
        limit: 50,
        sort: 'clientTs,asc',
        movementType: 'FOOT',
      },
    });
  });

  test('uses stable query keys for path list cache', () => {
    expect(searchPathQueryKeys.list({ incidentId: INCIDENT_ID })).toEqual([
      'searchPaths',
      'list',
      { incidentId: INCIDENT_ID },
    ]);
  });

  test('query hook delegates to search path API', async () => {
    const searchPathApi = {
      list: vi.fn(async () => ({ paths: [] })),
    };
    const { result } = renderQueryHook(() => useSearchPathListQuery({ incidentId: INCIDENT_ID }, searchPathApi));

    await waitFor(() => expect(result.current.isSuccess).toBe(true));
    expect(searchPathApi.list).toHaveBeenCalledWith({ incidentId: INCIDENT_ID });
  });
});

function fakeApiClient<TResponse>(response: TResponse): ApiClient {
  return {
    request: vi.fn(),
    get: vi.fn(async () => response),
    post: vi.fn(),
    patch: vi.fn(async () => response),
    delete: vi.fn(),
  } as unknown as ApiClient;
}

const INCIDENT_ID = 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaa0001';
const OP_ID = '88888888-8888-8888-8888-888888880001';
const ACCOUNT_ID = '11111111-1111-1111-1111-111111110003';

function renderQueryHook<TResult>(callback: () => TResult) {
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: { retry: false },
      mutations: { retry: false },
    },
  });
  const wrapper = ({ children }: { children: ReactNode }) => (
    <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
  );
  return renderHook(callback, { wrapper });
}
