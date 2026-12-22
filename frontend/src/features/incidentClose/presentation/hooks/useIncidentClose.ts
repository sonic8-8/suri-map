import { useState } from 'react';

import { createIdempotencyKey } from '../../../../shared/api/client';
import { useIncidentBoardQuery } from '../../../board/api/incidentBoardApi';
import { useCloseIncidentMutation, type CloseIncidentResponse } from '../../../incident/api/incidentCommandApi';
import { useIncidentDetailQuery } from '../../../incident/api/incidentReadApi';
import { useOperationalPeriodListQuery } from '../../../operationalPeriod/api/operationalPeriodApi';
import { createIncidentCloseViewModel, getCloseErrorMessage } from '../../model/incidentCloseViewModel';

export function useIncidentClose(incidentId: string) {
  const detailQuery = useIncidentDetailQuery(incidentId);
  const operationalPeriodQuery = useOperationalPeriodListQuery(incidentId);
  const boardQuery = useIncidentBoardQuery({
    incidentId,
    includeSlots: ['marker', 'connection_status', 'op_toggle', 'op_history'],
  });
  const closeIncidentMutation = useCloseIncidentMutation();
  const [closeResponse, setCloseResponse] = useState<CloseIncidentResponse | null>(null);
  const [closeErrorMessage, setCloseErrorMessage] = useState('');

  const closeIncident = async () => {
    setCloseErrorMessage('');

    try {
      const response = await closeIncidentMutation.mutateAsync({
        incidentId,
        request: {
          closeReason: 'WEB_FINAL_COMMAND',
          confirmPersonalDataRemoval: true,
        },
        idempotencyKey: createIdempotencyKey('incident-close'),
      });
      setCloseResponse(response);
      return true;
    } catch (error) {
      setCloseErrorMessage(getCloseErrorMessage(error));
      return false;
    }
  };

  return {
    viewModel: createIncidentCloseViewModel({
      incidentId,
      detail: detailQuery.data ?? null,
      closeResponse,
      operationalPeriods: operationalPeriodQuery.data,
      board: boardQuery.data ?? null,
      now: new Date(),
    }),
    isLoading: detailQuery.isLoading,
    isError: detailQuery.isError,
    isClosing: closeIncidentMutation.isPending,
    closeErrorMessage,
    clearCloseError: () => setCloseErrorMessage(''),
    closeIncident,
  };
}
