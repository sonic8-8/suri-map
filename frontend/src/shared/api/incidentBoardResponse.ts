export type BoardSlotName =
  | 'overall_search_area'
  | 'area'
  | 'path'
  | 'connection_status'
  | 'marker'
  | 'marker_notification'
  | 'op_toggle'
  | 'op_history'
  | 'handover_memo'
  | 'handover_status'
  | 'search_history_summary'
  | 'incident_terminal';

export interface BoardSourceRowCursor {
  readonly id: string;
  readonly status: string;
  readonly version: number;
  readonly sequence: number;
  readonly sourceSpec: string;
  readonly sourceHash: string;
  readonly latestEventId: string;
}

export interface IncidentBoardResponse {
  readonly incidentId: string;
  readonly boardResponseVersion: number;
  readonly serverTs: string;
  readonly activeOpId: string | null;
  readonly selectedOpIds: readonly string[];
  readonly geometryHash: string;
  // 슬롯마다 행의 필드가 다르다. 값은 슬롯을 읽는 코드에서 확인한 뒤 쓴다.
  readonly slots: Partial<Record<BoardSlotName, unknown>>;
  readonly slotSources: Partial<Record<BoardSlotName, readonly BoardSourceRowCursor[]>>;
  readonly sourceVersions: Partial<Record<BoardSlotName, readonly BoardSourceRowCursor[]>>;
  readonly sourceHashes: Partial<Record<BoardSlotName, readonly BoardSourceRowCursor[]>>;
  // 이 응답에 반영된 사건의 마지막 확정 SSE 순번이다. 이 필드가 없는 서버 응답에서는 순번 없이 연결된다.
  readonly lastSseSequence?: number;
}
