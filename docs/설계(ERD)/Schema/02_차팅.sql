-- =====================================================================
-- 스키마 — 차팅: 경보·방문·구술·발화·초안
-- 명세: docs/설계(ERD)/정리본/02_차팅.md, ERD: docs/설계(ERD)/ERD/ERD_02_차팅.md
-- 선행: 00_공통.sql (ward). tag_id 의 FK 대상은 미확정
--
-- 설계 문서다. Flyway 마이그레이션이 아니다. 표기는 00_공통.sql 머리말과 같음.
-- 정리본(차팅_1.md)의 Long PK·camelCase 는 V1 규칙에 따라 uuid·snake_case 로 옮김(CH-1)
-- 만들지 않은 것
--   template                 DB 테이블로 둘지 코드·시드로 둘지 미정(CH-20)
--   capture.candidate_tag_ids 별도 테이블 / JSON 컬럼 미정(CH-14)
-- 정리본에 없는 컬럼 (설계 제안)
--   alert·draft 의 updated_at, version. 여러 번 갱신되는 행이라 마지막 갱신 시각과 낙관적 잠금(JPA @Version)을 둔다.
--   두 간호사가 같은 경보를 동시에 확인하거나, 앱과 웹에서 같은 초안을 동시에 고치는 경우를 막는다.
--   updated_at 은 트리거 없이 애플리케이션이 갱신한다(JPA @UpdateTimestamp 등)
-- 이름 주의: alert.type, utterance.text, draft_field.key·value 는 SQL 키워드와 겹친다.
--   PostgreSQL 에서는 그대로 동작한다(비예약어). 정리본의 이름이라 유지하고, 바꿀지는 팀 확인
-- =====================================================================

-- ---------------------------------------------------------------------
-- [참조용 공통 테이블 시작]
--   이 파일만 단독으로 가져올 때(dbdiagram 등) 참조 대상이 있도록 둔 최소 정의. 실제 정의는 00_공통.sql
--   ERD_02_차팅.md 에 표시한 엔티티·컬럼과 같음. 선행 파일을 먼저 실행했으면 IF NOT EXISTS 로 건너뜀. 04_전체.sql 에는 넣지 않음
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS ward (
    id    uuid NOT NULL DEFAULT gen_random_uuid(),
    code  text NOT NULL,
    CONSTRAINT pk_ward PRIMARY KEY (id),
    CONSTRAINT uk_ward_code UNIQUE (code)
);
-- [참조용 공통 테이블 끝]

-- ---------------------------------------------------------------------
-- alert: 경보(낙상·낙상 의심·이상 패턴)
-- ---------------------------------------------------------------------
CREATE TABLE alert (
    id              uuid        NOT NULL DEFAULT gen_random_uuid(),
    event_id        text        NOT NULL,
    type            text        NOT NULL,
    status          text        NOT NULL,
    tag_id          text,        -- 미확정(CH-3): device.code / device.id 참조 / FK 없음
    emr_patient_id  text,
    device_serial   text,
    ward_id         uuid,        -- 수정 요청. NULL 허용은 설계 제안(병동을 알 수 없는 경우)
    room_name       text,        -- 수정 요청: 발생 당시 값 복사(정리본 location 대체)
    bed_no          smallint,    -- 수정 요청: 발생 당시 값 복사
    fall_high_risk  boolean,     -- 수정 요청: 발생 당시 값 복사
    payload         jsonb,
    source          text        NOT NULL,
    occurred_at     timestamptz NOT NULL,
    arrived_at      timestamptz,
    arrived_by      text,
    confirmed_at    timestamptz,
    confirmed_by    text,
    result          text,
    closed_at       timestamptz, -- 미확정(CH-7): CLOSED 전환 기준
    created_at      timestamptz NOT NULL DEFAULT now(),  -- DEFAULT 는 설계 제안
    updated_at      timestamptz NOT NULL DEFAULT now(),  -- 설계 제안
    version         integer     NOT NULL DEFAULT 0,      -- 설계 제안: 낙관적 잠금
    CONSTRAINT pk_alert PRIMARY KEY (id),
    CONSTRAINT fk_alert_ward FOREIGN KEY (ward_id) REFERENCES ward (id),
    CONSTRAINT uk_alert_event_id UNIQUE (event_id)
);
-- 설계 제안: 미처리 경보 목록, 환자 카드, 병동별 경보 목록(환자 미확인 포함, FK 인덱스 겸함)
CREATE INDEX ix_alert_status_occurred ON alert (status, occurred_at);
CREATE INDEX ix_alert_patient_occurred ON alert (emr_patient_id, occurred_at DESC);
CREATE INDEX ix_alert_ward_occurred ON alert (ward_id, occurred_at DESC);

