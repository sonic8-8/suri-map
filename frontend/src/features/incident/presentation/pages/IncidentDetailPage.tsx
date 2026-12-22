import { useEffect, useMemo, useState } from 'react';
import {
  CalendarClock,
  CheckCircle2,
  ClipboardList,
  Eye,
  FileText,
  Hash,
  Timer,
  UserRoundSearch,
  UsersRound,
  type LucideIcon,
} from 'lucide-react';

import { useIncidentDetailQuery } from '../../api/incidentReadApi';
import {
  createIncidentContext,
  createIncidentDetailViewModel,
  createPageTitle,
  formatKstDateTime,
  formatSearchRound,
  type AssignmentRowViewModel,
  type DetailRowViewModel,
  type IncidentStatusTone,
  type IncidentSummaryViewModel,
  type MissingPersonViewModel,
} from '../../model/incidentDetailViewModel';
import { useOperationalPeriodListQuery } from '../../../operationalPeriod/api/operationalPeriodApi';
import type { LoginAccount } from '../../../login/presentation/types/login';
import { SuriMapPageHeader, type MarkerNotification } from '../../../../shared/ui';
import { useBrowserBackToIncidentList } from '../../../../shared/hooks/useBrowserBackToIncidentList';
import styles from './IncidentDetailPage.module.css';

// TODO: Replace client-side slicing with an incident assignment paging API.
const ASSIGNMENT_PAGE_SIZE = 5;

type IncidentDetailPageProps = {
  incidentId: string;
  currentUserAccount: LoginAccount;
  markerNotificationIndex: number;
  markerNotifications: MarkerNotification[];
  onCloseMarkerNotifications: () => void;
  onMoveMarkerNotification: (nextIndex: number) => void;
  onOpenHandover: () => void;
  onOpenSearchHistory?: () => void;
  onOpenIncidentList: () => void;
  onBrowserBackToIncidentList?: () => void;
  onOpenSituationBoard: () => void;
  onOpenIncidentClose: () => void;
  onOpenLogin?: () => void;
};

export function IncidentDetailPage({
  incidentId,
  currentUserAccount,
  markerNotificationIndex,
  markerNotifications,
  onCloseMarkerNotifications,
  onMoveMarkerNotification,
  onOpenHandover,
  onOpenSearchHistory,
  onOpenIncidentList,
  onBrowserBackToIncidentList,
  onOpenSituationBoard,
  onOpenIncidentClose,
  onOpenLogin,
}: IncidentDetailPageProps) {
  useBrowserBackToIncidentList(onBrowserBackToIncidentList);
  const detailQuery = useIncidentDetailQuery(incidentId);
  const operationalPeriodQuery = useOperationalPeriodListQuery(incidentId);
  const detail = detailQuery.data ?? null;
  const currentAccountLabel = currentUserAccount.name;
  const now = new Date();
  const timestampLabel = formatKstDateTime(now);
  const incidentContext = useMemo(() => createIncidentContext(detail), [detail]);
  const isClosed = detail?.status === 'CLOSED';
  const searchRoundLabel = formatSearchRound(
    operationalPeriodQuery.data,
    operationalPeriodQuery.isLoading,
    operationalPeriodQuery.isError,
  );
  const canOpenIncidentClose = detail?.status === 'OPEN';
  const viewModel = detail ? createIncidentDetailViewModel({ detail, searchRoundLabel, now }) : null;

  const handleCloseIncident = () => {
    if (!canOpenIncidentClose) return;

    onOpenIncidentClose();
  };

  return (
    <main className={styles.page}>
      <div className={styles.headerTheme}>
        <SuriMapPageHeader
          activeTab="incidentDetail"
          currentAccountLabel={currentAccountLabel}
          incidentContext={incidentContext}
          markerNotificationIndex={markerNotificationIndex}
          markerNotifications={markerNotifications}
          showIncidentContextBar={false}
          timestampLabel={timestampLabel}
          onCloseMarkerNotifications={onCloseMarkerNotifications}
          onMoveMarkerNotification={onMoveMarkerNotification}
          onOpenHandover={isClosed ? undefined : onOpenHandover}
          onOpenSearchHistory={isClosed ? undefined : onOpenSearchHistory}
          onOpenIncidentList={onOpenIncidentList}
          onOpenLogin={onOpenLogin}
          onOpenSituationBoard={onOpenSituationBoard}
        />
      </div>

      <div className={styles.scrollBody}>
        <section className={styles.hero} aria-label="사건 상세 요약">
          <div className={styles.heroCopy}>
            {/* TODO: 백엔드 코드에 사건 유형 필드와 API 응답을 추가한 뒤 하드코딩 라벨을 해당 값으로 교체한다. */}
            <span className={styles.kicker}>▣ 실종 사건</span>
            <h1>{createPageTitle(detail)}</h1>
            <p>지휘 판단에 필요한 사건 상태, 실종자 정보, 참여 계정을 확인합니다.</p>
          </div>
          <div className={styles.heroActions}>
            <div className={styles.heroStatusGrid}>
              <HeroMetric
                label="진행 상태"
                value={isClosed ? '종료' : '진행 중'}
                tone={isClosed ? 'closed' : 'active'}
              />
              <HeroMetric label="수색 차수" value={searchRoundLabel} />
            </div>
            <button
              type="button"
              className={styles.closeIncidentButton}
              disabled={!canOpenIncidentClose}
              onClick={handleCloseIncident}
            >
              {isClosed ? '종료 완료' : '사건 종료'}
            </button>
          </div>
        </section>

        {detailQuery.isLoading ? (
          <div className={styles.statePanel}>사건 상세 정보를 불러오는 중입니다.</div>
        ) : detailQuery.isError ? (
          <div className={styles.statePanel} role="alert">
            <strong>페이지를 표시하지 못했습니다.</strong>
            <p>일시적인 화면 오류가 발생했습니다. 다시 불러오거나 사건 목록으로 돌아간 뒤 다시 열어주세요.</p>
            <div className={styles.statePanelActions}>
              <button
                type="button"
                className={styles.statePanelPrimaryButton}
                onClick={() => void detailQuery.refetch()}
              >
                다시 불러오기
              </button>
              <button type="button" className={styles.statePanelSecondaryButton} onClick={onOpenIncidentList}>
                사건 목록으로 돌아가기
              </button>
            </div>
          </div>
        ) : viewModel ? (
          <div className={styles.contentGrid}>
            <section className={styles.panel} aria-label="사건 정보">
              <SectionTitle icon="▤" title="사건 정보" description="사건 진행 상태와 주요 시각입니다." />
              <DetailRows rows={viewModel.infoRows} />
              <AdditionalNotice title="특이 사항" value={viewModel.additionalNotice} />
            </section>

            {viewModel.missingPerson ? <MissingPersonPanel missingPerson={viewModel.missingPerson} /> : null}
            {viewModel.terminalRows ? <TerminalPanel rows={viewModel.terminalRows} /> : null}

            {viewModel.assignments ? (
              <AssignmentPanel incidentId={viewModel.incidentId} assignments={viewModel.assignments} />
            ) : null}

            <IncidentSummaryPanel summary={viewModel.summary} />
          </div>
        ) : null}
      </div>
    </main>
  );
}

