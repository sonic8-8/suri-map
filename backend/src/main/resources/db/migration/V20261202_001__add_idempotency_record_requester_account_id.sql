-- 이 migration 전에 저장된 기록에는 처음 요청한 계정이 없으므로 NULL을 허용한다.
ALTER TABLE idempotency_record
    ADD COLUMN IF NOT EXISTS requester_account_id UUID;
