package com.surimap.api.service.board;

public interface IncidentBoardSourceRowCollector {

    IncidentBoardSourceRowSnapshot collect(BoardSourceRowContext context);
}
