package com.surimap.app.service.sync;

import com.surimap.app.service.sync.request.SyncClockServiceRequest;
import com.surimap.app.service.sync.response.SyncClockServiceResponse;
import com.surimap.global.error.BusinessException;
import com.surimap.global.error.ErrorCode;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import org.springframework.stereotype.Service;

@Service
public class AppSyncClockService {

    static final long MAX_ALLOWED_SKEW_MS = 30_000L;

    private final Clock clock;
    private final SyncClockCalibrationRecordStore calibrationRecordStore;

    public AppSyncClockService(
            Clock clock, SyncClockCalibrationRecordStore calibrationRecordStore) {
        this.clock = clock;
        this.calibrationRecordStore = calibrationRecordStore;
    }

    public SyncClockServiceResponse sync(SyncClockServiceRequest request) {
        OffsetDateTime clientTs = OffsetDateTime.parse(request.getClientTs());
        OffsetDateTime serverTs = OffsetDateTime.now(clock);
        long clockOffsetMs = Duration.between(clientTs, serverTs).toMillis();

        if (Math.abs(clockOffsetMs) > MAX_ALLOWED_SKEW_MS) {
            throw new BusinessException(ErrorCode.CLOCK_SKEW_EXCEEDED);
        }

        SyncClockServiceResponse response =
                SyncClockServiceResponse.builder()
                        .clientTs(request.getClientTs())
                        .serverTs(serverTs.toString())
                        .clockOffsetMs(clockOffsetMs)
                        .clockSyncedAt(serverTs.toString())
                        .maxAllowedSkewMs(MAX_ALLOWED_SKEW_MS)
                        .build();
        calibrationRecordStore.record(request.getIncidentId(), response);
        return response;
    }
}
