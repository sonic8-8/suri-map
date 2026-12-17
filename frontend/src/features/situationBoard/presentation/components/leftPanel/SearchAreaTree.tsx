import { type CSSProperties, type KeyboardEvent, type MouseEvent, type ReactNode } from 'react';
import { Car, CircleMinus, ClipboardList, Users } from 'lucide-react';

import { areaColorTokens, type AreaColorToken } from '../../../../../shared/constants/areaColorTokens';
import {
  getSearchAreaDisplayState,
  type SearchAreaDisplayState,
  searchAreaDisplayStateLabel,
} from '../../../../../shared/model/searchAreaDisplayState';
import type { CompletedAreaDraft } from '../../../../../shared/model/areaDraft';
import { formatSearchAreaKindLabel } from '../../../../../shared/model/searchAreaLabels';
import type { SearchAreaTreeNode } from '../../constants/mockSituationBoard';
import { formatAccountDisplayName } from '../../../../../shared/model/accountDisplay';
import { CollapsiblePanelSection } from '../../../../../shared/ui';
import { OverflowTooltipText } from './OverflowTooltipText';
import styles from './SearchAreaTree.module.css';

type AreaIdentityColorStyle = CSSProperties & { '--area-identity-color': string };

type SearchAreaTreeProps = {
  hasActiveOverallSearchArea: boolean;
  savedAreaDrafts: CompletedAreaDraft[];
  selectedSearchAreaId: string | null;
  searchAreaTree: SearchAreaTreeNode;
  onOpenAreaWorkspace: () => void;
  onSelectSearchArea: (searchAreaId: string) => void;
};

type SummaryMetricTone = 'blue' | 'cyan' | 'green' | 'muted';

type SummaryMetricStyle = CSSProperties & {
  '--summary-metric-accent': string;
};

type SummaryMetricProps = {
  label: string;
  value: string;
  icon: ReactNode;
  tone: SummaryMetricTone;
};

const summaryMetricToneStyles = {
  blue: { '--summary-metric-accent': 'var(--suri-board-primary-hi)' },
  cyan: { '--summary-metric-accent': '#38bdf8' },
  green: { '--summary-metric-accent': 'var(--suri-board-success)' },
  muted: { '--summary-metric-accent': 'rgba(150, 163, 184, 0.94)' },
} satisfies Record<SummaryMetricTone, SummaryMetricStyle>;

function getAreaIdentityColorStyle(colorToken: AreaColorToken): AreaIdentityColorStyle {
  return { '--area-identity-color': `var(${areaColorTokens[colorToken].cssVariable})` };
}

function getStateClassName(state: SearchAreaDisplayState) {
  if (state === 'completed' || state === 'cancelled') return `${styles.stateBadge} ${styles.stateCompleted}`;
  if (state === 'assignmentDone' || state === 'geometrySaved') return `${styles.stateBadge} ${styles.stateActive}`;
  if (state === 'geometryPending') return `${styles.stateBadge} ${styles.stateRequired}`;
  return styles.stateBadge;
}

function getStateLabel(state: SearchAreaDisplayState) {
  return state === 'assignmentPending' ? '담당 미배정' : searchAreaDisplayStateLabel[state];
}

function getAssignedAccountNames(area: SearchAreaTreeNode) {
  return (area.assignedAccounts ?? []).map((account, index) => formatAccountDisplayName(account, index)).join(', ');
}

function isGenericAreaName(name: string) {
  const normalizedName = name.trim();
  return (
    normalizedName === '' ||
    normalizedName === 'UNIT' ||
    normalizedName === 'TEAM' ||
    normalizedName === '부대' ||
    normalizedName === '팀'
  );
}

function getAreaTitle(area: SearchAreaTreeNode, assignedAccountNames: string) {
  if (area.kind === 'overall') return formatSearchAreaKindLabel(area.kind);
  if (area.kind === 'team' && !isGenericAreaName(area.name)) return area.name;
  return assignedAccountNames || area.name;
}

