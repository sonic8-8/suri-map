import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import type { CompletedAreaDraft } from '../../../../shared/model/areaDraft';
import type { SituationBoardResponseDto } from '../../data/getSituationBoard';
import { refreshSituationBoards } from '../../../../app/board/refreshSituationBoards';
import { usePagedIncidentBoardQuery } from '../../../../app/board/usePagedIncidentBoardQuery';
import { useIncidentBoardEvents } from '../../../../app/board/useIncidentBoardEvents';
import { mergeWithPreviousCriticalSlots } from '../../../board/model/incidentBoardMerge';
import { holdBoardOpenTrace, markBoardPathHistoryReceived } from '../../../board/model/boardMeasurement';
import {
  createIncidentScopedFallbackBoard,
  type SearchAreaAssignedAccount,
  type SituationBoardFallbackData,
} from '../constants/mockSituationBoard';
import { toBoardRecentMarkers } from '../../../board/model/markerSlot';
import { createMovementPathMapper, createLegendItems } from '../slots/path/movementPathBoardMapper';
import {
  filterSituationBoardMarkersForMap,
  filterSituationBoardSearchAreaRowsForMap,
} from '../slots/operationalPeriod/opScopedMapRendering';
import { toOperationalPeriods } from '../slots/operationalPeriod/operationalPeriodBoardMapper';
import {
  buildFallbackSearchAreaTree,
  buildSearchAreaTree,
  toAssignmentsByAreaId,
  toSearchAreaDrafts,
  toSearchAreaRows,
} from '../slots/searchArea/searchAreaBoardMapper';
import { isIncidentTerminalClosed, toIncidentTerminal } from '../../../board/model/incidentTerminalSlot';
import type { BoardEventEnvelope } from '../../../board/api/incidentBoardEventStream';
import {
  applyConnectionStatus,
  mergeConnectionStatusTimes,
  nextClockOffsetMs,
  nextConnectionStatusChangeAtMs,
  readConnectionStatusEvent,
  type ConnectionStatusTimes,
} from '../../../board/model/connectionStatusSlot';

type SituationBoardDataState = {
  board: SituationBoardFallbackData;
  isLoading: boolean;
  isInitialLoading: boolean;
  isInitialLoadError: boolean;
  isInitialReconnecting: boolean;
  syncStatus: { label: string; tone: 'syncing' | 'stale' | 'error' } | null;
  apiBoard: SituationBoardResponseDto | null;
  isFallback: boolean;
  isOverallSearchAreaMissing: boolean;
  retryInitialLoad: () => void;
  pathLoading: boolean;
};

