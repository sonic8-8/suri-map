package com.surimap.domain.path;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class SearchPathTest {

    @Test
    void appendAcceptedPointsSetsStartTimeFromFirstPoint() {
        SearchPath path = SearchPath.builder().build();
        GpsPoint first = point("point-1", "2026-04-28T09:00:00+09:00");
        GpsPoint second = point("point-2", "2026-04-28T09:00:05+09:00");

        path.appendAcceptedPoints(List.of(first));
        path.appendAcceptedPoints(List.of(second));

        assertThat(path.getPoints()).containsExactly(first, second);
        assertThat(path.getStartedAt()).isEqualTo(first.getClientTs().toInstant());
    }

    private static GpsPoint point(String pointId, String clientTs) {
        return GpsPoint.builder()
                .pointId(pointId)
                .clientTs(OffsetDateTime.parse(clientTs))
                .lon(BigDecimal.ZERO)
                .lat(BigDecimal.ZERO)
                .speedMps(BigDecimal.ZERO)
                .horizontalAccuracyM(5)
                .build();
    }
}