function getAreaKindLabel(kind: SearchAreaTreeNode['kind']) {
  switch (kind) {
    case 'overall':
      return '전체 범위';
    case 'unit':
      return '상위 구역';
    case 'team':
      return '최종 구역';
    default:
      return kind;
  }
}

function flattenAreaTree(area: SearchAreaTreeNode): SearchAreaTreeNode[] {
  return [area, ...(area.children ?? []).flatMap(flattenAreaTree)];
}

function getLeafAreas(searchAreaTree: SearchAreaTreeNode) {
  return flattenAreaTree(searchAreaTree).filter(
    (area) => area.kind !== 'overall' && (area.children ?? []).length === 0,
  );
}

function getAssignedCount(area: SearchAreaTreeNode) {
  return area.assignedAccounts?.length ?? 0;
}

function hasSavedAreaGeometry(area: SearchAreaTreeNode, savedAreaIds: Set<string>) {
  return area.geometryState === 'saved' || savedAreaIds.has(area.id);
}

function isSplitParentArea(area: SearchAreaTreeNode) {
  return area.status === 'CANCELLED' && (area.children ?? []).length > 0;
}

function hasTeamAssignment(area: SearchAreaTreeNode) {
  return getAssignedCount(area) > 0 && !hasPatrolCarAssignment(area);
}

function hasPatrolCarAssignment(area: SearchAreaTreeNode) {
  return (area.assignedAccounts ?? []).some((account) => account.accountType === 'PATROL_CAR');
}

function getDisplayState(area: SearchAreaTreeNode, assignedAreaIds: Set<string>): SearchAreaDisplayState {
  const isAssignableLeafArea = area.kind !== 'overall' && (area.children ?? []).length === 0;

  return getSearchAreaDisplayState({
    kind: isAssignableLeafArea ? 'team' : area.kind,
    status: isSplitParentArea(area) ? 'ACTIVE' : area.status,
    geometryState: area.geometryState,
    hasSavedGeometry: area.geometryState === 'saved' || assignedAreaIds.has(area.id),
    assignedAccountCount: area.assignedAccounts?.length ?? 0,
  });
}

function getNodeClassName(area: SearchAreaTreeNode, assignedAreaIds: Set<string>) {
  if (area.kind === 'overall') return styles.nodeRow;
  if (area.kind === 'unit') return area.children?.length ? styles.unitToggle : styles.unitStaticRow;
  return `${styles.teamNode}${getDisplayState(area, assignedAreaIds) === 'completed' ? ` ${styles.teamCompleted}` : ''}`;
}

function getStructureLabel(area: SearchAreaTreeNode) {
  const childCount = area.children?.length ?? 0;
  if (childCount > 0) return `하위 ${childCount}개`;
  if (area.kind === 'overall') return '분할 전';
  return '최종 구역';
}

function getAssignmentLabel(area: SearchAreaTreeNode) {
  const assignedCount = getAssignedCount(area);
  if (assignedCount === 0) return area.kind === 'overall' ? '담당 배정 없음' : '미배정';
  return `담당 ${assignedCount}명`;
}

function getNextActionLabel(area: SearchAreaTreeNode, displayState: SearchAreaDisplayState) {
  const hasChildren = (area.children ?? []).length > 0;
  const assignedCount = getAssignedCount(area);

  if (displayState === 'completed') return '수색 완료';
  if (displayState === 'cancelled') return '운영 중지';
  if (area.geometryState !== 'saved') return '구역 저장 필요';
  if (hasChildren) return '하위 구역 확인';
  if (assignedCount > 0) return '담당 배정 완료';
  if (area.kind === 'overall') return '구역 분할 필요';
  return '필요시 담당 배정';
}

function SummaryMetric({ label, value, icon, tone }: SummaryMetricProps) {
  return (
    <div className={styles.summaryMetric} style={summaryMetricToneStyles[tone] as CSSProperties}>
      <span className={styles.summaryMetricBadge} aria-hidden="true">
        {icon}
      </span>
      <span className={styles.summaryMetricLabel}>{label}</span>
      <strong className={styles.summaryMetricValue}>{value}</strong>
    </div>
  );
}