export function useSituationBoardData(
  incidentId: string,
  savedAreaDrafts: CompletedAreaDraft[],
  refreshVersion = 0,
  initialActiveOpId: string | null = null,
): SituationBoardDataState {
  const queryClient = useQueryClient();
  const prevRefreshVersionRef = useRef(refreshVersion);

  const fallbackBoard = useMemo(() => createIncidentScopedFallbackBoard(incidentId), [incidentId]);
  const mapMovementPaths = useMemo(() => createMovementPathMapper(), []);

  const boardQuery = usePagedIncidentBoardQuery({ incidentId }, undefined, { initialActiveOpId });
  const rawApiBoard = (boardQuery.data as unknown as SituationBoardResponseDto) ?? null;
  const currentApiBoard = useMemo<SituationBoardResponseDto | null>(() => {
    return rawApiBoard && rawApiBoard.incidentId === incidentId ? rawApiBoard : null;
  }, [incidentId, rawApiBoard]);
  const stableApiBoardRef = useRef<SituationBoardResponseDto | null>(null);
  const { apiBoard, hasBackfilledCriticalSlots } = useMemo(() => {
    const merged = boardQuery.isLocationRestricted
      ? currentApiBoard
      : mergeWithPreviousCriticalSlots(currentApiBoard, stableApiBoardRef.current, ['path']);
    if (merged) {
      stableApiBoardRef.current = merged;
    }
    return {
      apiBoard: merged,
      hasBackfilledCriticalSlots: Boolean(currentApiBoard && merged && merged !== currentApiBoard),
    };
  }, [currentApiBoard, boardQuery.isLocationRestricted]);
  const hasApiBoard = apiBoard !== null;
  const syncStatus =
    boardQuery.pathSyncStatus ??
    createBoardSyncStatus({
      hasApiBoard,
      hasBackfilledCriticalSlots,
      isError: boardQuery.isError,
      isFetching: boardQuery.isFetching,
      lastSuccessAt: boardQuery.dataUpdatedAt,
    });
  const shouldSubscribeEvents = !boardQuery.isLocationRestricted && shouldSubscribeIncidentBoardEvents(apiBoard);

  // 외부 refreshVersion 변경 시 board 재조회 (구역 저장 등)
  useEffect(() => {
    if (prevRefreshVersionRef.current === refreshVersion) return;
    prevRefreshVersionRef.current = refreshVersion;
    void refreshSituationBoards(queryClient);
  }, [refreshVersion, queryClient]);

  // 통신 상태는 SSE로 받은 시각과 서버 시각으로 화면에서 계산한다. 사건이 바뀌면 이전 사건의 값을 쓰지 않는다.
  const [connectionStore, setConnectionStore] = useState(() => emptyConnectionState(incidentId));
  const connectionState =
    connectionStore.incidentId === incidentId ? connectionStore : emptyConnectionState(incidentId);
  const [statusClockTick, setStatusClockTick] = useState(0);
  const responseServerTs = currentApiBoard?.serverTs ?? null;
  const responseReceivedAt = boardQuery.dataUpdatedAt;
  useEffect(() => {
    setConnectionStore((previous) => {
      const base = previous.incidentId === incidentId ? previous : emptyConnectionState(incidentId);
      const clockOffsetMs = nextClockOffsetMs(base.clockOffsetMs, responseServerTs, responseReceivedAt);
      return clockOffsetMs === base.clockOffsetMs ? base : { ...base, clockOffsetMs };
    });
  }, [incidentId, responseServerTs, responseReceivedAt]);
  const handleConnectionStatusEvent = useCallback(
    (event: BoardEventEnvelope) => {
      const update = readConnectionStatusEvent(event);
      if (!update) return;
      const receivedAtMs = Date.now();
      setConnectionStore((previous) => {
        const base = previous.incidentId === incidentId ? previous : emptyConnectionState(incidentId);
        return {
          incidentId,
          times: mergeConnectionStatusTimes(base.times, update.accounts),
          clockOffsetMs: nextClockOffsetMs(base.clockOffsetMs, update.serverTime, receivedAtMs),
        };
      });
    },
    [incidentId],
  );

  useIncidentBoardEvents(incidentId, hasApiBoard && shouldSubscribeEvents, handleConnectionStatusEvent);

  // 기준 시각이 지날 때마다 statusClockTick이 늘어난다. 그때 현재 서버 시각으로 상태가 다시 계산된다.
  const displayedApiBoard = useMemo(() => {
    if (!apiBoard) return null;
    return applyConnectionStatus(apiBoard, connectionState.times, serverNowMs(connectionState.clockOffsetMs));
  }, [apiBoard, connectionState, statusClockTick]);

  // 새 이벤트 없이도 지연, 끊김으로 바뀌도록 다음 기준 시각에 상태를 다시 계산한다.
  useEffect(() => {
    if (!displayedApiBoard) return;
    const nowMs = serverNowMs(connectionState.clockOffsetMs);
    const nextChangeAtMs = nextConnectionStatusChangeAtMs(displayedApiBoard, nowMs);
    if (nextChangeAtMs === null) return;
    const timerId = window.setTimeout(() => setStatusClockTick((tick) => tick + 1), nextChangeAtMs - nowMs);
    return () => window.clearTimeout(timerId);
  }, [displayedApiBoard, connectionState.clockOffsetMs, statusClockTick]);

  // 아래 조회 상태 알림보다 먼저 선언해, 다른 사건의 추적을 지운 뒤에 알린다.
  useEffect(() => holdBoardOpenTrace(incidentId), [incidentId]);

  // 상위 화면의 effect라 같은 render에서 지도 경로 source를 갱신한 뒤에 실행된다.
  // 확인 함수가 render마다 바뀌어, idle에서 버린 뒤 React 값이 그대로여도 다음 render에서 다시 기다린다.
  useEffect(() => {
    markBoardPathHistoryReceived(boardQuery.pathHistoryReceived, boardQuery.isPathHistoryStillReceived);
  }, [boardQuery.pathHistoryReceived, boardQuery.isPathHistoryStillReceived]);

  useEffect(() => {
    stableApiBoardRef.current = null;
  }, [incidentId]);

  const board = useMemo<SituationBoardFallbackData>(() => {
    const apiBoard = displayedApiBoard;
    const apiSearchAreaRows = apiBoard ? toSearchAreaRows(apiBoard) : [];
    const apiOperationalPeriods = apiBoard ? toOperationalPeriods(apiBoard, fallbackBoard.operationalPeriods) : [];
    const activeOperationalPeriodId =
      apiBoard?.activeOpId ??
      apiOperationalPeriods.find((operationalPeriod) => operationalPeriod.state === 'current')?.id ??
      fallbackBoard.operationalPeriods.find((operationalPeriod) => operationalPeriod.state === 'current')?.id ??
      null;
    const mapSearchAreaRows =
      apiBoard !== null
        ? filterSituationBoardSearchAreaRowsForMap(apiSearchAreaRows, activeOperationalPeriodId)
        : apiSearchAreaRows;
    const apiSearchAreaDrafts = toSearchAreaDrafts(mapSearchAreaRows);
    const apiAssignmentsByAreaId = apiBoard
      ? toAssignmentsByAreaId(apiBoard)
      : new Map<string, SearchAreaAssignedAccount[]>();
    const apiRecentMarkers = apiBoard ? toBoardRecentMarkers(apiBoard) : [];
    const searchAreaDrafts =
      apiBoard !== null
        ? apiSearchAreaDrafts
        : savedAreaDrafts.length > 0
          ? savedAreaDrafts
          : fallbackBoard.searchAreaDrafts;

    const searchAreaTree =
      mapSearchAreaRows.length > 0
        ? buildSearchAreaTree(fallbackBoard.searchAreaTree, mapSearchAreaRows, searchAreaDrafts)
        : buildFallbackSearchAreaTree(fallbackBoard.searchAreaTree, searchAreaDrafts, apiAssignmentsByAreaId);
    const movementPaths = apiBoard
      ? mapMovementPaths(apiBoard, activeOperationalPeriodId, searchAreaTree, searchAreaDrafts)
      : [];
    const recentMarkers =
      apiBoard !== null
        ? filterSituationBoardMarkersForMap(apiRecentMarkers, apiBoard, activeOperationalPeriodId)
        : apiRecentMarkers;

    return {
      ...fallbackBoard,
      operationalPeriods: apiOperationalPeriods.length > 0 ? apiOperationalPeriods : fallbackBoard.operationalPeriods,
      searchAreaTree,
      searchAreaDrafts,
      movementPaths,
      recentMarkers,
      legendItems: createLegendItems(fallbackBoard.legendItems),
    };
  }, [displayedApiBoard, fallbackBoard, savedAreaDrafts, mapMovementPaths]);

  return {
    board,
    pathLoading: boardQuery.pathLoading,
    isLoading: boardQuery.isLoading,
    isInitialLoading: boardQuery.isLoading && apiBoard === null && !boardQuery.isError,
    isInitialLoadError: boardQuery.isError && apiBoard === null,
    isInitialReconnecting: boardQuery.isFetching && apiBoard === null,
    syncStatus,
    apiBoard: displayedApiBoard,
    isFallback: apiBoard === null,
    isOverallSearchAreaMissing: apiBoard !== null && board.searchAreaDrafts.length === 0,
    retryInitialLoad: () => {
      void boardQuery.refetch({ cancelRefetch: false });
    },
  };
}

