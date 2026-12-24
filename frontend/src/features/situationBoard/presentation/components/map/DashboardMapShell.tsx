import { useCallback, useEffect, useMemo, useRef, type ComponentProps, type CSSProperties } from 'react';
import type maplibregl from 'maplibre-gl';
import type { LngLatBoundsLike } from 'maplibre-gl';
import { MapControls } from '../../../../../shared/ui';
import type { CompletedAreaDraft } from '../../../../../shared/model/areaDraft';
import type {
  LegendItem,
  LayerFilterId,
  MarkerTypeId,
  MovementPath,
  OperationalPeriod,
  AccountLegendFilterId,
  RecentMarker,
  SearchAreaLegendFilterId,
  SearchAreaTreeNode,
  SupportRequestTypeId,
} from '../../constants/mockSituationBoard';
import { MapLegend } from '../../../../../shared/ui';
import { SearchMapCanvas, type InitialMapState, type LayerVisibility } from './SearchMapCanvas';
import styles from './DashboardMapShell.module.css';

const INCIDENT_FIT_PADDING = 44;
const INCIDENT_FIT_MAX_ZOOM = 15;

type LegendAvailabilityByClassName = Partial<Record<string, boolean>>;

// 구역 분할과 인수인계 화면을 지도에 겹치거나 현장 기록을 저장할 때 쓰는 값이다. page에서 받아 SearchMapCanvas까지 그대로 넘긴다.
export type SearchMapPageProps = Pick<
  ComponentProps<typeof SearchMapCanvas>,
  'isAreaEditing' | 'renderMapOverlay' | 'onCorrectMarkerLocation' | 'onCreateMapMemo' | 'onMapMemoCreated'
>;

type DashboardMapShellProps = SearchMapPageProps & {
  activeOperationalPeriodId: string | null;
  incidentId: string;
  isMapExpanded: boolean;
  isHandoverWorkspaceOpen?: boolean;
  isTerminalBoard?: boolean;
  legendItems: LegendItem[];
  layerVisibility: LayerVisibility;
  selectedLayerIds: LayerFilterId[];
  selectedMarkerTypes: MarkerTypeId[];
  selectedPolicePhoneLegendFilters: AccountLegendFilterId[];
  selectedSearchAreaLegendFilters: SearchAreaLegendFilterId[];
  selectedSupportRequestTypes: SupportRequestTypeId[];
  movementPaths: MovementPath[];
  pathLoading?: boolean;
  recentMarkers: RecentMarker[];
  operationalPeriods: OperationalPeriod[];
  focusedMarkerId: string | null;
  focusedMarkerSequence: number;
  focusedSearchAreaId: string | null;
  focusedSearchAreaSequence: number;
  visibleMarkerIds: string[];
  savedAreaDrafts: CompletedAreaDraft[];
  onInitialMapStateChange: (state: InitialMapState | null) => void;
  onToggleLayer: (layerId: LayerFilterId) => void;
  onToggleMarkerType: (markerType: MarkerTypeId, supportRequestType?: SupportRequestTypeId) => void;
  onTogglePolicePhoneLegendFilter: (filterId: AccountLegendFilterId) => void;
  onToggleSearchAreaLegendFilter: (filterId: SearchAreaLegendFilterId) => void;
  handoverRightPanelWidthPx?: number | null;
  searchAreaTree: SearchAreaTreeNode;
  onToggleMapExpanded: () => void;
  selectedSearchAreaId: string | null;
  onSelectSearchArea: (searchAreaId: string) => void;
  onOpenSearchAreaAssign: () => void;
  onOpenSearchAreaSplit: () => void;
  onClearSelectedSearchArea: () => void;
};