function handleAreaRowKeyDown(
  event: KeyboardEvent<HTMLElement>,
  areaId: string,
  canSelectArea: boolean,
  onSelectSearchArea: (searchAreaId: string) => void,
) {
  if (event.key !== 'Enter' && event.key !== ' ') return;
  event.preventDefault();
  if (!canSelectArea) return;
  onSelectSearchArea(areaId);
}

function AreaNode({
  area,
  assignedAreaIds,
  hasActiveOverallSearchArea,
  selectedSearchAreaId,
  onOpenAreaWorkspace,
  onSelectSearchArea,
}: {
  area: SearchAreaTreeNode;
  assignedAreaIds: Set<string>;
  hasActiveOverallSearchArea: boolean;
  selectedSearchAreaId: string | null;
  onOpenAreaWorkspace: () => void;
  onSelectSearchArea: (searchAreaId: string) => void;
}) {
  const children = area.children ?? [];
  const hasChildren = children.length > 0;
  const displayState = getDisplayState(area, assignedAreaIds);
  const assignedAccountNames = area.kind !== 'overall' ? getAssignedAccountNames(area) : '';
  const canSelectArea = hasActiveOverallSearchArea && hasSavedAreaGeometry(area, assignedAreaIds);
  const structureLabel = getStructureLabel(area);
  const assignmentLabel = getAssignmentLabel(area);
  const nextActionLabel = getNextActionLabel(area, displayState);
  const areaTitle = getAreaTitle(area, assignedAccountNames);
  const areaKindLabel = null;
  const rowClassName = [
    getNodeClassName(area, assignedAreaIds),
    styles.areaRowButton,
    selectedSearchAreaId === area.id ? styles.areaRowSelected : '',
  ]
    .filter(Boolean)
    .join(' ');
  const textNameClassName = area.kind === 'team' ? styles.teamName : styles.nodeName;
  const textMetaClassName = area.kind === 'team' ? styles.teamMeta : styles.nodeMeta;
  const isGeometryPending = displayState === 'geometryPending';

  const handleSelectArea = () => {
    if (!canSelectArea) return;
    onSelectSearchArea(area.id);
  };

  const handleOpenAreaWorkspace = (event: MouseEvent<HTMLButtonElement>) => {
    event.stopPropagation();
    onOpenAreaWorkspace();
  };

  const handleOpenAreaWorkspaceKeyDown = (event: KeyboardEvent<HTMLButtonElement>) => {
    event.stopPropagation();
  };

  const row = (
    <div
      className={rowClassName}
      role="button"
      tabIndex={0}
      aria-disabled={!canSelectArea}
      aria-pressed={selectedSearchAreaId === area.id}
      onClick={handleSelectArea}
      onKeyDown={(event) => handleAreaRowKeyDown(event, area.id, canSelectArea, onSelectSearchArea)}
    >
      <span className={styles.nodeText}>
        <OverflowTooltipText as="strong" className={textNameClassName} value={areaTitle} />
        {areaKindLabel ? <OverflowTooltipText className={textMetaClassName} value={areaKindLabel} /> : null}
        <span className={styles.nodeDetails}>
          <OverflowTooltipText value={structureLabel} />
          <OverflowTooltipText value={assignmentLabel} />
          <OverflowTooltipText value={nextActionLabel} />
        </span>
      </span>
      <span className={styles.badgeColumn}>
        {isGeometryPending ? (
          <button
            type="button"
            className={`${getStateClassName(displayState)} ${styles.stateActionButton}`}
            aria-label={`${areaTitle} 범위 지정 모드 열기`}
            onClick={handleOpenAreaWorkspace}
            onKeyDown={handleOpenAreaWorkspaceKeyDown}
          >
            {getStateLabel(displayState)}
          </button>
        ) : (
          <span className={getStateClassName(displayState)}>{getStateLabel(displayState)}</span>
        )}
      </span>
    </div>
  );

  if (area.kind === 'overall') {
    return (
      <div className={styles.rootNode} style={getAreaIdentityColorStyle(area.colorToken)}>
        {row}
        {hasChildren ? (
          <div className={styles.unitList}>
            {children.map((child) => (
              <AreaNode
                key={child.id}
                area={child}
                assignedAreaIds={assignedAreaIds}
                hasActiveOverallSearchArea={hasActiveOverallSearchArea}
                selectedSearchAreaId={selectedSearchAreaId}
                onOpenAreaWorkspace={onOpenAreaWorkspace}
                onSelectSearchArea={onSelectSearchArea}
              />
            ))}
          </div>
        ) : null}
      </div>
    );
  }

  if (area.kind === 'unit') {
    return (
      <div className={styles.unitNode} style={getAreaIdentityColorStyle(area.colorToken)}>
        {row}
        {hasChildren ? (
          <div className={styles.teamList}>
            {children.map((child) => (
              <AreaNode
                key={child.id}
                area={child}
                assignedAreaIds={assignedAreaIds}
                hasActiveOverallSearchArea={hasActiveOverallSearchArea}
                selectedSearchAreaId={selectedSearchAreaId}
                onOpenAreaWorkspace={onOpenAreaWorkspace}
                onSelectSearchArea={onSelectSearchArea}
              />
            ))}
          </div>
        ) : null}
      </div>
    );
  }

  return (
    <div className={styles.unitNode} style={getAreaIdentityColorStyle(area.colorToken)}>
      {row}
    </div>
  );
}

