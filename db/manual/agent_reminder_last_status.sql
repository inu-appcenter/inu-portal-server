-- 에이전트 예약 작업(AGENT_RECIPE) 마지막 실행 결과
ALTER TABLE agent_reminder
    ADD COLUMN last_status VARCHAR(20) NULL,
    ADD COLUMN last_run_at DATETIME NULL;
