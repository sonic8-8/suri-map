import { useMemo, useState } from 'react';
import type { AreaEditMapCanvasProps } from '../../features/areaEdit/presentation/components/AreaEditMapCanvas';
import { isIncidentTerminalClosed, toIncidentTerminal } from '../../features/board/model/incidentTerminalSlot';
import type { HandoverComparisonMapSharedProps } from '../../features/handover/presentation/components/HandoverComparisonMap';
import { useIncidentDetailQuery } from '../../features/incident/api/incidentReadApi';
import { useBoardLayerFilters } from '../../features/situationBoard/presentation/hooks/useBoardLayerFilters';
import { useBoardWorkspaceMode } from '../../features/situationBoard/presentation/hooks/useBoardWorkspaceMode';
import { useSituationBoardShell } from '../../features/situationBoard/presentation/hooks/useSituationBoardShell';
import type { CompletedAreaDraft } from '../../shared/model/areaDraft';
import { createSharedIncidentContext } from '../../shared/ui';
import { useSituationBoardData } from './useSituationBoardData';

type UseSituationBoardPageStateParams = {
  incidentId: string;
  initialActiveOpId?: string | null;
  isAreaWorkspaceRoute?: boolean;
  isHandoverWorkspaceRoute?: boolean;
  onCloseAreaWorkspaceRoute?: () => void;
  onCloseHandoverWorkspaceRoute?: () => void;
  onOpenAreaWorkspaceRoute?: (splitParentAreaId?: string | null) => void;
  onSaveAssignedAreas: (drafts: CompletedAreaDraft[]) => void;
  refreshVersion: number;
  savedAreaDrafts: CompletedAreaDraft[];
};

