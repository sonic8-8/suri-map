import { useState } from 'react';

import { ActionButton, StatusBadge, SuriMapLogo } from '../../../../shared';
import { useIncidentClose } from '../hooks/useIncidentClose';
import styles from './IncidentClosePage.module.css';

type IncidentClosePageProps = {
  incidentId: string;
  onBackToIncidents: () => void;
  onOpenLogin: () => void;
};

export function IncidentClosePage({ incidentId, onBackToIncidents, onOpenLogin }: IncidentClosePageProps) {
  const { viewModel, isLoading, isError, isClosing, closeErrorMessage, clearCloseError, closeIncident } =
    useIncidentClose(incidentId);
  const [isConfirmOpen, setIsConfirmOpen] = useState(false);
  const [confirmText, setConfirmText] = useState('');
  const isClosed = viewModel.status === 'closed';
  const canConfirmClose = confirmText.trim() === viewModel.expectedConfirmText && !isClosing;

  const openConfirm = () => {
    setConfirmText('');
    clearCloseError();
    setIsConfirmOpen(true);
  };

  const closeConfirm = () => {
    setIsConfirmOpen(false);
  };

  const confirmClose = async () => {
    if (!canConfirmClose) return;
    if (await closeIncident()) closeConfirm();
  };

  return (
    <main className={styles.page}>
      <header className={styles.header}>
        <nav className={styles.productNav} aria-label="사건 종료 화면 상단">
          <div className={styles.brand}>
            <SuriMapLogo className={styles.brandMark} size={39} />
            <div>Suri-Map</div>
          </div>
          <div className={styles.headerCenterTitle} aria-current="page">
            사건 종료
          </div>
          <div className={styles.meta}>
            <span>
              운영 채널 <b>WEB</b>
            </span>
            <span className={styles.metaDivider} aria-hidden="true" />
            <span>{viewModel.timestampLabel}</span>
            <span className={styles.metaDivider} aria-hidden="true" />
            <button type="button" className={styles.logoutButton} onClick={onOpenLogin}>
              로그아웃
            </button>
          </div>
        </nav>

        <section className={styles.contextBar} aria-label="사건 종료 컨텍스트">
          <div className={styles.contextMain}>
            <div className={styles.contextTitle}>
              <strong>{isClosed ? '종료 사건 요약' : '사건 종료 확인'}</strong>
              <span>{viewModel.incidentTitle}</span>
            </div>
          </div>
          <span className={styles.contextDivider} aria-hidden="true" />
          <div className={styles.contextMetrics}>
            <div>
              <span>현재 OP</span>
              <strong>{viewModel.currentOperationalPeriodLabel}</strong>
            </div>
            <div>
              <span>현장 인원</span>
              <strong>{viewModel.fieldStaffCountLabel}</strong>
            </div>
            <div>
              <span>마커</span>
              <strong>{viewModel.markerCountLabel}</strong>
            </div>
          </div>
          <div className={styles.contextActions}>
            <ActionButton label="사건 목록" onClick={onBackToIncidents} />
          </div>
        </section>
      </header>

      <section className={styles.content} aria-label="사건 종료 본문">
        <div className={styles.contentInner}>
          {isLoading ? (
            <section className={styles.statePanel} role="status" aria-live="polite">
              사건 정보를 불러오는 중입니다.
            </section>
          ) : isError ? (
            <section className={styles.statePanel} role="alert">
              <strong>사건 정보를 불러오지 못했습니다.</strong>
              <span>새로고침 후 다시 시도하거나 사건 목록으로 돌아가세요.</span>
            </section>
          ) : isClosed ? (
            <section className={styles.tombstonePanel} aria-label="종료 사건 요약">
              <div className={styles.stamp}>종료됨</div>
              <div className={styles.panelHeader}>
                <div>
                  <p className={styles.eyebrow}>비식별 종료 요약</p>
                  <h1>{viewModel.incidentTitle}</h1>
                </div>
                <StatusBadge status={viewModel.statusLabel} tone="closed" size="lg" />
              </div>

              <dl className={styles.summaryGrid}>
                <div>
                  <dt>종료 시각</dt>
                  <dd>{viewModel.closedAtLabel}</dd>
                </div>
                <div>
                  <dt>종료 처리</dt>
                  <dd>WEB 최종 명령</dd>
                </div>
                <div>
                  <dt>OP 이력</dt>
                  <dd>{viewModel.operationalPeriodCountLabel}</dd>
                </div>
                <div>
                  <dt>근무</dt>
                  <dd>-</dd>
                </div>
                <div>
                  <dt>현장 인원</dt>
                  <dd>{viewModel.fieldStaffCountLabel}</dd>
                </div>
                <div>
                  <dt>마커 메타</dt>
                  <dd>{viewModel.markerCountLabel}</dd>
                </div>
              </dl>

              <div className={styles.neutralNotice}>
                종료 사건은 사용자 대상 재오픈 UI를 제공하지 않습니다. 실종자 개인정보, 현장 인원 위치, 경로 좌표,
                실시간 스트림은 종료 사건 요약 화면에서 다시 노출하지 않습니다.
              </div>
            </section>
          ) : viewModel.status === 'active' ? (
            <section className={styles.closePanel} aria-label="사건 종료 확인">
              <div className={styles.panelHeader}>
                <div>
                  <p className={styles.eyebrow}>최종 명령</p>
                  <h1>사건 종료 전 최종 확인</h1>
                </div>
                <StatusBadge status={viewModel.statusLabel} tone="active" size="lg" />
              </div>

              <dl className={styles.summaryGrid}>
                <div>
                  <dt>사건명</dt>
                  <dd>{viewModel.incidentTitle}</dd>
                </div>
                <div>
                  <dt>실종자</dt>
                  <dd>{viewModel.missingPersonLabel}</dd>
                </div>
                <div>
                  <dt>최종 목격 위치</dt>
                  <dd>{viewModel.lastSeenLocationLabel}</dd>
                </div>
                <div>
                  <dt>접수 시각</dt>
                  <dd>{viewModel.openedAtLabel}</dd>
                </div>
                <div>
                  <dt>현재 OP</dt>
                  <dd>{viewModel.currentOperationalPeriodLabel}</dd>
                </div>
                <div>
                  <dt>현장 인원</dt>
                  <dd>{viewModel.fieldStaffCountLabel}</dd>
                </div>
                <div className={styles.wideSummaryItem}>
                  <dt>마커</dt>
                  <dd>{viewModel.markerSummaryLabel}</dd>
                </div>
              </dl>

              {closeErrorMessage ? (
                <div className={styles.errorBanner} role="alert">
                  {closeErrorMessage}
                </div>
              ) : null}

              <div className={styles.warningBox}>
                <strong>사건을 종료하면 다시 진행 상태로 되돌릴 수 없습니다.</strong>
                <span>
                  종료 후 실종자 개인정보, 사진, 현장 인원 위치, 경로 좌표는 파기 절차로 전환되며 사용자 대상 재오픈
                  화면은 제공하지 않습니다.
                </span>
              </div>

              <div className={styles.actionRow}>
                <ActionButton label="취소" variant="secondary" onClick={onBackToIncidents} />
                <ActionButton label="사건 종료" variant="danger" onClick={openConfirm} />
              </div>
            </section>
          ) : null}
        </div>
      </section>

      {isConfirmOpen && viewModel.status === 'active' ? (
        <div className={styles.modalOverlay} role="presentation">
          <section
            className={styles.modal}
            role="dialog"
            aria-modal="true"
            aria-labelledby="incident-close-modal-title"
          >
            <h2 id="incident-close-modal-title">사건 종료 확인</h2>
            <p>
              <b>{viewModel.incidentTitle}</b>을 종료합니다.
              <br />
              계속하려면 확인 문구 <b>{viewModel.expectedConfirmText}</b>을 입력하세요.
            </p>
            <label className={styles.confirmLabel}>
              확인 입력
              <input
                type="text"
                value={confirmText}
                onChange={(event) => setConfirmText(event.target.value)}
                placeholder={viewModel.expectedConfirmText}
                autoFocus
              />
            </label>
            <div className={styles.modalActions}>
              <ActionButton label="취소" variant="secondary" onClick={closeConfirm} />
              <ActionButton
                label={isClosing ? '종료 처리 중' : '종료 확정'}
                variant="danger"
                onClick={confirmClose}
                disabled={!canConfirmClose}
              />
            </div>
          </section>
        </div>
      ) : null}
    </main>
  );
}
