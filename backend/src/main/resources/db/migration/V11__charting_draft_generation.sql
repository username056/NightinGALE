-- S15P31C101-594: 누락 회수 상한은 DB에서 제외. 실행 선점 시 다음 시각을 미뤄 재시작도 회수한다.
ALTER TABLE capture
    ADD COLUMN generation_attempt integer NOT NULL DEFAULT 0 CHECK (generation_attempt >= 0),
    ADD COLUMN next_generation_at timestamptz;

ALTER TABLE draft
    ADD COLUMN generation_outcome text,
    ADD COLUMN generation_attempt integer NOT NULL DEFAULT 0 CHECK (generation_attempt >= 0),
    ADD COLUMN next_generation_at timestamptz,
    ADD COLUMN generation_revision integer NOT NULL DEFAULT 0 CHECK (generation_revision >= 0);
ALTER TABLE draft ADD CONSTRAINT ck_draft_generation_outcome CHECK (
    generation_outcome IS NULL OR generation_outcome IN (
        'SUCCEEDED', 'SKIPPED_NO_MATCH', 'UNEXPECTED_ERROR', 'PRIVACY_CONTEXT_UNAVAILABLE',
        'TIMEOUT', 'CONFIG_ERROR', 'RATE_LIMITED', 'UNAVAILABLE', 'INVALID_RESPONSE'));
-- 미확정 자동 입력은 AI 참고본으로만 둔다. 간호사 작성 내용과 확정 본문은 보존한다.
UPDATE draft_field f SET initial_value = COALESCE(f.initial_value, f.value),
                        initial_source = COALESCE(f.initial_source, f.source), value = NULL, source = NULL
 FROM draft d WHERE d.id = f.draft_id AND d.status = 'DRAFT'
   AND f.source IN ('LLM', 'FALLBACK', 'PATIENT_INFO');
CREATE INDEX ix_draft_regeneration ON draft (next_generation_at, id)
 WHERE status = 'DRAFT' AND next_generation_at IS NOT NULL;
