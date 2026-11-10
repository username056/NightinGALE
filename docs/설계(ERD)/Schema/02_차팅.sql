-- =====================================================================
-- 스키마 — 차팅 V3
-- 구현 기준: backend/src/main/resources/db/migration/V6__charting_v3_storage.sql
-- 선행: 00_공통.sql(ward), 기존 마이그레이션의 alert
-- visit은 V15__visit.sql 로 추가됐다(VIS-01).
--
-- 설계 문서다. Flyway 마이그레이션이 아니다.
-- 원본 음성 파일은 RustFS에 두고 audio_asset에는 객체 키와 검증 메타데이터만 저장한다.
-- 템플릿 정의는 애플리케이션 TemplateCatalog에서 관리한다.
-- 보존·삭제 정책이 정해지지 않았으므로 V3 FK에는 ON DELETE CASCADE를 사용하지 않는다.
-- =====================================================================

-- ---------------------------------------------------------------------
-- [참조용 공통 테이블]
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS ward (
    id    uuid NOT NULL DEFAULT gen_random_uuid(),
    code  text NOT NULL,
    CONSTRAINT pk_ward PRIMARY KEY (id),
    CONSTRAINT uk_ward_code UNIQUE (code)
);

-- ---------------------------------------------------------------------
-- alert: 기존 경보 모델. capture.alert_id의 참조 대상
-- ---------------------------------------------------------------------
CREATE TABLE alert (
    id              uuid        NOT NULL DEFAULT gen_random_uuid(),
    event_id        text        NOT NULL,
    type            text        NOT NULL,
    status          text        NOT NULL,
    tag_id          text,
    emr_patient_id  text,
    device_serial   text,
    ward_id         uuid,
    room_name       text,
    bed_no          smallint,
    fall_high_risk  boolean,
    payload         jsonb,
    source          text        NOT NULL,
    occurred_at     timestamptz NOT NULL,
    arrived_at      timestamptz,
    arrived_by      text,
    confirmed_at    timestamptz,
    confirmed_by    text,
    result          text,
    closed_at       timestamptz,
    created_at      timestamptz NOT NULL DEFAULT now(),
    updated_at      timestamptz NOT NULL DEFAULT now(),
    version         integer     NOT NULL DEFAULT 0,
    CONSTRAINT pk_alert PRIMARY KEY (id),
    CONSTRAINT fk_alert_ward FOREIGN KEY (ward_id) REFERENCES ward (id),
    CONSTRAINT uk_alert_event_id UNIQUE (event_id)
);
CREATE INDEX ix_alert_status_occurred ON alert (status, occurred_at);
CREATE INDEX ix_alert_patient_occurred ON alert (emr_patient_id, occurred_at DESC);
CREATE INDEX ix_alert_ward_occurred ON alert (ward_id, occurred_at DESC);

-- ---------------------------------------------------------------------
-- visit: 간호사 환자 방문. V15__visit.sql
--        V3와 직접 FK로 연결하지 않음
-- ---------------------------------------------------------------------
CREATE TABLE visit (
    id              uuid        NOT NULL DEFAULT gen_random_uuid(),
    staff_id        text        NOT NULL,
    nurse_name      text,                  -- V15: visit.changed nurseName (JWT)
    ward_id         text,                  -- V15: 방문 간호사 병동 코드(JWT). 실시간 알림 병동
    tag_id          text        NOT NULL,  -- 미확정(CH-3): FK 대상
    emr_patient_id  text,                  -- V15: 미등록·미연결 태그면 NULL(방문은 열림)
    started_at      timestamptz NOT NULL,
    ended_at        timestamptz,
    end_type        text,                  -- CH-11: REQUESTED(앱 종료 요청) / TIMEOUT(30분 자동 종료)
    source          text        NOT NULL,
    created_at      timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT pk_visit PRIMARY KEY (id),
    CONSTRAINT ck_visit_source CHECK (source IN ('AUTO', 'MANUAL', 'REPLAY')),
    CONSTRAINT ck_visit_end_type CHECK (end_type IS NULL OR end_type IN ('REQUESTED', 'TIMEOUT')),
    CONSTRAINT ck_visit_ended CHECK ((ended_at IS NULL) = (end_type IS NULL)),
    CONSTRAINT ck_visit_range CHECK (ended_at IS NULL OR ended_at >= started_at)
);
-- 같은 간호사·환자의 열린 방문 하나(V15). 라운딩 중 여러 환자 방문은 동시에 열려 있어도 된다
CREATE UNIQUE INDEX uk_visit_open_staff_patient ON visit (staff_id, emr_patient_id) WHERE ended_at IS NULL AND emr_patient_id IS NOT NULL;
CREATE UNIQUE INDEX uk_visit_open_staff_unlinked_tag ON visit (staff_id, tag_id) WHERE ended_at IS NULL AND emr_patient_id IS NULL;
CREATE INDEX ix_visit_patient_started ON visit (emr_patient_id, started_at DESC);