function HeroMetric({ label, value, tone }: { label: string; value: string; tone?: IncidentStatusTone }) {
  return (
    <div className={styles.heroMetric}>
      <span className={styles.heroMetricLabel}>
        {tone === 'active' ? (
          <span className={styles.heroMetricMark} aria-hidden="true">
            ●
          </span>
        ) : null}
        {label}
      </span>
      <strong className={tone === 'active' ? styles.valueActive : tone === 'closed' ? styles.valueClosed : undefined}>
        {value}
      </strong>
    </div>
  );
}

function MissingPersonPanel({ missingPerson }: { missingPerson: MissingPersonViewModel }) {
  const { person, additionalNotice } = missingPerson;

  return (
    <section className={`${styles.panel} ${styles.missingPanel}`} aria-label="실종자 정보">
      <SectionTitle icon="♙" title="실종자 정보" description="현장 확인에 필요한 실종자 요약입니다." />
      {person ? (
        <div className={styles.missingPersonLayout}>
          {person.photoUrl ? (
            <img className={styles.missingPersonPhoto} src={person.photoUrl} alt={`${person.displayName} 사진`} />
          ) : (
            <div className={styles.photoStub} aria-label="실종자 사진 미리보기 없음">
              <span className={styles.photoIcon}>
                <UserRoundSearch size={52} strokeWidth={1.8} aria-hidden="true" />
              </span>
              <span className={styles.photoFallbackLabel}>사진 없음</span>
            </div>
          )}
          <DetailRows rows={person.rows} />
        </div>
      ) : (
        <div className={styles.emptyState}>실종자 요약 정보가 없습니다.</div>
      )}
      <AdditionalNotice title="특이 사항" value={additionalNotice} />
    </section>
  );
}

function TerminalPanel({ rows }: { rows: DetailRowViewModel[] }) {
  return (
    <section className={`${styles.panel} ${styles.missingPanel}`} aria-label="종료 정보">
      <SectionTitle icon="▧" title="종료 정보" description="종료된 사건의 열람 상태입니다." />
      <DetailRows rows={rows} />
    </section>
  );
}

