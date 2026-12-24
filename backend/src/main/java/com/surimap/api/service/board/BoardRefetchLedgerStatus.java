package com.surimap.api.service.board;

public enum BoardRefetchLedgerStatus {
    APPLIED,
    DUPLICATE,
    STALE,
    REFETCH_REQUIRED,
    FAILED_RETRYABLE
}