-- ---------------------------------------------------------------------
-- audio_asset: RustFS 원본 음성 객체의 메타데이터
-- ---------------------------------------------------------------------
CREATE TABLE audio_asset (
    id                uuid        NOT NULL DEFAULT gen_random_uuid(),
    owner_staff_id    text        NOT NULL,
    client_upload_id  uuid        NOT NULL,
    object_key        text        NOT NULL,
    mime_type         text        NOT NULL,
    size_bytes        bigint      NOT NULL,
    duration_ms       bigint,
    checksum          varchar(44),
    status            text        NOT NULL,
    created_at        timestamptz NOT NULL DEFAULT now(),
    updated_at        timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT pk_audio_asset PRIMARY KEY (id),
    CONSTRAINT uk_audio_asset_owner_client UNIQUE (owner_staff_id, client_upload_id),
    CONSTRAINT uk_audio_asset_object_key UNIQUE (object_key),
    CONSTRAINT uk_audio_asset_id_owner UNIQUE (id, owner_staff_id),
    CONSTRAINT ck_audio_asset_mime_type CHECK (
        mime_type IN ('audio/mp4', 'audio/mpeg', 'audio/aac', 'audio/ogg', 'audio/webm', 'audio/x-m4a')
    ),
    CONSTRAINT ck_audio_asset_size CHECK (size_bytes > 0 AND size_bytes <= 104857600),
    CONSTRAINT ck_audio_asset_duration CHECK (duration_ms IS NULL OR duration_ms > 0),
    CONSTRAINT ck_audio_asset_checksum CHECK (
        checksum IS NULL OR checksum ~ '^[A-Za-z0-9+/]{43}=$'
    ),
    CONSTRAINT ck_audio_asset_status CHECK (status IN ('UPLOAD_PENDING', 'READY', 'FAILED')),
    CONSTRAINT ck_audio_asset_ready_duration CHECK (status <> 'READY' OR duration_ms IS NOT NULL)
);
CREATE INDEX ix_audio_asset_owner_status ON audio_asset (owner_staff_id, status);

COMMENT ON TABLE audio_asset IS 'RustFS 원본 음성 객체의 소유권·업로드 검증 메타데이터';
COMMENT ON COLUMN audio_asset.owner_staff_id IS 'JWT에서 읽은 EMR staffId. FK 아님';
COMMENT ON COLUMN audio_asset.client_upload_id IS 'Android 업로드 재시도 멱등키';
COMMENT ON COLUMN audio_asset.object_key IS '비공개 RustFS 객체 키. 클라이언트에 직접 노출하지 않음';
COMMENT ON COLUMN audio_asset.checksum IS 'x-amz-checksum-sha256과 같은 표준 base64 SHA-256(44자)';

-- ---------------------------------------------------------------------
-- capture: 한 번의 라운딩 대화 접수
-- ---------------------------------------------------------------------
CREATE TABLE capture (
    id                 uuid        NOT NULL DEFAULT gen_random_uuid(),
    staff_id           text        NOT NULL,
    client_capture_id  uuid        NOT NULL,
    audio_asset_id     uuid        NOT NULL,
    template_type      text        NOT NULL,
    captured_at        timestamptz NOT NULL,
    alert_id           uuid,
    created_at         timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT pk_capture PRIMARY KEY (id),
    CONSTRAINT fk_capture_audio_asset_owner FOREIGN KEY (audio_asset_id, staff_id)
        REFERENCES audio_asset (id, owner_staff_id),
    CONSTRAINT fk_capture_alert FOREIGN KEY (alert_id) REFERENCES alert (id),
    CONSTRAINT uk_capture_staff_client UNIQUE (staff_id, client_capture_id),
    CONSTRAINT uk_capture_audio_asset UNIQUE (audio_asset_id),
    CONSTRAINT ck_capture_template_type CHECK (template_type IN ('ROUNDING', 'FALL_FOLLOWUP'))
);
CREATE INDEX ix_capture_staff_captured ON capture (staff_id, captured_at DESC);
CREATE INDEX ix_capture_alert ON capture (alert_id) WHERE alert_id IS NOT NULL;