export function SearchAreaTree({
  hasActiveOverallSearchArea,
  savedAreaDrafts,
  selectedSearchAreaId,
  searchAreaTree,
  onOpenAreaWorkspace,
  onSelectSearchArea,
}: SearchAreaTreeProps) {
  const assignedAreaIds = new Set(savedAreaDrafts.map((draft) => draft.areaId));
  const leafAreas = getLeafAreas(searchAreaTree);
  const teamLeafCount = leafAreas.filter(hasTeamAssignment).length;
  const patrolCarLeafCount = leafAreas.filter(hasPatrolCarAssignment).length;
  const unassignedLeafCount = leafAreas.filter((area) => getAssignedCount(area) === 0).length;
  const unassignedLeafLabel = unassignedLeafCount === 0 ? '없음' : `${unassignedLeafCount}개`;

  return (
    <CollapsiblePanelSection title="수색 구역">
      <div className={`${styles.tree}${hasActiveOverallSearchArea ? '' : ` ${styles.treeDisabled}`}`}>
        <div className={styles.summaryPanel} aria-label="수색구역 요약">
          <SummaryMetric
            label="전체 구역"
            value={`${leafAreas.length}개`}
            tone="blue"
            icon={<ClipboardList size={18} strokeWidth={2.2} />}
          />
          <SummaryMetric
            label="팀 배정 구역"
            value={`${teamLeafCount}개`}
            tone="cyan"
            icon={<Users size={18} strokeWidth={2.2} />}
          />
          <SummaryMetric
            label="순찰차 배정 구역"
            value={`${patrolCarLeafCount}개`}
            tone="green"
            icon={<Car size={18} strokeWidth={2.2} />}
          />
          <SummaryMetric
            label="미배정 구역"
            value={unassignedLeafLabel}
            tone="muted"
            icon={<CircleMinus size={18} strokeWidth={2.2} />}
          />
        </div>
        {assignedAreaIds.size === 0 ? (
          <div className={styles.requiredNotice}>
            저장된 수색 구역이 없습니다. 구역 분할에서 범위를 저장한 뒤 확인할 수 있습니다.
          </div>
        ) : null}
        <AreaNode
          area={searchAreaTree}
          assignedAreaIds={assignedAreaIds}
          hasActiveOverallSearchArea={hasActiveOverallSearchArea}
          selectedSearchAreaId={selectedSearchAreaId}
          onOpenAreaWorkspace={onOpenAreaWorkspace}
          onSelectSearchArea={onSelectSearchArea}
        />
      </div>
    </CollapsiblePanelSection>
  );
}
