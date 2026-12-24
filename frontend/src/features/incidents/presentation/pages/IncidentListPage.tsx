import { useQueryClient } from '@tanstack/react-query';
import { useEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';

import { SuriMapLogo } from '../../../../shared';

import {
  incidentQueryKeys,
  useIncidentDetailQueries,
  useIncidentListQuery,
} from '../../../incident/api/incidentReadApi';
import type { LoginAccount } from '../../../login/presentation/types/login';
import { ActionButton, StatusBadge, type StatusBadgeTone } from '../../../../shared';
import { recordBoardOpenClicked } from '../../../../shared/model/boardMeasurement';
import { openAssignedIncidentEventStream } from '../../../../shared/api/eventStream';
import type { IncidentStatus } from '../../domain/entities/Incident';
import { createIncidentCard, formatKstDateTime } from '../../model/incidentCardModel';
import styles from './IncidentListPage.module.css';

const INCIDENT_LIST_PAGE_SIZE = 12;

type IncidentListPageProps = {
  onOpenSituationBoard: (incidentId: string, activeOpId: string | null) => void;
  onOpenLogin: () => void;
  currentUserAccount: LoginAccount;
};

type TruncatedTooltipTextProps = {
  value: string;
};

function TruncatedTooltipText({ value }: TruncatedTooltipTextProps) {
  const textRef = useRef<HTMLSpanElement | null>(null);
  const [isOverflowing, setIsOverflowing] = useState(false);
  const [tooltipPosition, setTooltipPosition] = useState<{ left: number; top: number } | null>(null);

  const updateTooltipPosition = () => {
    const element = textRef.current;
    if (!element) return;

    const rect = element.getBoundingClientRect();
    const tooltipWidth = Math.min(640, Math.max(0, window.innerWidth - 32));
    const centerLeft = rect.left + rect.width / 2;
    const left = Math.min(window.innerWidth - 16 - tooltipWidth / 2, Math.max(16 + tooltipWidth / 2, centerLeft));
    const top = Math.max(8, rect.top - 10);
    setTooltipPosition({ left, top });
  };

  useEffect(() => {
    const updateOverflowState = () => {
      const element = textRef.current;
      if (!element) return;

      const nextIsOverflowing =
        element.scrollWidth > element.clientWidth + 1 || element.scrollHeight > element.clientHeight + 1;
      setIsOverflowing((current) => (current === nextIsOverflowing ? current : nextIsOverflowing));
    };

    updateOverflowState();
    window.addEventListener('resize', updateOverflowState);

    return () => window.removeEventListener('resize', updateOverflowState);
  }, [value]);

  useEffect(() => {
    if (!tooltipPosition) return;

    const updatePosition = () => updateTooltipPosition();
    window.addEventListener('resize', updatePosition);
    document.addEventListener('scroll', updatePosition, true);

    return () => {
      window.removeEventListener('resize', updatePosition);
      document.removeEventListener('scroll', updatePosition, true);
    };
  }, [tooltipPosition]);

  const showTooltip = () => {
    if (!isOverflowing) return;
    updateTooltipPosition();
  };

  const hideTooltip = () => setTooltipPosition(null);

  return (
    <span
      className={styles.tooltipAnchor}
      onBlur={hideTooltip}
      onFocus={showTooltip}
      onMouseEnter={showTooltip}
      onMouseLeave={hideTooltip}
    >
      <span ref={textRef} className={styles.tooltipText}>
        {value}
      </span>
      {tooltipPosition && isOverflowing
        ? createPortal(
            <span
              className={styles.tooltipPortal}
              role="tooltip"
              style={{ left: tooltipPosition.left, top: tooltipPosition.top }}
            >
              {value}
            </span>,
            document.body,
          )
        : null}
    </span>
  );
}

function getStatusTone(status: IncidentStatus): StatusBadgeTone {
  return status === '진행 중' ? 'active' : 'closed';
}

export function IncidentListPage({ onOpenSituationBoard, onOpenLogin, currentUserAccount }: IncidentListPageProps) {
  const [pageNumber, setPageNumber] = useState(1);
  const [now, setNow] = useState(() => new Date());
  const [hasLoadedIncidents, setHasLoadedIncidents] = useState(false);
  const [hasEventStreamError, setHasEventStreamError] = useState(false);
  const queryClient = useQueryClient();
  const listQuery = useIncidentListQuery();
  const incidentItems = listQuery.data?.items ?? [];
  const detailQueries = useIncidentDetailQueries(incidentItems.map((item) => item.incidentId));

  const isEveryQueryFetched = listQuery.isFetched && detailQueries.every((query) => query.isFetched);
  if (listQuery.data && isEveryQueryFetched && !hasLoadedIncidents) {
    setHasLoadedIncidents(true);
  }
  const isLoadingIncidents = !isEveryQueryFetched && !hasLoadedIncidents;
  const hasListError = hasEventStreamError || listQuery.isError || (listQuery.isFetched && !listQuery.data);
  // 첫 조회에서는 상세가 모두 올 때까지 기다린다. 그 뒤에 추가된 사건은 상세가 온 다음 카드로 보여 준다.
  const incidents = isLoadingIncidents
    ? []
    : incidentItems.flatMap((item, index) => {
        const detailQuery = detailQueries[index];
        if (!detailQuery.isFetched) return [];
        return [createIncidentCard(item, detailQuery.isError ? null : (detailQuery.data ?? null))];
      });
  // 목록에 사건이 있어도 상세가 하나도 오지 않았으면 카드가 없다. 이때를 사건 없음과 구분한다.
  const isWaitingForFirstCard = isLoadingIncidents || (incidents.length === 0 && !isEveryQueryFetched);

  const totalPages = Math.max(1, Math.ceil(incidents.length / INCIDENT_LIST_PAGE_SIZE));
  const activePage = Math.min(pageNumber, totalPages);
  const pageStartIndex = (activePage - 1) * INCIDENT_LIST_PAGE_SIZE;
  const visibleIncidents = incidents.slice(pageStartIndex, pageStartIndex + INCIDENT_LIST_PAGE_SIZE);
  const pageStartNumber = incidents.length === 0 ? 0 : pageStartIndex + 1;
  const pageEndNumber = Math.min(pageStartIndex + INCIDENT_LIST_PAGE_SIZE, incidents.length);
  const isIncidentCountPlaceholder = isWaitingForFirstCard || (hasListError && incidents.length === 0);
  const activeIncidentCountLabel = isIncidentCountPlaceholder
    ? '-건'
    : `${incidents.filter((incident) => incident.status === '진행 중').length}건`;
  const totalIncidentCountLabel = isIncidentCountPlaceholder ? '-건' : `${incidents.length}건`;
  const displayedIncidentRangeLabel = isIncidentCountPlaceholder
    ? '-건 표시'
    : `${incidents.length === 0 ? '0' : `${pageStartNumber}-${pageEndNumber}`}건 표시`;

  const refreshIncidents = async () => {
    await queryClient.invalidateQueries({ queryKey: incidentQueryKeys.all });
    if (queryClient.getQueryState(incidentQueryKeys.list())?.status === 'success') {
      setHasEventStreamError(false);
    }
  };

  useEffect(() => {
    const abortController = new AbortController();

    void openAssignedIncidentEventStream({
      signal: abortController.signal,
      onMessage: (message) => {
        if (
          message.data.type === 'INCIDENT_CREATED' ||
          message.data.type === 'INCIDENT_ASSIGNMENT_CHANGED' ||
          message.event === 'INCIDENT_CREATED' ||
          message.event === 'INCIDENT_ASSIGNMENT_CHANGED'
        ) {
          void refreshIncidents();
        }
      },
    }).catch(() => {
      if (!abortController.signal.aborted) {
        setHasEventStreamError(true);
      }
    });

    return () => abortController.abort();
  }, [currentUserAccount.id]);

  useEffect(() => {
    if (pageNumber !== activePage) {
      setPageNumber(activePage);
    }
  }, [activePage, pageNumber]);

  useEffect(() => {
    const intervalId = window.setInterval(() => setNow(new Date()), 30_000);
    return () => window.clearInterval(intervalId);
  }, []);

  const currentUserLabel = currentUserAccount.name;
  const currentTimeLabel = formatKstDateTime(now);

  const listErrorBlock = (
    <div className={styles.emptyStateErrorBlock}>
      <strong className={styles.emptyStateErrorTitle}>사건 목록을 불러오지 못했습니다.</strong>
      <span className={styles.emptyStateErrorDescription}>네트워크 확인 후 재시도해주세요.</span>
      <div className={styles.emptyStateActions}>
        <ActionButton label="새로고침" onClick={() => void refreshIncidents()} disabled={isLoadingIncidents} />
      </div>
    </div>
  );

  return (
    <main className={styles.page}>
      <header className={styles.header}>
        <nav className={styles.productNav} aria-label="사건 목록 메뉴">
          <button type="button" className={styles.brand} onClick={() => window.location.reload()}>
            <SuriMapLogo className={styles.brandMark} size={39} />
            <div>Suri-Map</div>
          </button>
          <button
            type="button"
            className={styles.headerCenterTitle}
            aria-current="page"
            onClick={() => window.location.reload()}
          >
            사건 목록
          </button>
          <div className={styles.meta}>
            <span>
              <b>{currentUserLabel}</b>
            </span>
            <span className={styles.metaDivider} aria-hidden="true" />
            <span>{currentTimeLabel}</span>
            <span className={styles.metaDivider} aria-hidden="true" />
            <button type="button" className={styles.logoutButton} onClick={onOpenLogin}>
              로그아웃
            </button>
          </div>
        </nav>

        <section className={styles.listContextBar} aria-label="사건 목록 요약">
          <div className={styles.listContextMain}>
            <div className={styles.listContextTitle}>
              <strong>운영 사건 목록</strong>
            </div>
          </div>
          <span className={styles.listContextDivider} aria-hidden="true" />
          <div className={styles.listContextMetrics}>
            <div>
              <span className={styles.listContextMetricLabel}>진행 중 사건</span>
              <strong>{activeIncidentCountLabel}</strong>
            </div>
          </div>
          <div className={styles.listContextActions}>
            <ActionButton label="새로고침" onClick={() => void refreshIncidents()} disabled={isLoadingIncidents} />
          </div>
        </section>
      </header>

      <section className={styles.content} aria-label="사건 카드 목록">
        <div className={styles.contentInner}>
          {visibleIncidents.length === 0 ? (
            <div className={styles.emptyState}>
              {hasListError ? (
                listErrorBlock
              ) : isWaitingForFirstCard ? (
                <div
                  role="status"
                  aria-live="polite"
                  aria-label="사건 목록을 불러오는 중입니다."
                  className={styles.loadingState}
                >
                  <span className={styles.loadingSpinner} aria-hidden="true" />
                </div>
              ) : (
                <>
                  <strong>진행 중인 운영 사건이 없습니다.</strong>
                  <span>{incidents.length === 0 ? 'mock 112에서 배정된 사건은 자동으로 반영됩니다.' : ''}</span>
                </>
              )}
            </div>
          ) : (
            <div className={styles.cardGrid}>
              {listQuery.isError ? (
                <div className={styles.listErrorNotice} role="alert">
                  {listErrorBlock}
                </div>
              ) : null}
              {visibleIncidents.map((incident) => (
                <article
                  key={incident.id}
                  className={`${styles.card}${incident.status === '종료됨' ? ` ${styles.cardClosed}` : ''}`}
                >
                  <div className={styles.cardHeader}>
                    <div className={styles.cardIdentity}>
                      <h2 className={styles.cardTitle}>
                        <TruncatedTooltipText value={incident.title} />
                      </h2>
                      <span className={styles.importedBadge}>배정 사건</span>
                    </div>
                    <div className={styles.cardActions}>
                      <StatusBadge
                        status={incident.status}
                        tone={getStatusTone(incident.status)}
                        size="sm"
                        className={styles.cardStatusBadge}
                      />
                      <button
                        type="button"
                        className={styles.boardButton}
                        onClick={(event) => {
                          recordBoardOpenClicked(incident.id, event.timeStamp);
                          onOpenSituationBoard(incident.id, incident.activeOpId);
                        }}
                      >
                        상황판 열기
                      </button>
                    </div>
                  </div>

                  <div className={styles.cardMetaGrid}>
                    <div className={styles.metaRow}>
                      <span>마지막 확인 장소</span>
                      <strong>
                        <TruncatedTooltipText value={incident.lastSeenLocationLabel} />
                      </strong>
                    </div>
                    <div className={styles.metaRow}>
                      <span>마지막 확인 시각</span>
                      <strong>
                        <TruncatedTooltipText value={incident.lastSeenAtLabel} />
                      </strong>
                    </div>
                    <div className={styles.metaRow}>
                      <span>{incident.timeKind}</span>
                      <strong>
                        <TruncatedTooltipText value={incident.timeLabel} />
                      </strong>
                    </div>
                    <div className={styles.metaRow}>
                      <span>상세</span>
                      <strong>
                        <TruncatedTooltipText value={incident.currentPhase} />
                      </strong>
                    </div>
                    <div className={styles.metaRow}>
                      <span>조직</span>
                      <strong>
                        <TruncatedTooltipText value={incident.assignedOrganization} />
                      </strong>
                    </div>
                    <div className={styles.metaRow}>
                      <span>배정</span>
                      <strong>
                        <TruncatedTooltipText value={incident.assignedTeam} />
                      </strong>
                    </div>
                  </div>
                </article>
              ))}
            </div>
          )}

          <footer className={styles.paginationBar} aria-label="사건 목록 페이지 이동">
            <div className={styles.paginationControls}>
              <button
                type="button"
                className={styles.paginationButton}
                onClick={() => setPageNumber((currentPage) => Math.max(1, currentPage - 1))}
                disabled={activePage <= 1}
              >
                이전
              </button>
              <div className={styles.pageNumberGroup} aria-label="페이지 번호">
                {Array.from({ length: totalPages }, (_, index) => index + 1).map((page) => (
                  <button
                    key={page}
                    type="button"
                    className={`${styles.pageNumberButton}${page === activePage ? ` ${styles.pageNumberButtonActive}` : ''}`}
                    aria-current={page === activePage ? 'page' : undefined}
                    onClick={() => setPageNumber(page)}
                  >
                    {page}
                  </button>
                ))}
              </div>
              <button
                type="button"
                className={styles.paginationButton}
                onClick={() => setPageNumber((currentPage) => Math.min(totalPages, currentPage + 1))}
                disabled={activePage >= totalPages}
              >
                다음
              </button>
            </div>

            <div className={styles.paginationSummary}>
              <span>
                전체 <b>{totalIncidentCountLabel}</b>
              </span>
              <span className={styles.toolbarDivider} aria-hidden="true" />
              <span>{displayedIncidentRangeLabel}</span>
            </div>
          </footer>
        </div>
      </section>
    </main>
  );
}
