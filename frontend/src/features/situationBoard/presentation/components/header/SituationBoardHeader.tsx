import {
  SuriMapPageHeader,
  type MarkerNotification,
  type SuriMapPageHeaderIncidentContext,
  type SuriMapPageHeaderSyncStatus,
  type SuriMapPageHeaderTabId,
} from '../../../../../shared/ui';

type SituationBoardHeaderProps = {
  activeTab?: SuriMapPageHeaderTabId;
  currentAccountLabel: string;
  incidentContext: SuriMapPageHeaderIncidentContext;
  markerNotificationIndex: number;
  markerNotifications: MarkerNotification[];
  syncStatus?: SuriMapPageHeaderSyncStatus | null;
  timestampLabel: string;
  onCloseMarkerNotifications: () => void;
  onMoveMarkerNotification: (nextIndex: number) => void;
  onOpenIncidentList: () => void;
  onOpenIncidentDetail?: () => void;
  onOpenSituationBoard?: () => void;
  onOpenHandover?: () => void;
  onOpenSearchHistory?: () => void;
  onOpenLogin?: () => void;
};

export function SituationBoardHeader({
  activeTab = 'situationBoard',
  currentAccountLabel,
  incidentContext,
  markerNotificationIndex,
  markerNotifications,
  syncStatus,
  timestampLabel,
  onCloseMarkerNotifications,
  onMoveMarkerNotification,
  onOpenIncidentList,
  onOpenIncidentDetail,
  onOpenSituationBoard,
  onOpenHandover,
  onOpenSearchHistory,
  onOpenLogin,
}: SituationBoardHeaderProps) {
  return (
    <SuriMapPageHeader
      activeTab={activeTab}
      currentAccountLabel={currentAccountLabel}
      incidentContext={incidentContext}
      markerNotificationIndex={markerNotificationIndex}
      markerNotifications={markerNotifications}
      syncStatus={syncStatus}
      timestampLabel={timestampLabel}
      onCloseMarkerNotifications={onCloseMarkerNotifications}
      onMoveMarkerNotification={onMoveMarkerNotification}
      onOpenHandover={onOpenHandover}
      onOpenSearchHistory={onOpenSearchHistory}
      onOpenIncidentDetail={onOpenIncidentDetail}
      onOpenIncidentList={onOpenIncidentList}
      onOpenLogin={onOpenLogin}
      onOpenSituationBoard={onOpenSituationBoard}
    />
  );
}
