-- 수색 구역의 완료 상태를 없앤다. search_area_history의 COMPLETED는 당시 기록이므로 그대로 둔다.
UPDATE search_area
SET status = 'ACTIVE'
WHERE status = 'COMPLETED';

ALTER TABLE search_area
    DROP CONSTRAINT chk_search_area_status;

ALTER TABLE search_area
    ADD CONSTRAINT chk_search_area_status CHECK (status IN ('ACTIVE', 'CANCELLED'));