COMMENT ON TABLE capture IS '한 번의 라운딩 대화 접수. Android 재시도는 staffId와 clientCaptureId로 식별';
COMMENT ON COLUMN capture.staff_id IS 'JWT에서 읽은 EMR staffId. FK 아님';
COMMENT ON COLUMN capture.audio_asset_id IS '같은 직원이 올린 음성 자산만 연결(복합 FK). READY 여부는 서비스에서 확인';

-- ---------------------------------------------------------------------
-- capture_candidate_tag: Android가 가까운 순서로 보낸 환자 태그 후보
-- ---------------------------------------------------------------------
CREATE TABLE capture_candidate_tag (
    id               uuid    NOT NULL DEFAULT gen_random_uuid(),
    capture_id       uuid    NOT NULL,
    candidate_order  integer NOT NULL,
    tag_id           text    NOT NULL,
    CONSTRAINT pk_capture_candidate_tag PRIMARY KEY (id),
    CONSTRAINT fk_capture_candidate_capture FOREIGN KEY (capture_id) REFERENCES capture (id),
    CONSTRAINT uk_capture_candidate_order UNIQUE (capture_id, candidate_order),
    CONSTRAINT uk_capture_candidate_tag UNIQUE (capture_id, tag_id),
    CONSTRAINT ck_capture_candidate_order CHECK (candidate_order >= 1)
);

COMMENT ON TABLE capture_candidate_tag IS 'Android가 가까운 순서로 보낸 환자 태그 후보';
COMMENT ON COLUMN capture_candidate_tag.tag_id IS 'device.code 형식의 원본 태그 ID. 미등록 태그도 보존하기 위해 FK 아님';

-- ---------------------------------------------------------------------
-- utterance: 원본 음성의 시간순 화자 분리 STT 발화
-- ---------------------------------------------------------------------
CREATE TABLE utterance (
    id             uuid             NOT NULL DEFAULT gen_random_uuid(),
    capture_id     uuid             NOT NULL,
    sequence       integer          NOT NULL,
    speaker_label  text             NOT NULL,
    speaker        text             NOT NULL,
    text           text             NOT NULL,
    start_ms       bigint           NOT NULL,
    end_ms         bigint           NOT NULL,
    confidence     double precision,
    created_at     timestamptz      NOT NULL DEFAULT now(),
    CONSTRAINT pk_utterance PRIMARY KEY (id),
    CONSTRAINT fk_utterance_capture FOREIGN KEY (capture_id) REFERENCES capture (id),
    CONSTRAINT uk_utterance_capture_sequence UNIQUE (capture_id, sequence),
    CONSTRAINT uk_utterance_id_capture UNIQUE (id, capture_id),
    CONSTRAINT ck_utterance_sequence CHECK (sequence >= 1),
    CONSTRAINT ck_utterance_speaker CHECK (speaker IN ('NURSE', 'PATIENT', 'OTHER', 'UNKNOWN')),
    CONSTRAINT ck_utterance_start CHECK (start_ms >= 0),
    CONSTRAINT ck_utterance_range CHECK (end_ms >= start_ms),
    CONSTRAINT ck_utterance_confidence CHECK (confidence IS NULL OR confidence BETWEEN 0.0 AND 1.0)
);

COMMENT ON TABLE utterance IS '원본 음성의 시간순 화자 분리 STT 발화';

