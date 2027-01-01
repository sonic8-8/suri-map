-- 업무폰에서 보낸 기록 시각을 서버 도착 시각과 따로 저장한다(#137).
-- 기존 행과 상황판에서 고친 마커에는 업무폰 기록 시각이 없으므로 NULL을 허용한다.
ALTER TABLE duty_shift
    ADD COLUMN started_client_ts TIMESTAMPTZ,
    ADD COLUMN ended_client_ts TIMESTAMPTZ;

ALTER TABLE handover_memo
    ADD COLUMN client_ts TIMESTAMPTZ;

-- 마지막 수정이나 삭제의 기록 시각이다. 사진을 첨부하면 updated_at만 바뀌고 이 값은 그대로 남는다.
-- 사진의 기록 시각은 photo.client_ts에 저장된다.
ALTER TABLE marker
    ADD COLUMN updated_client_ts TIMESTAMPTZ;

ALTER TABLE photo
    ADD COLUMN client_ts TIMESTAMPTZ;
