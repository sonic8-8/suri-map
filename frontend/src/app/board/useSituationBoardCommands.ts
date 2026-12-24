import { useQueryClient } from '@tanstack/react-query';
import { useUpdateMarkerMutation } from '../../features/marker/api/markerCommandApi';
import { handoverApi, handoverQueryKeys } from '../../features/operationalPeriod/api/handoverApi';
import { searchAreaApi } from '../../features/searchArea/api/searchAreaApi';
import type { SearchAreaAssignment } from '../../features/situationBoard/presentation/components/assignment/SearchAreaAssignmentDialog';
import type { MapMemo } from '../../features/situationBoard/presentation/components/map/SearchMapCanvas';
import { createIdempotencyKey } from '../../shared/api/client';
import type { RecentMarker } from '../../shared/model/situationBoardViewModel';
import { refreshSituationBoards } from './refreshSituationBoards';

export function useSituationBoardCommands(incidentId: string) {
  const queryClient = useQueryClient();
  const updateMarkerMutation = useUpdateMarkerMutation();

  return {
    correctMarkerLocation: async (marker: Pick<RecentMarker, 'id' | 'version'>, coordinates: [number, number]) => {
      await updateMarkerMutation.mutateAsync({
        markerId: marker.id,
        request: { version: marker.version ?? 0, location: { type: 'Point', coordinates } },
        idempotencyKey: createIdempotencyKey(`web-reference-marker-correction:${marker.id}`),
      });
      await refreshSituationBoards(queryClient, { incidentId });
    },
    createMapMemo: async ({ content, opId, targetId, targetType }: MapMemo) => {
      await handoverApi.createHandoverMemo(
        {
          incidentId,
          opId,
          memoTargetType: targetType,
          memoTargetId: targetId,
          content,
          clientTs: new Date().toISOString(),
        },
        createIdempotencyKey('handover-memo'),
      );
    },
    refreshAfterMapMemo: async () => {
      await Promise.all([
        refreshSituationBoards(queryClient, { incidentId }),
        queryClient.invalidateQueries({ queryKey: handoverQueryKeys.all }),
      ]);
    },
    assignSearchArea: async ({ assigneeAccountIds, opId, searchAreaId }: SearchAreaAssignment) => {
      await searchAreaApi.assign(
        searchAreaId,
        { incidentId, opId, assigneeAccountIds, clientTs: new Date().toISOString() },
        createIdempotencyKey('search-area-assignment'),
      );
    },
  };
}