export function useSituationBoardPageState({
  incidentId,
  initialActiveOpId = null,
  isAreaWorkspaceRoute,
  isHandoverWorkspaceRoute,
  onCloseAreaWorkspaceRoute,
  onCloseHandoverWorkspaceRoute,
  onOpenAreaWorkspaceRoute,
  onSaveAssignedAreas,
  refreshVersion,
  savedAreaDrafts,
}: UseSituationBoardPageStateParams) {
  const { isLeftPanelCollapsed, shellClassName, toggleLeftPanelCollapsed } = useSituationBoardShell();
  const [areaRefreshVersion, setAreaRefreshVersion] = useState(0);
  const {
    apiBoard,
    board,
    isInitialLoadError,
    isInitialLoading,
    isInitialReconnecting,
    isOverallSearchAreaMissing,
    retryInitialLoad,
    syncStatus,
    pathLoading,
  } = useSituationBoardData(incidentId, savedAreaDrafts, refreshVersion + areaRefreshVersion, initialActiveOpId);
  const incidentDetail = useIncidentDetailQuery(incidentId).data ?? null;
  const workspaceMode = useBoardWorkspaceMode<AreaEditMapCanvasProps, HandoverComparisonMapSharedProps>({
    isAreaWorkspaceRoute,
    isHandoverWorkspaceRoute,
    onCloseAreaWorkspaceRoute,
    onCloseHandoverWorkspaceRoute,
    onOpenAreaWorkspaceRoute,
  });
  const layerFilters = useBoardLayerFilters({
    incidentId,
    layerOptions: board.layerOptions,
    recentMarkers: board.recentMarkers,
  });
  const activeOperationalPeriod = useMemo(
    () => board.operationalPeriods.find((operationalPeriod) => operationalPeriod.state === 'current') ?? null,
    [board.operationalPeriods],
  );
  const incidentContext = createSharedIncidentContext({
    ...incidentDetail,
    activeOperationalPeriodLabel: activeOperationalPeriod?.label,
  });

  const saveAssignedAreas = (drafts: CompletedAreaDraft[]) => {
    onSaveAssignedAreas(drafts);
    setAreaRefreshVersion((currentVersion) => currentVersion + 1);
  };

  const refreshAreaData = () => {
    setAreaRefreshVersion((currentVersion) => currentVersion + 1);
  };

  return {
    activeOperationalPeriodId: activeOperationalPeriod?.id ?? null,
    pathLoading,
    assignmentCandidates: incidentDetail && 'assignments' in incidentDetail ? incidentDetail.assignments : [],
    areaEditMapProps: workspaceMode.areaEditMapProps,
    board,
    closeAreaWorkspace: workspaceMode.closeAreaWorkspace,
    closeHandoverWorkspace: workspaceMode.closeHandoverWorkspace,
    clearSelectedSearchArea: workspaceMode.clearSelectedSearchArea,
    filteredRecentMarkers: layerFilters.filteredRecentMarkers,
    hasActiveOverallSearchArea: workspaceMode.hasActiveOverallSearchArea,
    incidentContext,
    isAreaWorkspaceOpen: workspaceMode.isAreaWorkspaceOpen,
    isClosedTerminalBoard: apiBoard ? isIncidentTerminalClosed(toIncidentTerminal(apiBoard)) : false,
    isHandoverWorkspaceOpen: workspaceMode.isHandoverWorkspaceOpen,
    isInitialLoadError,
    isInitialLoading,
    isInitialReconnecting,
    isLeftPanelCollapsed,
    isMapExpanded: workspaceMode.isMapExpanded,
    isOverallSearchAreaMissing,
    layerVisibility: layerFilters.layerVisibility,
    handoverMapProps: workspaceMode.handoverMapProps,
    mapRecentMarkers: layerFilters.mapRecentMarkers,
    openAreaWorkspace: workspaceMode.openAreaWorkspace,
    openHandoverWorkspace: workspaceMode.openHandoverWorkspace,
    retryInitialLoad,
    refreshAreaData,
    saveAssignedAreas,
    selectedLayerIds: layerFilters.selectedLayerIds,
    selectedMarkerTypes: layerFilters.selectedMarkerTypes,
    selectedPolicePhoneLegendFilters: layerFilters.selectedPolicePhoneLegendFilters,
    selectedSearchAreaLegendFilters: layerFilters.selectedSearchAreaLegendFilters,
    selectedSearchAreaId: workspaceMode.selectedSearchAreaId,
    selectSearchArea: workspaceMode.selectSearchArea,
    selectedSupportRequestTypes: layerFilters.selectedSupportRequestTypes,
    setAreaEditMapProps: workspaceMode.setAreaEditMapProps,
    setHandoverMapProps: workspaceMode.setHandoverMapProps,
    setInitialMapState: workspaceMode.setInitialMapState,
    shellClassName,
    syncStatus,
    timestampLabel: apiBoard?.serverTs ? formatKstDateTime(new Date(apiBoard.serverTs)) : '동기화 전',
    toggleLayer: layerFilters.toggleLayer,
    toggleLeftPanelCollapsed,
    toggleMapExpanded: workspaceMode.toggleMapExpanded,
    toggleMarkerType: layerFilters.toggleMarkerType,
    togglePolicePhoneLegendFilter: layerFilters.togglePolicePhoneLegendFilter,
    toggleSearchAreaLegendFilter: layerFilters.toggleSearchAreaLegendFilter,
    toggleSelectedSearchArea: workspaceMode.toggleSelectedSearchArea,
    visibleMarkerIds: layerFilters.visibleMarkerIds,
  };
}

function formatKstDateTime(date: Date) {
  if (Number.isNaN(date.getTime())) {
    return '-';
  }

  const parts = new Intl.DateTimeFormat('en-CA', {
    timeZone: 'Asia/Seoul',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
  })
    .formatToParts(date)
    .reduce<Record<string, string>>((dateParts, part) => {
      dateParts[part.type] = part.value;
      return dateParts;
    }, {});

  return `${parts.year}-${parts.month}-${parts.day} ${parts.hour}:${parts.minute}`;
}