function AssignmentPanel({ incidentId, assignments }: { incidentId: string; assignments: AssignmentRowViewModel[] }) {
  const [assignmentPage, setAssignmentPage] = useState(1);
  const totalPages = Math.max(1, Math.ceil(assignments.length / ASSIGNMENT_PAGE_SIZE));
  const currentPage = Math.min(assignmentPage, totalPages);
  const pageStart = (currentPage - 1) * ASSIGNMENT_PAGE_SIZE;
  const visibleAssignments = assignments.slice(pageStart, pageStart + ASSIGNMENT_PAGE_SIZE);
  const hasPagination = assignments.length > ASSIGNMENT_PAGE_SIZE;

  useEffect(() => {
    setAssignmentPage(1);
  }, [incidentId, assignments.length]);

  return (
    <section className={`${styles.panel} ${styles.assignmentPanel}`} aria-label="참여 계정">
      <SectionTitle icon="♚" title="참여 계정" description="사건에 참여 중인 계정과 역할입니다." />
      {assignments.length > 0 ? (
        <>
          <div className={styles.assignmentTable}>
            <div className={styles.assignmentHeader}>
              <span>지구대 / 기관</span>
              <span>역할</span>
              <span>계정 구분</span>
              <span>소속</span>
              <span>배정 시각</span>
            </div>
            {visibleAssignments.map((assignment) => (
              <article key={assignment.key} className={styles.assignmentRow}>
                <strong>{assignment.displayName}</strong>
                <span>
                  <Badge>{assignment.roleLabel}</Badge>
                </span>
                <span>{assignment.accountTypeLabel}</span>
                <span>{assignment.organizationLabel}</span>
                <span>{assignment.assignedAtLabel}</span>
              </article>
            ))}
          </div>
          {hasPagination ? (
            <div className={styles.assignmentPagination}>
              <div className={styles.assignmentPaginationControls}>
                <button
                  type="button"
                  className={styles.assignmentPaginationButton}
                  onClick={() => setAssignmentPage(1)}
                  disabled={currentPage <= 1}
                  aria-label="첫 페이지"
                >
                  {'<<'}
                </button>
                <button
                  type="button"
                  className={styles.assignmentPaginationButton}
                  onClick={() => setAssignmentPage((current) => Math.max(1, current - 1))}
                  disabled={currentPage <= 1}
                  aria-label="이전 페이지"
                >
                  {'<'}
                </button>
                {Array.from({ length: totalPages }, (_, index) => {
                  const pageNumber = index + 1;

                  return (
                    <button
                      key={pageNumber}
                      type="button"
                      className={`${styles.assignmentPaginationButton} ${
                        pageNumber === currentPage ? styles.assignmentPaginationButtonActive : ''
                      }`}
                      onClick={() => setAssignmentPage(pageNumber)}
                      aria-current={pageNumber === currentPage ? 'page' : undefined}
                    >
                      {pageNumber}
                    </button>
                  );
                })}
                <button
                  type="button"
                  className={styles.assignmentPaginationButton}
                  onClick={() => setAssignmentPage((current) => Math.min(totalPages, current + 1))}
                  disabled={currentPage >= totalPages}
                  aria-label="다음 페이지"
                >
                  {'>'}
                </button>
                <button
                  type="button"
                  className={styles.assignmentPaginationButton}
                  onClick={() => setAssignmentPage(totalPages)}
                  disabled={currentPage >= totalPages}
                  aria-label="마지막 페이지"
                >
                  {'>>'}
                </button>
              </div>
              <span className={styles.assignmentPaginationInfo}>
                {pageStart + 1}-{Math.min(pageStart + ASSIGNMENT_PAGE_SIZE, assignments.length)} / {assignments.length}
              </span>
            </div>
          ) : null}
        </>
      ) : (
        <div className={styles.emptyState}>참여 계정이 없습니다.</div>
      )}
    </section>
  );
}

function IncidentSummaryPanel({ summary }: { summary: IncidentSummaryViewModel }) {
  return (
    <section className={`${styles.panel} ${styles.summaryPanel}`} aria-label="사건 요약">
      <SectionTitle icon="▥" title="사건 요약" description="주요 정보와 현황을 한눈에 확인합니다." />
      <div className={styles.summaryMetrics}>
        <SummaryMetric icon="▣" label="접수 시각" value={summary.openedDateLabel} subValue={summary.openedTimeLabel} />
        <SummaryMetric
          icon="◷"
          label="최종 목격 시각"
          value={summary.lastSeenDateLabel}
          subValue={summary.lastSeenTimeLabel}
        />
        <SummaryMetric icon="⌛" label="경과 시간" value={summary.elapsedLabel} subValue={summary.elapsedBaseLabel} />
        <SummaryMetric
          icon="♚"
          label="참여 계정"
          value={summary.assignmentCountLabel}
          subValue={summary.assignmentRoleSummary}
        />
        <SummaryMetric icon="▤" label="정보 버전" value={summary.versionLabel} subValue="최신 정보" />
      </div>
    </section>
  );
}

