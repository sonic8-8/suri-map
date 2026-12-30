import type { MapLegendItem } from '../../../../../shared/ui';
import type {
  AccountLegendFilterId,
  LayerFilterId,
  LegendItem,
  MarkerTypeId,
  SearchAreaLegendFilterId,
  SupportRequestTypeId,
} from '../../constants/mockSituationBoard';

export type LegendAvailabilityByClassName = Partial<Record<string, boolean>>;

export type BoardLegendFilters = {
  selectedLayerIds: LayerFilterId[];
  selectedMarkerTypes: MarkerTypeId[];
  selectedPolicePhoneLegendFilters: AccountLegendFilterId[];
  selectedSearchAreaLegendFilters: SearchAreaLegendFilterId[];
  selectedSupportRequestTypes: SupportRequestTypeId[];
  onToggleLayer: (layerId: LayerFilterId) => void;
  onToggleMarkerType: (markerType: MarkerTypeId, supportRequestType?: SupportRequestTypeId) => void;
  onTogglePolicePhoneLegendFilter: (filterId: AccountLegendFilterId) => void;
  onToggleSearchAreaLegendFilter: (filterId: SearchAreaLegendFilterId) => void;
};

type LegendFilterTarget =
  | { type: 'layer'; layerId: LayerFilterId }
  | { type: 'marker'; markerType: MarkerTypeId; supportRequestType?: SupportRequestTypeId }
  | { type: 'searchArea'; filterId: SearchAreaLegendFilterId }
  | { type: 'policePhone'; filterId: AccountLegendFilterId };

const legendFilterTargets: Record<string, LegendFilterTarget> = {
  'legend-swatch area-overall': { type: 'searchArea', filterId: 'overall_area' },
  'legend-swatch area-unit': { type: 'searchArea', filterId: 'unit_area' },
  'legend-swatch area-team': { type: 'searchArea', filterId: 'team_area' },
  'legend-swatch route-vehicle': { type: 'layer', layerId: 'vehicle_path' },
  'legend-swatch route-walk': { type: 'layer', layerId: 'foot_path' },
  'legend-swatch device-active': { type: 'policePhone', filterId: 'active_account' },
  'legend-swatch marker-clue': { type: 'marker', markerType: 'CLUE' },
  'legend-swatch marker-found': { type: 'marker', markerType: 'PERSON_FOUND' },
  'legend-swatch marker-field': { type: 'marker', markerType: 'FIELD_CONDITION' },
  'legend-swatch marker-drone': { type: 'marker', markerType: 'SUPPORT_REQUEST', supportRequestType: 'DRONE' },
  'legend-swatch marker-dog': { type: 'marker', markerType: 'SUPPORT_REQUEST', supportRequestType: 'POLICE_DOG' },
  'legend-swatch marker-support': { type: 'marker', markerType: 'SUPPORT_REQUEST', supportRequestType: 'OTHER' },
  'legend-swatch marker-note': { type: 'marker', markerType: 'NOTE' },
};

export function createBoardLegendItems(
  legendItems: LegendItem[],
  availabilityByClassName: LegendAvailabilityByClassName,
  filters: BoardLegendFilters,
): MapLegendItem[] {
  return legendItems.map((item) => {
    const isAvailable = availabilityByClassName[item.className] ?? true;
    const target = legendFilterTargets[item.className];
    if (!target) return { ...item, isAvailable };

    return {
      ...item,
      isAvailable,
      isSelected: isAvailable && isLegendTargetSelected(target, filters),
      onToggle: () => toggleLegendTarget(target, filters),
    };
  });
}

function isLegendTargetSelected(target: LegendFilterTarget, filters: BoardLegendFilters) {
  switch (target.type) {
    case 'layer':
      return filters.selectedLayerIds.includes(target.layerId);
    case 'searchArea':
      return filters.selectedSearchAreaLegendFilters.includes(target.filterId);
    case 'policePhone':
      return filters.selectedPolicePhoneLegendFilters.includes(target.filterId);
    case 'marker':
      return target.supportRequestType
        ? filters.selectedSupportRequestTypes.includes(target.supportRequestType)
        : filters.selectedMarkerTypes.includes(target.markerType);
  }
}

function toggleLegendTarget(target: LegendFilterTarget, filters: BoardLegendFilters) {
  switch (target.type) {
    case 'layer':
      return filters.onToggleLayer(target.layerId);
    case 'searchArea':
      return filters.onToggleSearchAreaLegendFilter(target.filterId);
    case 'policePhone':
      return filters.onTogglePolicePhoneLegendFilter(target.filterId);
    case 'marker':
      return filters.onToggleMarkerType(target.markerType, target.supportRequestType);
  }
}