COMMENT ON TABLE  alert                IS '경보. 발생·첫 방문·현장 확인·종료를 한 행에 기록';
COMMENT ON COLUMN alert.event_id       IS '보낸 쪽 이벤트 ID. 중복 방지';
COMMENT ON COLUMN alert.type           IS 'FALL / FALL_SUSPECT / BEHAVIOR';
COMMENT ON COLUMN alert.status         IS 'OPEN → CONFIRMED → CLOSED';
COMMENT ON COLUMN alert.tag_id         IS '환자 태그 코드(예: patient-tag-01). BEHAVIOR 는 없을 수 있음. FK 대상 미확정';
COMMENT ON COLUMN alert.emr_patient_id IS 'EMR 환자 ID. 태그 매핑 실패 시 NULL(환자 미확인 경보)';
COMMENT ON COLUMN alert.device_serial  IS '감지 기기';
COMMENT ON COLUMN alert.ward_id        IS '경보가 난 병동. 환자 미확인 경보도 병동별로 조회';
COMMENT ON COLUMN alert.room_name      IS '발생 당시 병실(EMR roomName, 예: 305호). 환자가 옮겨도 바꾸지 않음';
COMMENT ON COLUMN alert.bed_no         IS '발생 당시 침상 번호(EMR bedNo)';
COMMENT ON COLUMN alert.fall_high_risk IS '발생 당시 낙상 고위험 여부(EMR fallHighRisk). 환자 미확인이면 NULL';
COMMENT ON COLUMN alert.payload        IS '유형별 부가 정보. FALL_SUSPECT 의 키는 docs/설계(ERD)/정리본/03_낙상.md 3.4';
COMMENT ON COLUMN alert.source         IS 'AUTO / MANUAL / REPLAY';
COMMENT ON COLUMN alert.occurred_at    IS '발생 시각(장비 시각)';
COMMENT ON COLUMN alert.arrived_by     IS '첫 방문 간호사 EMR staffId';
COMMENT ON COLUMN alert.confirmed_by   IS '현장 확인 간호사 EMR staffId';
COMMENT ON COLUMN alert.result         IS '낙상 FALL / NOT_FALL, 이상 패턴 CHECKED / NO_ISSUE / ACTION_TAKEN';
COMMENT ON COLUMN alert.created_at     IS '서버 수신 시각';
COMMENT ON COLUMN alert.updated_at     IS '마지막 갱신 시각(도착·확인·종료, 낙상 경보 묶기). 설계 제안';
COMMENT ON COLUMN alert.version        IS '낙관적 잠금 버전. 갱신할 때마다 1 증가. 설계 제안';

-- ---------------------------------------------------------------------
-- visit: 간호사의 환자 방문
-- ---------------------------------------------------------------------
CREATE TABLE visit (
    id              uuid        NOT NULL DEFAULT gen_random_uuid(),
    staff_id        text        NOT NULL,
    tag_id          text        NOT NULL,  -- 미확정(CH-3): FK 대상
    emr_patient_id  text        NOT NULL,
    started_at      timestamptz NOT NULL,
    ended_at        timestamptz,
    end_type        text,                  -- 미확정(CH-11): 값 이름·목록
    source          text        NOT NULL,
    CONSTRAINT pk_visit PRIMARY KEY (id)
);
-- 간호사당 열린 방문 하나 (정리본 제약)
CREATE UNIQUE INDEX uk_visit_open_staff ON visit (staff_id) WHERE ended_at IS NULL;
-- 설계 제안: 마지막 방문 조회(VIS-02)
CREATE INDEX ix_visit_patient_started ON visit (emr_patient_id, started_at DESC);

