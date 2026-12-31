package com.surimap.app.service.sync;

import com.surimap.app.service.sync.response.SyncClockServiceResponse;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

@Component
public class SyncClockCalibrationRecordStore {

    private final Map<String, SyncClockServiceResponse> records = new ConcurrentHashMap<>();

    public void record(String incidentId, SyncClockServiceResponse response) {
        records.put(incidentId, response);
    }
}
