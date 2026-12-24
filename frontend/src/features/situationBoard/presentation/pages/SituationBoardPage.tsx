import { useCallback, useEffect, useRef, useState } from 'react';
import { useSituationBoardCommands } from '../../../../app/board/useSituationBoardCommands';
import { useSituationBoardPageState } from '../../../../app/board/useSituationBoardPageState';
import { AreaEditMapCanvas } from '../../../areaEdit/presentation/components/AreaEditMapCanvas';
import { AreaEditPage } from '../../../areaEdit/presentation/pages/AreaEditPage';
import { HandoverComparisonMap } from '../../../handover/presentation/components/HandoverComparisonMap';
import { HandoverPage } from '../../../handover/presentation/pages/HandoverPage';
import type { CompletedAreaDraft } from '../../../../shared/model/areaDraft';
import type { MarkerNotification } from '../../../../shared/ui';
import type { LoginAccount } from '../../../login/presentation/types/login';
import { OverallSearchAreaRequiredModal } from '../components/OverallSearchAreaRequiredModal';
import { SearchAreaAssignmentDialog } from '../components/assignment/SearchAreaAssignmentDialog';
import { SituationBoardHeader } from '../components/header/SituationBoardHeader';
import { SituationBoardLeftPanel } from '../components/leftPanel/SituationBoardLeftPanel';
import { SituationBoardMap } from '../components/map/SituationBoardMap';
import type { SearchAreaTreeNode } from '../constants/mockSituationBoard';
import type { LeftPanelPage } from '../hooks/useLeftPanelPages';
import pageStyles from './SituationBoardPage.module.css';
import { useBrowserBackToIncidentList } from '../../../../shared/hooks/useBrowserBackToIncidentList';

const HIDDEN_MAP_LAYER_VISIBILITY = {
  vehiclePath: false,
  footPath: false,
  searchArea: false,
  marker: false,
};

function flattenSearchAreaTree(root: SearchAreaTreeNode): SearchAreaTreeNode[] {
  return [root, ...(root.children ?? []).flatMap(flattenSearchAreaTree)];
}

function findSearchAreaById(root: SearchAreaTreeNode, searchAreaId: string | null) {
  if (!searchAreaId) return null;
  return flattenSearchAreaTree(root).find((area) => area.id === searchAreaId) ?? null;
}

function isAssignmentPendingSearchArea(area: SearchAreaTreeNode | null, savedAreaDrafts: CompletedAreaDraft[]) {
  if (!area) return false;

  const hasSavedGeometry = area.geometryState === 'saved' || savedAreaDrafts.some((draft) => draft.areaId === area.id);
  return (
    area.kind !== 'overall' &&
    area.status === 'ACTIVE' &&
    (area.children ?? []).length === 0 &&
    hasSavedGeometry &&
    (area.assignedAccounts ?? []).length === 0
  );
}

type SituationBoardPageProps = {
  incidentId: string;
  currentUserAccount: LoginAccount;
  initialSplitParentAreaId?: string | null;
  initialActiveOpId?: string | null;
  isAreaWorkspaceRoute?: boolean;
  isHandoverWorkspaceRoute?: boolean;
  markerNotificationIndex: number;
  markerNotifications: MarkerNotification[];
  onCloseMarkerNotifications: () => void;
  onMoveMarkerNotification: (nextIndex: number) => void;
  onCloseAreaWorkspaceRoute?: () => void;
  onCloseHandoverWorkspaceRoute?: () => void;
  onOpenAreaWorkspaceRoute?: (splitParentAreaId?: string | null) => void;
  onSaveAssignedAreas: (drafts: CompletedAreaDraft[]) => void;
  onOpenIncidentDetail: () => void;
  onOpenSearchHistory: () => void;
  onOpenLogin?: () => void;
  savedAreaDrafts: CompletedAreaDraft[];
  refreshVersion?: number;
  onOpenIncidentList: () => void;
  onBrowserBackToIncidentList?: () => void;
};