type ConnectionState = {
  readonly incidentId: string;
  readonly times: ReadonlyMap<string, ConnectionStatusTimes>;
  // 서버 시각에서 브라우저 시각을 뺀 값이다. 아직 서버 시각을 받지 못했으면 null이다.
  readonly clockOffsetMs: number | null;
};

function emptyConnectionState(incidentId: string): ConnectionState {
  return { incidentId, times: new Map(), clockOffsetMs: null };
}

function serverNowMs(clockOffsetMs: number | null) {
  return Date.now() + (clockOffsetMs ?? 0);
}

function createBoardSyncStatus({
  hasApiBoard,
  hasBackfilledCriticalSlots,
  isError,
  isFetching,
  lastSuccessAt,
}: {
  hasApiBoard: boolean;
  hasBackfilledCriticalSlots: boolean;
  isError: boolean;
  isFetching: boolean;
  lastSuccessAt: number;
}): SituationBoardDataState['syncStatus'] {
  if (!hasApiBoard) {
    return null;
  }

  if (isError) {
    return {
      label: `동기화 실패 · 최신 상태 미확인 · 마지막 조회 성공 ${new Date(lastSuccessAt).toLocaleTimeString('ko-KR')}`,
      tone: 'error',
    };
  }

  if (hasBackfilledCriticalSlots) {
    return { label: '일부 슬롯 지연 · 이전 데이터 보존', tone: 'stale' };
  }

  if (isFetching) {
    return { label: '동기화 중', tone: 'syncing' };
  }

  return null;
}

export function shouldSubscribeIncidentBoardEvents(board: SituationBoardResponseDto | null) {
  if (!board) {
    return false;
  }
  return !isIncidentTerminalClosed(toIncidentTerminal(board));
}