-- ---------------------------------------------------------------------
-- draft: GMS가 만들고 간호사가 검토·확정하는 차팅 초안
-- ---------------------------------------------------------------------
CREATE TABLE draft (
    id                    uuid        NOT NULL DEFAULT gen_random_uuid(),
    capture_id            uuid        NOT NULL,
    status                text        NOT NULL,
    emr_patient_id        text,
    patient_match_status  text        NOT NULL,
    patient_match_method  text,
    patient_match_reason  text,
    initial_match_status  text        NOT NULL,
    initial_match_method  text,
    initial_emr_patient_id text,
    confirmed_at          timestamptz,
    confirmed_by          text,
    copied_at             timestamptz,
    copied_by             text,
    created_at            timestamptz NOT NULL DEFAULT now(),
    updated_at            timestamptz NOT NULL DEFAULT now(),
    version               integer     NOT NULL DEFAULT 0,
    CONSTRAINT pk_draft PRIMARY KEY (id),
    CONSTRAINT fk_draft_capture FOREIGN KEY (capture_id) REFERENCES capture (id),
    CONSTRAINT uk_draft_capture UNIQUE (capture_id),
    CONSTRAINT uk_draft_id_capture UNIQUE (id, capture_id),
    -- SENT·SEND_FAILED는 2차 직접 EMR 전송(CONFIRMED → SENT / SEND_FAILED)을 위해 미리 허용해 둔 값이다.
    -- MVP는 DRAFT → CONFIRMED → COPIED만 쓴다. 전송 시각·EMR 기록 ID·실패 사유 컬럼은 전송 작업에서 함께 추가한다.
    CONSTRAINT ck_draft_status CHECK (status IN ('DRAFT', 'CONFIRMED', 'COPIED', 'SENT', 'SEND_FAILED')),
    CONSTRAINT ck_draft_match_status CHECK (patient_match_status IN ('MATCHED', 'REVIEW_REQUIRED')),
    CONSTRAINT ck_draft_match_method CHECK (
        patient_match_method IS NULL
        OR patient_match_method IN ('ACTIVE_VISIT', 'TAG_PROXIMITY', 'ALERT_PATIENT', 'MANUAL')
    ),
    CONSTRAINT ck_draft_patient_match CHECK (
        (patient_match_status = 'REVIEW_REQUIRED' AND emr_patient_id IS NULL AND patient_match_method IS NULL)
        OR
        (patient_match_status = 'MATCHED' AND emr_patient_id IS NOT NULL AND patient_match_method IS NOT NULL)
    ),
    -- 생성 시 자동 매칭 결과. 간호사가 직접 고른 경우(MANUAL)는 들어가지 않는다
    CONSTRAINT ck_draft_initial_match_status CHECK (initial_match_status IN ('MATCHED', 'REVIEW_REQUIRED')),
    CONSTRAINT ck_draft_initial_match CHECK (
        (initial_match_status = 'REVIEW_REQUIRED' AND initial_emr_patient_id IS NULL AND initial_match_method IS NULL)
        OR
        (initial_match_status = 'MATCHED' AND initial_emr_patient_id IS NOT NULL
            AND initial_match_method IN ('ACTIVE_VISIT', 'TAG_PROXIMITY', 'ALERT_PATIENT'))
    ),
    -- 환자가 배정되지 않은 초안은 확정할 수 없다(PATIENT_NOT_ASSIGNED)
    CONSTRAINT ck_draft_confirm_requires_patient CHECK (
        status = 'DRAFT' OR patient_match_status = 'MATCHED'
    ),
    -- DRAFT 이후 상태는 확정 감사 정보를, COPIED는 복사 감사 정보를 반드시 가진다
    CONSTRAINT ck_draft_confirmed_audit CHECK (
        status = 'DRAFT' OR (confirmed_at IS NOT NULL AND confirmed_by IS NOT NULL)
    ),
    CONSTRAINT ck_draft_copied_audit CHECK (
        status <> 'COPIED' OR (copied_at IS NOT NULL AND copied_by IS NOT NULL)
    ),
    CONSTRAINT ck_draft_version CHECK (version >= 0)
);
CREATE INDEX ix_draft_status_updated ON draft (status, updated_at);
CREATE INDEX ix_draft_patient_updated ON draft (emr_patient_id, updated_at DESC)
    WHERE emr_patient_id IS NOT NULL;

COMMENT ON TABLE draft IS 'GMS가 만들고 간호사가 검토·확정하는 차팅 초안';
COMMENT ON COLUMN draft.emr_patient_id IS 'EMR 환자 ID. REVIEW_REQUIRED이면 NULL';
COMMENT ON COLUMN draft.version IS '낙관적 잠금 버전';
COMMENT ON COLUMN draft.initial_match_status IS '초안 생성 시 서버 자동 매칭 상태. 간호사가 환자를 교정해도 바꾸지 않는다(자동 매칭 정확도·확인 필요 비율 지표)';
COMMENT ON COLUMN draft.initial_match_method IS '초안 생성 시 자동 매칭 방법. MANUAL은 들어가지 않는다';
COMMENT ON COLUMN draft.initial_emr_patient_id IS '초안 생성 시 자동 매칭된 EMR 환자 ID. 최종 emr_patient_id와 다르면 간호사가 교정한 것';