function SummaryMetric({
  icon,
  label,
  value,
  subValue,
}: {
  icon: string;
  label: string;
  value: string;
  subValue: string;
}) {
  const Icon = getSummaryMetricIcon(icon, label);

  return (
    <div className={styles.summaryMetric}>
      <span className={styles.summaryIcon} aria-hidden="true">
        <Icon size={22} strokeWidth={2.1} />
      </span>
      <div>
        <span>{label}</span>
        <strong>{value}</strong>
        <small>{subValue}</small>
      </div>
    </div>
  );
}

function SectionTitle({ icon, title, description }: { icon: string; title: string; description: string }) {
  const Icon = getSectionIcon(icon, title);

  return (
    <div className={styles.sectionTitle}>
      <h2>
        <span aria-hidden="true">
          <Icon size={20} strokeWidth={2.2} />
        </span>
        {title}
      </h2>
      <p>{description}</p>
    </div>
  );
}

function AdditionalNotice({ title, value }: { title: string; value: string | null }) {
  return (
    <section className={styles.additionalNotice} aria-label={title}>
      <div className={styles.additionalNoticeHeader}>
        <ClipboardList size={18} strokeWidth={2.2} aria-hidden="true" />
        <h3>{title}</h3>
      </div>
      <p className={value ? undefined : styles.additionalNoticeEmpty}>{value ?? '등록된 추가 전달 사항이 없습니다.'}</p>
    </section>
  );
}

function getSectionIcon(icon: string, title: string): LucideIcon {
  switch (icon) {
    case '\u2659':
      return UserRoundSearch;
    case '\u25a7':
      return CheckCircle2;
    case '\u265a':
      return UsersRound;
    case '\u25a5':
      return ClipboardList;
    default:
      break;
  }

  switch (icon) {
    case 'â™™':
      return UserRoundSearch;
    case 'â–§':
      return CheckCircle2;
    case 'â™š':
      return UsersRound;
    case 'â–¥':
      return ClipboardList;
    default:
      break;
  }
  if (icon === 'â™™' || title.includes('ì‹¤ì¢…')) return UserRoundSearch;
  if (icon === 'â–§' || title.includes('ì¢…ë£Œ')) return CheckCircle2;
  if (icon === 'â™š' || title.includes('ì°¸ì—¬')) return UsersRound;
  if (icon === 'â–¥' || title.includes('ìš”ì•½')) return ClipboardList;
  return FileText;
}

function getSummaryMetricIcon(icon: string, label: string): LucideIcon {
  switch (icon) {
    case '\u25f7':
      return Eye;
    case '\u231b':
      return Timer;
    case '\u265a':
      return UsersRound;
    case '\u25a4':
      return Hash;
    default:
      break;
  }

  switch (icon) {
    case 'â—·':
      return Eye;
    case 'âŒ›':
      return Timer;
    case 'â™š':
      return UsersRound;
    case 'â–¤':
      return Hash;
    default:
      break;
  }
  if (icon === 'â—·' || label.includes('ëª©ê²©')) return Eye;
  if (icon === 'âŒ›' || label.includes('ê²½ê³¼')) return Timer;
  if (icon === 'â™š' || label.includes('ì°¸ì—¬')) return UsersRound;
  if (icon === 'â–¤' || label.includes('ë²„ì „')) return Hash;
  return CalendarClock;
}

function DetailRows({ rows }: { rows: DetailRowViewModel[] }) {
  return (
    <dl className={styles.definitionList}>
      {rows.map((row) => (
        <DetailRow key={row.label} {...row} />
      ))}
    </dl>
  );
}

function DetailRow({ label, value, tone }: DetailRowViewModel) {
  const displayValue = value?.trim() || '-';
  return (
    <div>
      <dt>{label}</dt>
      <dd>{tone ? <Badge tone={tone}>{displayValue}</Badge> : displayValue}</dd>
    </div>
  );
}

function Badge({ children, tone = 'neutral' }: { children: string; tone?: IncidentStatusTone | 'neutral' }) {
  return (
    <span
      className={`${styles.badge} ${tone === 'active' ? styles.badgeActive : tone === 'closed' ? styles.badgeClosed : ''}`}
    >
      {children}
    </span>
  );
}
