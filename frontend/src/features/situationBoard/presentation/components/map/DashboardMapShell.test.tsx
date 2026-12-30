import { fireEvent, render, screen } from '@testing-library/react';
import type { ComponentProps } from 'react';
import { beforeEach, describe, expect, test, vi } from 'vitest';

import {
  createIncidentScopedFallbackBoard,
  type MovementPath,
  type RecentMarker,
} from '../../constants/mockSituationBoard';
import { DashboardMapShell } from './DashboardMapShell';

vi.mock('./SearchMapCanvas', () => ({ SearchMapCanvas: () => null }));

const board = createIncidentScopedFallbackBoard('incident-1');
const onToggleLayer = vi.fn();
const onToggleMarkerType = vi.fn();
const onTogglePolicePhoneLegendFilter = vi.fn();
const onToggleSearchAreaLegendFilter = vi.fn();

describe('DashboardMapShell 범례', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  test('범례 항목을 누르면, 그 항목에 연결된 상황판 필터만 바뀐다', () => {
    // given
    renderShellWithVehiclePathTeamAreaAndMarkers();

    // when
    fireEvent.click(legendButton('차량 구간'));
    fireEvent.click(legendButton('팀 구역'));
    fireEvent.click(legendButton('운용중 인원'));
    fireEvent.click(legendButton('단서'));
    fireEvent.click(legendButton('드론'));

    // then
    expect(onToggleLayer.mock.calls).toEqual([['vehicle_path']]);
    expect(onToggleSearchAreaLegendFilter.mock.calls).toEqual([['team_area']]);
    expect(onTogglePolicePhoneLegendFilter.mock.calls).toEqual([['active_account']]);
    expect(onToggleMarkerType.mock.calls).toEqual([
      ['CLUE', undefined],
      ['SUPPORT_REQUEST', 'DRONE'],
    ]);
  });

  test('선택한 필터의 범례 항목만 눌린 상태로 나온다', () => {
    renderShellWithVehiclePathTeamAreaAndMarkers({
      selectedLayerIds: ['vehicle_path'],
      selectedMarkerTypes: ['SUPPORT_REQUEST'],
      selectedSearchAreaLegendFilters: ['team_area'],
    });

    expect(legendButton('차량 구간')).toHaveAttribute('aria-pressed', 'true');
    expect(legendButton('팀 구역')).toHaveAttribute('aria-pressed', 'true');
    expect(legendButton('운용중 인원')).toHaveAttribute('aria-pressed', 'false');
    expect(legendButton('단서')).toHaveAttribute('aria-pressed', 'false');
  });

  test('지원 요청 마커를 선택해도 지원 요청 종류를 선택하지 않으면, 드론 범례 항목은 눌린 상태가 아니다', () => {
    renderShellWithVehiclePathTeamAreaAndMarkers({ selectedMarkerTypes: ['SUPPORT_REQUEST'] });

    expect(legendButton('드론')).toHaveAttribute('aria-pressed', 'false');
  });

  test('지도에 표시할 자료가 없는 범례 항목은 선택되어 있어도 누를 수 없다', () => {
    renderShellWithVehiclePathTeamAreaAndMarkers({ selectedMarkerTypes: ['PERSON_FOUND'] });

    expect(legendButton('발견')).toBeDisabled();
    expect(legendButton('발견')).toHaveAttribute('aria-pressed', 'false');
  });

  test('통신 상태 항목은 필터 버튼이 아니며 범례의 끝에 나온다', () => {
    renderShellWithVehiclePathTeamAreaAndMarkers();

    expect(screen.getByText('통신 정상')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '통신 정상' })).not.toBeInTheDocument();
    expect(screen.getByRole('region', { name: '범례' }).textContent).toMatch(/통신 정상통신 지연통신 끊김$/);
  });
});

function legendButton(name: string) {
  return screen.getByRole('button', { name });
}

type SelectedFilters = Pick<
  ComponentProps<typeof DashboardMapShell>,
  'selectedLayerIds' | 'selectedMarkerTypes' | 'selectedSearchAreaLegendFilters'
>;

function renderShellWithVehiclePathTeamAreaAndMarkers(selectedFilters: Partial<SelectedFilters> = {}) {
  render(
    <DashboardMapShell
      onCorrectMarkerLocation={vi.fn()}
      onCreateMapMemo={vi.fn()}
      onMapMemoCreated={vi.fn()}
      activeOperationalPeriodId="op-1"
      incidentId="incident-1"
      isMapExpanded={false}
      legendItems={[{ label: '차량 구간', className: 'legend-swatch route-vehicle' }, ...board.legendItems]}
      layerVisibility={{} as ComponentProps<typeof DashboardMapShell>['layerVisibility']}
      selectedLayerIds={[]}
      selectedMarkerTypes={[]}
      selectedPolicePhoneLegendFilters={[]}
      selectedSearchAreaLegendFilters={[]}
      selectedSupportRequestTypes={[]}
      movementPaths={[vehiclePath()]}
      recentMarkers={[marker({ markerType: 'CLUE' }), marker({ supportRequestType: 'DRONE' })]}
      operationalPeriods={board.operationalPeriods}
      focusedMarkerId={null}
      focusedMarkerSequence={0}
      focusedSearchAreaId={null}
      focusedSearchAreaSequence={0}
      visibleMarkerIds={[]}
      savedAreaDrafts={[
        { areaId: 'team-1', kind: 'team', colorToken: board.searchAreaTree.colorToken, label: '팀 1', coordinates: [] },
      ]}
      onInitialMapStateChange={vi.fn()}
      onToggleLayer={onToggleLayer}
      onToggleMarkerType={onToggleMarkerType}
      onTogglePolicePhoneLegendFilter={onTogglePolicePhoneLegendFilter}
      onToggleSearchAreaLegendFilter={onToggleSearchAreaLegendFilter}
      searchAreaTree={board.searchAreaTree}
      onToggleMapExpanded={vi.fn()}
      selectedSearchAreaId={null}
      onSelectSearchArea={vi.fn()}
      onOpenSearchAreaAssign={vi.fn()}
      onOpenSearchAreaSplit={vi.fn()}
      onClearSelectedSearchArea={vi.fn()}
      {...selectedFilters}
    />,
  );
}

function vehiclePath(): MovementPath {
  return {
    id: 'path-1',
    accountId: 'account-1',
    freshnessStatus: 'ONLINE',
    routeColor: null,
    opId: 'op-1',
    label: '차량 경로',
    movementType: 'VEHICLE',
    coordinates: [],
    startedAt: '2026-12-30T00:00:00Z',
    endedAt: null,
  };
}

function marker(fields: Pick<RecentMarker, 'markerType' | 'supportRequestType'>): RecentMarker {
  return {
    id: `marker-${fields.markerType ?? fields.supportRequestType}`,
    markerType: 'SUPPORT_REQUEST',
    title: '마커',
    summary: '',
    occurredAt: '2026-12-30T00:00:00Z',
    timeLabel: '09:00',
    ...fields,
  };
}