-- ---------------------------------------------------------------------
-- draft_field: 템플릿 필드 값
-- ---------------------------------------------------------------------
CREATE TABLE draft_field (
    id          uuid        NOT NULL DEFAULT gen_random_uuid(),
    draft_id    uuid        NOT NULL,
    capture_id  uuid        NOT NULL,
    field_key   text        NOT NULL,
    value       text,
    source      text,
    initial_value  text,
    initial_source text,
    created_at  timestamptz NOT NULL DEFAULT now(),
    updated_at  timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT pk_draft_field PRIMARY KEY (id),
    -- capture_id는 근거 발화가 같은 접수의 것인지 DB에서 확인하려고 draft에서 내려받는다
    CONSTRAINT fk_draft_field_draft FOREIGN KEY (draft_id, capture_id) REFERENCES draft (id, capture_id),
    CONSTRAINT uk_draft_field_id_capture UNIQUE (id, capture_id),
    CONSTRAINT uk_draft_field_key UNIQUE (draft_id, field_key),
    CONSTRAINT ck_draft_field_key CHECK (length(trim(field_key)) > 0),
    CONSTRAINT ck_draft_field_source CHECK (
        source IS NULL OR source IN ('LLM', 'FALLBACK', 'PATIENT_INFO', 'NURSE_EDIT')
    ),
    CONSTRAINT ck_draft_field_value_source CHECK (
        (value IS NULL AND source IS NULL) OR (value IS NOT NULL AND source IS NOT NULL)
    ),
    -- 생성 시 값. 간호사 수정(NURSE_EDIT)은 들어가지 않는다
    CONSTRAINT ck_draft_field_initial_source CHECK (
        initial_source IS NULL OR initial_source IN ('LLM', 'FALLBACK', 'PATIENT_INFO')
    ),
    CONSTRAINT ck_draft_field_initial_value_source CHECK (
        (initial_value IS NULL AND initial_source IS NULL)
        OR (initial_value IS NOT NULL AND initial_source IS NOT NULL)
    )
);

COMMENT ON TABLE draft_field IS '템플릿 필드 값. label·required·순서는 코드의 TemplateCatalog에서 제공';
COMMENT ON COLUMN draft_field.initial_value IS '초안 생성 시 AI·대체 문장·환자 정보로 채운 값. 간호사가 고쳐도 바꾸지 않으며, value와 비교해 AI 초안 수정률을 계산한다';
COMMENT ON COLUMN draft_field.capture_id IS 'draft.capture_id와 같은 값. 근거 발화 복합 FK에 쓴다';
COMMENT ON COLUMN draft_field.initial_source IS '초안 생성 시 값의 출처. NURSE_EDIT는 들어가지 않는다';

-- ---------------------------------------------------------------------
-- draft_field_evidence: 필드 근거 발화와 원본 음성 재생 구간
-- ---------------------------------------------------------------------
CREATE TABLE draft_field_evidence (
    id              uuid   NOT NULL DEFAULT gen_random_uuid(),
    draft_field_id  uuid   NOT NULL,
    capture_id      uuid   NOT NULL,
    utterance_id    uuid   NOT NULL,
    start_ms        bigint NOT NULL,
    end_ms          bigint NOT NULL,
    CONSTRAINT pk_draft_field_evidence PRIMARY KEY (id),
    -- 필드와 근거 발화가 같은 capture에 속해야 한다(다른 접수·다른 환자의 발화 연결 방지)
    CONSTRAINT fk_evidence_draft_field FOREIGN KEY (draft_field_id, capture_id)
        REFERENCES draft_field (id, capture_id),
    CONSTRAINT fk_evidence_utterance FOREIGN KEY (utterance_id, capture_id)
        REFERENCES utterance (id, capture_id),
    CONSTRAINT uk_draft_field_evidence UNIQUE (draft_field_id, utterance_id, start_ms, end_ms),
    CONSTRAINT ck_evidence_start CHECK (start_ms >= 0),
    CONSTRAINT ck_evidence_range CHECK (end_ms >= start_ms)
);
CREATE INDEX ix_evidence_utterance ON draft_field_evidence (utterance_id);

COMMENT ON TABLE draft_field_evidence IS '차팅 필드의 근거 발화와 실제 원본 음성 재생 구간';
COMMENT ON COLUMN draft_field_evidence.capture_id IS '필드와 근거 발화가 같은 접수에 속함을 복합 FK로 보장하기 위한 값';
COMMENT ON COLUMN draft_field_evidence.start_ms IS '재생 구간 시작. 발화 구간 안에 있는지는 DraftFieldEvidence.link에서 확인';