export function DashboardMapShell({
  activeOperationalPeriodId,
  incidentId,
  isMapExpanded,
  isTerminalBoard = false,
  legendItems,
  layerVisibility,
  selectedLayerIds,
  selectedMarkerTypes,
  selectedPolicePhoneLegendFilters,
  selectedSearchAreaLegendFilters,
  selectedSupportRequestTypes,
  movementPaths,
  pathLoading = false,
  recentMarkers,
  operationalPeriods,
  focusedMarkerId,
  focusedMarkerSequence,
  focusedSearchAreaId,
  focusedSearchAreaSequence,
  visibleMarkerIds,
  savedAreaDrafts,
  onInitialMapStateChange,
  onToggleLayer,
  onToggleMarkerType,
  onTogglePolicePhoneLegendFilter,
  onToggleSearchAreaLegendFilter,
  isAreaEditing,
  renderMapOverlay,
  handoverRightPanelWidthPx,
  onCorrectMarkerLocation,
  onCreateMapMemo,
  onMapMemoCreated,
  searchAreaTree,
  onSelectSearchArea,
  onOpenSearchAreaAssign,
  onOpenSearchAreaSplit,
  onClearSelectedSearchArea,
  onToggleMapExpanded,
  selectedSearchAreaId,
  isHandoverWorkspaceOpen = false,
}: DashboardMapShellProps) {
  const mapRef = useRef<maplibregl.Map | null>(null);
  const initialBoundsRef = useRef<LngLatBoundsLike | null>(null);
  const legendAvailabilityByClassName = useMemo(
    () =>
      createLegendAvailabilityByClassName({
        activeOperationalPeriodId,
        movementPaths,
        recentMarkers,
        savedAreaDrafts,
      }),
    [activeOperationalPeriodId, movementPaths, recentMarkers, savedAreaDrafts],
  );

  const handleMapReady = useCallback((map: maplibregl.Map | null) => {
    mapRef.current = map;
  }, []);

  const handleInitialBoundsReady = useCallback((bounds: LngLatBoundsLike | null) => {
    initialBoundsRef.current = bounds;
  }, []);

  const handleZoomIn = useCallback(() => {
    mapRef.current?.zoomIn();
  }, []);

  const handleZoomOut = useCallback(() => {
    mapRef.current?.zoomOut();
  }, []);

  const handleFitIncidentSearchArea = useCallback(() => {
    const map = mapRef.current;
    const bounds = initialBoundsRef.current;
    if (!map || !bounds) {
      return;
    }

    map.fitBounds(bounds, {
      padding: INCIDENT_FIT_PADDING,
      duration: 420,
      maxZoom: INCIDENT_FIT_MAX_ZOOM,
    });
  }, []);

  useEffect(() => {
    const map = mapRef.current;
    if (!map) {
      return;
    }

    map.resize();
    const resizeTimer = window.setTimeout(() => {
      map.resize();
    }, 220);

    return () => {
      window.clearTimeout(resizeTimer);
    };
  }, [isMapExpanded]);

  const canvasShellClassName = `${styles.canvasShell}${isHandoverWorkspaceOpen ? ` ${styles.handoverCanvasShell}` : ''}`;
  const canvasShellStyle = useMemo<CSSProperties | undefined>(() => {
    if (!isHandoverWorkspaceOpen || handoverRightPanelWidthPx == null) {
      return undefined;
    }

    return {
      '--handover-right-panel-width': `${handoverRightPanelWidthPx}px`,
    } as CSSProperties;
  }, [handoverRightPanelWidthPx, isHandoverWorkspaceOpen]);

  return (
    <div className={styles.layout}>
      <div className={canvasShellClassName} style={canvasShellStyle}>
        <MapControls
          canFitIncidentSearchArea={!isTerminalBoard}
          isMapExpanded={isMapExpanded}
          onFitIncidentSearchArea={handleFitIncidentSearchArea}
          onToggleMapExpanded={onToggleMapExpanded}
          onZoomIn={handleZoomIn}
          onZoomOut={handleZoomOut}
        />
        <SearchMapCanvas
          activeOperationalPeriodId={activeOperationalPeriodId}
          incidentId={incidentId}
          layerVisibility={layerVisibility}
          movementPaths={movementPaths}
          pathLoading={pathLoading}
          recentMarkers={recentMarkers}
          operationalPeriods={operationalPeriods}
          focusedMarkerId={focusedMarkerId}
          focusedMarkerSequence={focusedMarkerSequence}
          focusedSearchAreaId={focusedSearchAreaId}
          focusedSearchAreaSequence={focusedSearchAreaSequence}
          visibleMarkerIds={visibleMarkerIds}
          savedAreaDrafts={savedAreaDrafts}
          selectedPolicePhoneLegendFilters={selectedPolicePhoneLegendFilters}
          selectedSearchAreaLegendFilters={selectedSearchAreaLegendFilters}
          onInitialBoundsReady={handleInitialBoundsReady}
          onInitialMapStateReady={onInitialMapStateChange}
          onMapReady={handleMapReady}
          isAreaEditing={isAreaEditing}
          renderMapOverlay={renderMapOverlay}
          onCorrectMarkerLocation={onCorrectMarkerLocation}
          onCreateMapMemo={onCreateMapMemo}
          onMapMemoCreated={onMapMemoCreated}
          searchAreaTree={searchAreaTree}
          selectedSearchAreaId={selectedSearchAreaId}
          onClearSelectedSearchArea={onClearSelectedSearchArea}
          onOpenSearchAreaAssign={onOpenSearchAreaAssign}
          onOpenSearchAreaSplit={onOpenSearchAreaSplit}
          onSelectSearchArea={onSelectSearchArea}
        />
        {isTerminalBoard ? null : (
          <MapLegend
            legendItems={legendItems}
            legendAvailabilityByClassName={legendAvailabilityByClassName}
            selectedLayerIds={selectedLayerIds}
            selectedMarkerTypes={selectedMarkerTypes}
            selectedPolicePhoneLegendFilters={selectedPolicePhoneLegendFilters}
            selectedSearchAreaLegendFilters={selectedSearchAreaLegendFilters}
            selectedSupportRequestTypes={selectedSupportRequestTypes}
            onToggleLayer={onToggleLayer}
            onToggleMarkerType={onToggleMarkerType}
            onTogglePolicePhoneLegendFilter={onTogglePolicePhoneLegendFilter}
            onToggleSearchAreaLegendFilter={onToggleSearchAreaLegendFilter}
          />
        )}
      </div>
    </div>
  );
}