COMMENT ON TABLE  visit          IS '간호사의 환자 방문';
COMMENT ON COLUMN visit.staff_id IS '방문 간호사 EMR staffId (JWT)';
COMMENT ON COLUMN visit.tag_id   IS '앱이 보낸 환자 태그 코드. FK 대상 미확정';
COMMENT ON COLUMN visit.ended_at IS 'NULL 이면 열린 방문';
COMMENT ON COLUMN visit.end_type IS '수동 종료 / 30분 자동 종료 구분. 값 미확정';
COMMENT ON COLUMN visit.source   IS 'AUTO / MANUAL / REPLAY';

-- ---------------------------------------------------------------------
-- capture: 구술 접수
-- ---------------------------------------------------------------------
CREATE TABLE capture (
    id              uuid        NOT NULL DEFAULT gen_random_uuid(),
    staff_id        text        NOT NULL,
    captured_at     timestamptz NOT NULL,
    template_type   text        NOT NULL,
    -- candidate_tag_ids: 미확정(CH-14). 저장 방식이 정해지면 추가
    alert_id        uuid,
    process_status  text,                  -- 미확정(CH-15): 값·재시도 방식
    created_at      timestamptz NOT NULL DEFAULT now(),  -- DEFAULT 는 설계 제안
    CONSTRAINT pk_capture PRIMARY KEY (id),
    CONSTRAINT fk_capture_alert FOREIGN KEY (alert_id) REFERENCES alert (id)
);
CREATE INDEX ix_capture_alert ON capture (alert_id);  -- 설계 제안: FK 인덱스
COMMENT ON TABLE  capture                IS '구술 접수 한 건';
COMMENT ON COLUMN capture.staff_id       IS '작성자 EMR staffId (JWT)';
COMMENT ON COLUMN capture.template_type  IS 'ROUNDING / FALL_FOLLOWUP';
COMMENT ON COLUMN capture.alert_id       IS '낙상 후처리 대상 경보';
COMMENT ON COLUMN capture.process_status IS 'GPT 처리 실패 상태·재시도. 값 미확정';
COMMENT ON COLUMN capture.created_at     IS '접수 시각';

-- ---------------------------------------------------------------------
-- utterance: 구술의 발화
--   수정 요청: 원문은 수정 불가·보존. 정정은 덮어쓰지 않고 revision 을 올린 새 행으로 쌓음
--   (서비스 계층에서 UPDATE·DELETE 를 막음). 최신 내용은 (capture_id, seq) 별 revision 최댓값
-- ---------------------------------------------------------------------
CREATE TABLE utterance (
    id          uuid    NOT NULL DEFAULT gen_random_uuid(),
    capture_id  uuid    NOT NULL,
    seq         integer NOT NULL,
    speaker     text    NOT NULL,
    text        text    NOT NULL,
    start_sec   integer NOT NULL,
    revision    integer NOT NULL DEFAULT 0,  -- 수정 요청: 0 = 원문, 정정할 때마다 1 증가
    CONSTRAINT pk_utterance PRIMARY KEY (id),
    CONSTRAINT fk_utterance_capture FOREIGN KEY (capture_id) REFERENCES capture (id),
    CONSTRAINT uk_utterance_capture_seq_revision UNIQUE (capture_id, seq, revision)  -- 설계 제안. revision 포함은 수정 요청
);
COMMENT ON TABLE  utterance           IS '구술의 발화 단위. 초안 근거 연결에 사용. 수정 불가·보존, 정정은 새 행';
COMMENT ON COLUMN utterance.seq       IS '발화 순서';
COMMENT ON COLUMN utterance.speaker   IS 'NURSE / PATIENT / OTHER';
COMMENT ON COLUMN utterance.start_sec IS '구술 시작 기준 초';
COMMENT ON COLUMN utterance.revision  IS '0 = 원문. 정정본은 같은 capture_id·seq 에 revision 을 올린 새 행';