export function SituationBoardPage({
  incidentId,
  currentUserAccount,
  initialSplitParentAreaId = null,
  initialActiveOpId = null,
  isAreaWorkspaceRoute = false,
  isHandoverWorkspaceRoute = false,
  markerNotificationIndex,
  markerNotifications,
  onCloseMarkerNotifications,
  onMoveMarkerNotification,
  onCloseAreaWorkspaceRoute,
  onCloseHandoverWorkspaceRoute,
  onOpenAreaWorkspaceRoute,
  onSaveAssignedAreas,
  onOpenIncidentDetail,
  onOpenSearchHistory,
  onOpenLogin,
  savedAreaDrafts,
  refreshVersion = 0,
  onOpenIncidentList,
  onBrowserBackToIncidentList,
}: SituationBoardPageProps) {
  useBrowserBackToIncidentList(onBrowserBackToIncidentList);
  const areaIncidentListNavigationHandlerRef = useRef<(() => void) | null>(null);
  const [leftPanelPage, setLeftPanelPage] = useState<LeftPanelPage>('area');
  const [areaPanelMode, setAreaPanelMode] = useState<'tree' | 'assignment'>('tree');
  const [areaWorkspaceInitialSplitParentId, setAreaWorkspaceInitialSplitParentId] = useState<string | null>(
    initialSplitParentAreaId,
  );
  const [assignmentDialogSearchAreaId, setAssignmentDialogSearchAreaId] = useState<string | null>(null);
  const [focusedMarkerRequest, setFocusedMarkerRequest] = useState({ markerId: null as string | null, sequence: 0 });
  const [focusedSearchAreaRequest, setFocusedSearchAreaRequest] = useState({
    searchAreaId: null as string | null,
    sequence: 0,
  });
  const handleAreaIncidentListNavigationChange = useCallback((handler: (() => void) | null) => {
    areaIncidentListNavigationHandlerRef.current = handler;
  }, []);
  const handleSelectMarker = useCallback((markerId: string) => {
    setFocusedMarkerRequest((current) => ({ markerId, sequence: current.sequence + 1 }));
  }, []);
  const boardState = useSituationBoardPageState({
    incidentId,
    initialActiveOpId,
    isAreaWorkspaceRoute,
    isHandoverWorkspaceRoute,
    onCloseAreaWorkspaceRoute,
    onCloseHandoverWorkspaceRoute,
    onOpenAreaWorkspaceRoute,
    onSaveAssignedAreas,
    refreshVersion,
    savedAreaDrafts,
  });
  const commands = useSituationBoardCommands(incidentId);
  useEffect(() => {
    if (isAreaWorkspaceRoute) {
      setAreaWorkspaceInitialSplitParentId(initialSplitParentAreaId);
    }
  }, [initialSplitParentAreaId, isAreaWorkspaceRoute]);
  const assignmentDialogSearchArea = findSearchAreaById(boardState.board.searchAreaTree, assignmentDialogSearchAreaId);
  const handleSelectSearchAreaFromPanel = useCallback(
    (searchAreaId: string) => {
      const searchArea = findSearchAreaById(boardState.board.searchAreaTree, searchAreaId);
      if (isAssignmentPendingSearchArea(searchArea, boardState.board.searchAreaDrafts)) {
        boardState.selectSearchArea(searchAreaId);
        setAssignmentDialogSearchAreaId(searchAreaId);
      } else {
        boardState.toggleSelectedSearchArea(searchAreaId);
      }
      setFocusedSearchAreaRequest((current) => ({ searchAreaId, sequence: current.sequence + 1 }));
    },
    [boardState],
  );
  const { isClosedTerminalBoard } = boardState;
  const areaEditMapProps =
    !isClosedTerminalBoard && boardState.isAreaWorkspaceOpen ? boardState.areaEditMapProps : null;
  const handoverMapProps =
    !isClosedTerminalBoard && boardState.isHandoverWorkspaceOpen ? boardState.handoverMapProps : null;
  const activeTab = isClosedTerminalBoard
    ? 'situationBoard'
    : boardState.isHandoverWorkspaceOpen
      ? 'handover'
      : 'situationBoard';
  const isHandoverMapMode = !isClosedTerminalBoard && boardState.isHandoverWorkspaceOpen;
  const shouldHideSituationBoardMapData = isClosedTerminalBoard || isHandoverMapMode;
  const handleOpenIncidentList = useCallback(() => {
    if (boardState.isAreaWorkspaceOpen && areaIncidentListNavigationHandlerRef.current) {
      areaIncidentListNavigationHandlerRef.current();
      return;
    }

    onOpenIncidentList();
  }, [boardState.isAreaWorkspaceOpen, onOpenIncidentList]);
  const handleOpenAreaWorkspace = useCallback(
    (splitParentAreaId: string | null = null) => {
      setAreaWorkspaceInitialSplitParentId(splitParentAreaId);
      boardState.openAreaWorkspace(splitParentAreaId);
    },
    [boardState],
  );
  const resetAreaLeftPanel = useCallback(() => {
    setLeftPanelPage('area');
    setAreaPanelMode('tree');
    setAssignmentDialogSearchAreaId(null);
  }, []);
  const handleSaveAreaDrafts = useCallback(
    (drafts: CompletedAreaDraft[]) => {
      resetAreaLeftPanel();
      boardState.saveAssignedAreas(drafts);
    },
    [boardState, resetAreaLeftPanel],
  );
  const handleCloseAreaWorkspace = useCallback(() => {
    resetAreaLeftPanel();
    setAreaWorkspaceInitialSplitParentId(null);
    boardState.closeAreaWorkspace();
  }, [boardState, resetAreaLeftPanel]);
  const handleOpenSelectedSearchAreaSplit = useCallback(() => {
    handleOpenAreaWorkspace(boardState.selectedSearchAreaId);
  }, [boardState.selectedSearchAreaId, handleOpenAreaWorkspace]);
  const handleOpenSearchAreaAssignment = useCallback(() => {
    const searchArea = findSearchAreaById(boardState.board.searchAreaTree, boardState.selectedSearchAreaId);
    if (!searchArea || !isAssignmentPendingSearchArea(searchArea, boardState.board.searchAreaDrafts)) {
      return;
    }

    setAssignmentDialogSearchAreaId(searchArea.id);
  }, [boardState]);

  if (boardState.isInitialLoading) {
    return (
      <main className={`situation-board-page situation-board-page-loading ${pageStyles.page}`} aria-busy="true">
        <section className="situation-board-loading-screen" role="status" aria-live="polite" aria-label="Loading">
          <span className="situation-board-loading-spinner" aria-hidden="true" />
        </section>
      </main>
    );
  }

  if (boardState.isInitialLoadError) {
    return (
      <main className={`situation-board-page situation-board-page-loading ${pageStyles.page}`} aria-busy="false">
        <section className="situation-board-loading-screen" role="alert" aria-live="assertive">
          <div className="situation-board-load-failure">
            <strong>상황판 서버 연결에 실패했습니다.</strong>
            <span>네트워크 또는 서버 상태를 확인한 뒤 다시 연결하세요.</span>
            <button
              type="button"
              className="situation-board-reconnect-button"
              disabled={boardState.isInitialReconnecting}
              onClick={boardState.retryInitialLoad}
            >
              {boardState.isInitialReconnecting ? '재연결 중' : '재연결'}
            </button>
          </div>
        </section>
      </main>
    );
  }

  return (
    <main className={`situation-board-page ${pageStyles.page}${boardState.isMapExpanded ? ' map-expanded' : ''}`}>
      {boardState.isMapExpanded ? null : (
        <SituationBoardHeader
          activeTab={activeTab}
          currentAccountLabel={currentUserAccount.name}
          incidentContext={boardState.incidentContext}
          markerNotificationIndex={markerNotificationIndex}
          markerNotifications={markerNotifications}
          syncStatus={boardState.syncStatus}
          timestampLabel={boardState.timestampLabel}
          onCloseMarkerNotifications={onCloseMarkerNotifications}
          onMoveMarkerNotification={onMoveMarkerNotification}
          onOpenIncidentDetail={onOpenIncidentDetail}
          onOpenIncidentList={handleOpenIncidentList}
          onOpenSearchHistory={isClosedTerminalBoard ? undefined : onOpenSearchHistory}
          onOpenLogin={onOpenLogin}
          onOpenSituationBoard={
            boardState.isAreaWorkspaceOpen
              ? handleCloseAreaWorkspace
              : boardState.isHandoverWorkspaceOpen
                ? boardState.closeHandoverWorkspace
                : undefined
          }
          onOpenHandover={isClosedTerminalBoard ? undefined : boardState.openHandoverWorkspace}
        />
      )}
      <div className={boardState.shellClassName}>
        {!isClosedTerminalBoard && boardState.isAreaWorkspaceOpen ? (
          <AreaEditPage
            embedded
            sharedMapMode
            incidentId={incidentId}
            initialSplitParentAreaId={areaWorkspaceInitialSplitParentId}
            currentUserAccount={currentUserAccount}
            markerNotificationIndex={markerNotificationIndex}
            markerNotifications={markerNotifications}
            onBackToSituationBoard={handleCloseAreaWorkspace}
            onCloseMarkerNotifications={onCloseMarkerNotifications}
            onHeaderIncidentListNavigationChange={handleAreaIncidentListNavigationChange}
            onMoveMarkerNotification={onMoveMarkerNotification}
            onOpenHandover={boardState.openHandoverWorkspace}
            onOpenIncidentDetail={onOpenIncidentDetail}
            onOpenIncidentList={onOpenIncidentList}
            onOpenSearchHistory={onOpenSearchHistory}
            onSaveAssignedAreas={handleSaveAreaDrafts}
            onSharedMapPropsChange={boardState.setAreaEditMapProps}
          />
        ) : !isClosedTerminalBoard && boardState.isHandoverWorkspaceOpen ? (
          <HandoverPage
            embedded
            isMapExpanded={boardState.isMapExpanded}
            sharedMapMode
            incidentId={incidentId}
            currentUserAccount={currentUserAccount}
            markerNotificationIndex={markerNotificationIndex}
            markerNotifications={markerNotifications}
            onCloseMarkerNotifications={onCloseMarkerNotifications}
            onMoveMarkerNotification={onMoveMarkerNotification}
            onOpenIncidentList={onOpenIncidentList}
            onOpenIncidentDetail={onOpenIncidentDetail}
            onOpenSituationBoard={boardState.closeHandoverWorkspace}
            onOpenSearchHistory={onOpenSearchHistory}
            onOperationalPeriodCreated={boardState.refreshAreaData}
            onSharedMapPropsChange={boardState.setHandoverMapProps}
          />
        ) : boardState.isMapExpanded || isClosedTerminalBoard ? null : (
          <SituationBoardLeftPanel
            board={boardState.board}
            hasActiveOverallSearchArea={boardState.hasActiveOverallSearchArea}
            isCollapsed={boardState.isLeftPanelCollapsed}
            recentMarkers={boardState.filteredRecentMarkers}
            savedAreaDrafts={boardState.board.searchAreaDrafts}
            incidentId={incidentId}
            activeOperationalPeriodId={boardState.activeOperationalPeriodId}
            assignmentCandidates={boardState.assignmentCandidates}
            activePage={leftPanelPage}
            areaMode={areaPanelMode}
            selectedSearchAreaId={boardState.selectedSearchAreaId}
            selectedLayerIds={boardState.selectedLayerIds}
            selectedMarkerTypes={boardState.selectedMarkerTypes}
            selectedSupportRequestTypes={boardState.selectedSupportRequestTypes}
            onAssignSearchArea={commands.assignSearchArea}
            onAssignmentSaved={boardState.refreshAreaData}
            onActivePageChange={setLeftPanelPage}
            onAreaModeChange={setAreaPanelMode}
            onToggleCollapsed={boardState.toggleLeftPanelCollapsed}
            onToggleLayer={boardState.toggleLayer}
            onToggleMarkerType={boardState.toggleMarkerType}
            onOpenAreaWorkspace={() => handleOpenAreaWorkspace(null)}
            onSelectSearchArea={handleSelectSearchAreaFromPanel}
            onSelectMarker={handleSelectMarker}
          />
        )}
        <SituationBoardMap
          activeOperationalPeriodId={shouldHideSituationBoardMapData ? null : boardState.activeOperationalPeriodId}
          incidentId={incidentId}
          isMapExpanded={boardState.isMapExpanded}
          isHandoverWorkspaceOpen={boardState.isHandoverWorkspaceOpen}
          isTerminalBoard={isClosedTerminalBoard}
          legendItems={boardState.board.legendItems}
          layerVisibility={shouldHideSituationBoardMapData ? HIDDEN_MAP_LAYER_VISIBILITY : boardState.layerVisibility}
          selectedLayerIds={boardState.selectedLayerIds}
          selectedMarkerTypes={boardState.selectedMarkerTypes}
          selectedPolicePhoneLegendFilters={boardState.selectedPolicePhoneLegendFilters}
          selectedSearchAreaLegendFilters={boardState.selectedSearchAreaLegendFilters}
          selectedSupportRequestTypes={boardState.selectedSupportRequestTypes}
          movementPaths={shouldHideSituationBoardMapData ? [] : boardState.board.movementPaths}
          pathLoading={boardState.pathLoading}
          pathNotice={boardState.syncStatus?.label}
          recentMarkers={shouldHideSituationBoardMapData ? [] : boardState.mapRecentMarkers}
          operationalPeriods={shouldHideSituationBoardMapData ? [] : boardState.board.operationalPeriods}
          focusedMarkerId={shouldHideSituationBoardMapData ? null : focusedMarkerRequest.markerId}
          focusedMarkerSequence={focusedMarkerRequest.sequence}
          focusedSearchAreaId={shouldHideSituationBoardMapData ? null : focusedSearchAreaRequest.searchAreaId}
          focusedSearchAreaSequence={focusedSearchAreaRequest.sequence}
          visibleMarkerIds={shouldHideSituationBoardMapData ? [] : boardState.visibleMarkerIds}
          savedAreaDrafts={shouldHideSituationBoardMapData ? [] : boardState.board.searchAreaDrafts}
          isAreaEditing={areaEditMapProps !== null}
          handoverRightPanelWidthPx={handoverMapProps?.rightPanelWidthPx}
          renderMapOverlay={(map) => (
            <>
              {areaEditMapProps ? <AreaEditMapCanvas {...areaEditMapProps} externalMap={map} hideCanvas /> : null}
              {handoverMapProps ? <HandoverComparisonMap {...handoverMapProps} externalMap={map} hideCanvas /> : null}
            </>
          )}
          onCorrectMarkerLocation={commands.correctMarkerLocation}
          onCreateMapMemo={commands.createMapMemo}
          onMapMemoCreated={commands.refreshAfterMapMemo}
          searchAreaTree={boardState.board.searchAreaTree}
          onInitialMapStateChange={boardState.setInitialMapState}
          onToggleLayer={boardState.toggleLayer}
          onToggleMarkerType={boardState.toggleMarkerType}
          onTogglePolicePhoneLegendFilter={boardState.togglePolicePhoneLegendFilter}
          onToggleSearchAreaLegendFilter={boardState.toggleSearchAreaLegendFilter}
          onOpenSearchAreaAssign={handleOpenSearchAreaAssignment}
          onOpenSearchAreaSplit={handleOpenSelectedSearchAreaSplit}
          onClearSelectedSearchArea={boardState.clearSelectedSearchArea}
          onSelectSearchArea={isClosedTerminalBoard ? () => {} : boardState.selectSearchArea}
          onToggleMapExpanded={boardState.toggleMapExpanded}
          selectedSearchAreaId={isClosedTerminalBoard ? null : boardState.selectedSearchAreaId}
        />
      </div>
      {assignmentDialogSearchArea ? (
        <SearchAreaAssignmentDialog
          activeOperationalPeriodId={boardState.activeOperationalPeriodId}
          assignmentCandidates={boardState.assignmentCandidates}
          searchArea={assignmentDialogSearchArea}
          onAssignSearchArea={commands.assignSearchArea}
          onClose={() => setAssignmentDialogSearchAreaId(null)}
          onSaved={boardState.refreshAreaData}
        />
      ) : null}
      {/*
        전체 수색구역 미지정 사건도 상황판 진입은 허용한다.
        수색 범위 결정 모달은 수색구역 분할/배정 흐름에서 다시 연결할 수 있도록 컴포넌트만 보존한다.
        {!boardState.isAreaWorkspaceOpen && !isHandoverMapMode && !isClosedTerminalBoard && boardState.isOverallSearchAreaMissing ? (
          <OverallSearchAreaRequiredModal
            onOpenAreaWorkspace={() => handleOpenAreaWorkspace(null)}
            onOpenIncidentList={onOpenIncidentList}
          />
        ) : null}
      */}
    </main>
  );
}