function createLegendAvailabilityByClassName({
  activeOperationalPeriodId,
  movementPaths,
  recentMarkers,
  savedAreaDrafts,
}: {
  activeOperationalPeriodId: string | null;
  movementPaths: MovementPath[];
  recentMarkers: RecentMarker[];
  savedAreaDrafts: CompletedAreaDraft[];
}): LegendAvailabilityByClassName {
  return {
    'legend-swatch area-overall': savedAreaDrafts.some((draft) => draft.kind === 'overall'),
    'legend-swatch area-unit': savedAreaDrafts.some((draft) => draft.kind === 'unit'),
    'legend-swatch area-team': savedAreaDrafts.some((draft) => draft.kind === 'team'),
    'legend-swatch route-vehicle': movementPaths.some((path) => path.movementType === 'VEHICLE'),
    'legend-swatch route-walk': movementPaths.some((path) => path.movementType === 'FOOT'),
    'legend-swatch device-active': movementPaths.some(
      (path) => path.accountId && path.opId === activeOperationalPeriodId,
    ),
    'legend-swatch device-normal': movementPaths.some((path) => path.freshnessStatus === 'ONLINE'),
    'legend-swatch device-stale': movementPaths.some((path) => path.freshnessStatus === 'STALE'),
    'legend-swatch device-lost': movementPaths.some((path) => path.freshnessStatus === 'LOST'),
    'legend-swatch marker-clue': recentMarkers.some((marker) => marker.markerType === 'CLUE'),
    'legend-swatch marker-found': recentMarkers.some((marker) => marker.markerType === 'PERSON_FOUND'),
    'legend-swatch marker-field': recentMarkers.some((marker) => marker.markerType === 'FIELD_CONDITION'),
    'legend-swatch marker-drone': recentMarkers.some(
      (marker) => marker.markerType === 'SUPPORT_REQUEST' && marker.supportRequestType === 'DRONE',
    ),
    'legend-swatch marker-dog': recentMarkers.some(
      (marker) => marker.markerType === 'SUPPORT_REQUEST' && marker.supportRequestType === 'POLICE_DOG',
    ),
    'legend-swatch marker-support': recentMarkers.some(
      (marker) => marker.markerType === 'SUPPORT_REQUEST' && marker.supportRequestType === 'OTHER',
    ),
    'legend-swatch marker-note': recentMarkers.some((marker) => marker.markerType === 'NOTE'),
  };
}