-- ---------------------------------------------------------------------
-- draft: 간호기록 초안
--   alert_id 에 UK 를 걸지 않음: 정리본의 경보–초안 0..1 표기가 다른 관계와 모순(CH-10)
-- ---------------------------------------------------------------------
CREATE TABLE draft (
    id              uuid        NOT NULL DEFAULT gen_random_uuid(),
    capture_id      uuid        NOT NULL,
    staff_id        text        NOT NULL,
    emr_patient_id  text,
    needs_patient   boolean     NOT NULL,
    template_type   text        NOT NULL,
    status          text        NOT NULL,
    alert_id        uuid,
    location        text,
    external_id     text        NOT NULL,  -- 생성 규칙 미확정(CH-16)
    emr_record_id   text,
    confirmed_at    timestamptz,
    sent_at         timestamptz,           -- 정리본 "(제안)"
    created_at      timestamptz NOT NULL DEFAULT now(),  -- DEFAULT 는 설계 제안
    updated_at      timestamptz NOT NULL DEFAULT now(),  -- 설계 제안
    version         integer     NOT NULL DEFAULT 0,      -- 설계 제안: 낙관적 잠금
    CONSTRAINT pk_draft PRIMARY KEY (id),
    CONSTRAINT fk_draft_capture FOREIGN KEY (capture_id) REFERENCES capture (id),
    CONSTRAINT fk_draft_alert FOREIGN KEY (alert_id) REFERENCES alert (id),
    CONSTRAINT uk_draft_capture UNIQUE (capture_id),
    CONSTRAINT uk_draft_external_id UNIQUE (external_id),                                      -- 설계 제안
    CONSTRAINT ck_draft_patient_before_confirm CHECK (status = 'DRAFT' OR emr_patient_id IS NOT NULL),  -- 설계 제안
    CONSTRAINT ck_draft_sent_has_record CHECK (status <> 'SENT' OR emr_record_id IS NOT NULL)          -- 설계 제안
);
CREATE INDEX ix_draft_alert ON draft (alert_id);  -- 설계 제안: FK 인덱스
COMMENT ON TABLE  draft                IS '간호기록 초안. 구술 1건당 1건';
COMMENT ON COLUMN draft.staff_id       IS '작성자 EMR staffId. 본인만 조회·수정';
COMMENT ON COLUMN draft.emr_patient_id IS '대상 환자. 미지정이면 NULL, 미지정 상태로는 확정 불가';
COMMENT ON COLUMN draft.needs_patient  IS '환자 직접 지정 필요';
COMMENT ON COLUMN draft.template_type  IS 'ROUNDING / FALL_FOLLOWUP. capture 와 같은 값';
COMMENT ON COLUMN draft.status         IS 'DRAFT → CONFIRMED → SENT / SEND_FAILED';
COMMENT ON COLUMN draft.alert_id       IS '낙상 후처리 초안이면 대상 경보';
COMMENT ON COLUMN draft.location       IS '구역명(백엔드 1 POS-04 결과)';
COMMENT ON COLUMN draft.external_id    IS 'EMR 중복 방지 키 (예: DRAFT-88). 재전송 시 같은 값';
COMMENT ON COLUMN draft.emr_record_id  IS 'SENT 일 때 EMR 기록 ID';
COMMENT ON COLUMN draft.confirmed_at   IS '확정 시각. 이후 수정 불가';
COMMENT ON COLUMN draft.sent_at        IS 'EMR 전송 성공 시각';
COMMENT ON COLUMN draft.updated_at     IS '마지막 갱신 시각. 설계 제안';
COMMENT ON COLUMN draft.version        IS '낙관적 잠금 버전. 앱·웹 동시 수정 방지. 설계 제안';

-- ---------------------------------------------------------------------
-- draft_field: 초안의 칸별 값
--   미확정(CH-19): draft 의 JSON 컬럼으로 대신할 수도 있음
-- ---------------------------------------------------------------------
CREATE TABLE draft_field (
    id        uuid NOT NULL DEFAULT gen_random_uuid(),  -- 정리본에 PK 없음. V1 규칙 적용
    draft_id  uuid NOT NULL,
    key       text NOT NULL,
    value     text NOT NULL,
    CONSTRAINT pk_draft_field PRIMARY KEY (id),
    CONSTRAINT fk_draft_field_draft FOREIGN KEY (draft_id) REFERENCES draft (id),
    CONSTRAINT uk_draft_field_draft_key UNIQUE (draft_id, key)  -- 설계 제안
);
COMMENT ON TABLE  draft_field     IS '초안의 칸별 값. 저장 방식 미확정';
COMMENT ON COLUMN draft_field.key IS '칸 키. EMR fields key·템플릿 칸 key 와 같게';
