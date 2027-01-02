-- 업무폰 시각 보정을 없앴으므로 값이 저장된 적 없는 열을 지운다(#130).
-- db/migration-test와 함께 쓰는 PostGIS 테스트에서는 migration-test의 idempotency_record에 이 열이 없어 IF EXISTS를 붙인다.
ALTER TABLE idempotency_record
    DROP COLUMN IF EXISTS clock_offset_ms;
