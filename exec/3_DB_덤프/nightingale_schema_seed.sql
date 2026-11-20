--
-- PostgreSQL database dump
--

\restrict riO0E7i9mEqw476jh2VaXeduxLp8E07whigpMGSLXJLB3D2ob1kvpAPrB4uNVTR

-- Dumped from database version 18.6
-- Dumped by pg_dump version 18.6

SET statement_timeout = 0;
SET lock_timeout = 0;
SET idle_in_transaction_session_timeout = 0;
SET transaction_timeout = 0;
SET client_encoding = 'UTF8';
SET standard_conforming_strings = on;
SELECT pg_catalog.set_config('search_path', '', false);
SET check_function_bodies = false;
SET xmloption = content;
SET client_min_messages = warning;
SET row_security = off;

--
-- Name: pgcrypto; Type: EXTENSION; Schema: -; Owner: -
--

CREATE EXTENSION IF NOT EXISTS pgcrypto WITH SCHEMA public;


--
-- Name: EXTENSION pgcrypto; Type: COMMENT; Schema: -; Owner: -
--

COMMENT ON EXTENSION pgcrypto IS 'cryptographic functions';


SET default_tablespace = '';

SET default_table_access_method = heap;

--
-- Name: accel_batch; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.accel_batch (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    device_id uuid NOT NULL,
    boot_id text NOT NULL,
    seq_from bigint NOT NULL,
    seq_to bigint NOT NULL,
    sample_count smallint NOT NULL,
    seq bigint[] NOT NULL,
    t_ms bigint[] NOT NULL,
    ax_g real[] NOT NULL,
    ay_g real[] NOT NULL,
    az_g real[] NOT NULL,
    range_g smallint NOT NULL,
    placement text NOT NULL,
    measured_at timestamp with time zone,
    received_at timestamp with time zone DEFAULT now() NOT NULL,
    gateway_id text,
    source text NOT NULL
);


--
-- Name: TABLE accel_batch; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.accel_batch IS '태그 3축 가속도 원시값. 태그 묶음당 1행';


--
-- Name: COLUMN accel_batch.device_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.accel_batch.device_id IS 'kind = patient_tag 인 장치';


--
-- Name: COLUMN accel_batch.boot_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.accel_batch.boot_id IS '태그 부팅 ID. 재부팅마다 바뀌고 seq 는 다시 시작';


--
-- Name: COLUMN accel_batch.seq_from; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.accel_batch.seq_from IS '이 행 첫 샘플 순번';


--
-- Name: COLUMN accel_batch.seq_to; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.accel_batch.seq_to IS '이 행 마지막 샘플 순번. 중간에 빠진 순번이 있을 수 있다';


--
-- Name: COLUMN accel_batch.seq; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.accel_batch.seq IS '샘플별 순번. 이미 받은 샘플을 다시 받으면 빼고 저장해 빈 순번이 생길 수 있다';


--
-- Name: COLUMN accel_batch.t_ms; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.accel_batch.t_ms IS '샘플별 태그 단조 시각(ms). 계획서 sample_time';


--
-- Name: COLUMN accel_batch.ax_g; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.accel_batch.ax_g IS '샘플별 x축 가속도(g)';


--
-- Name: COLUMN accel_batch.range_g; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.accel_batch.range_g IS '측정 범위(±g)';


--
-- Name: COLUMN accel_batch.placement; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.accel_batch.placement IS '착용 위치 (예: chest_left). 값 목록 미확정(FL-16)';


--
-- Name: COLUMN accel_batch.measured_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.accel_batch.measured_at IS '첫 샘플의 공통 시각. 게이트웨이 시계가 동기화되지 않았으면 NULL(FL-7)';


--
-- Name: COLUMN accel_batch.received_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.accel_batch.received_at IS '서버 수신 시각';


--
-- Name: COLUMN accel_batch.gateway_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.accel_batch.gateway_id IS '보낸 게이트웨이 (예: c33-01)';


--
-- Name: COLUMN accel_batch.source; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.accel_batch.source IS 'AUTO / REPLAY';


--
-- Name: alert; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.alert (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    event_id text NOT NULL,
    type text NOT NULL,
    status text NOT NULL,
    tag_id text,
    emr_patient_id text,
    device_serial text,
    ward_id uuid,
    room_name text,
    bed_no smallint,
    fall_high_risk boolean,
    payload jsonb,
    source text NOT NULL,
    occurred_at timestamp with time zone NOT NULL,
    arrived_at timestamp with time zone,
    arrived_by text,
    confirmed_at timestamp with time zone,
    confirmed_by text,
    result text,
    closed_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    version integer DEFAULT 0 NOT NULL,
    confirm_visit_id uuid,
    CONSTRAINT ck_alert_closed_at CHECK (((status <> 'CLOSED'::text) OR (closed_at IS NOT NULL)))
);


--
-- Name: TABLE alert; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.alert IS '경보. 발생·첫 방문·현장 확인·종료를 한 행에 기록';


--
-- Name: COLUMN alert.event_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.alert.event_id IS '보낸 쪽 이벤트 ID. 중복 방지';


--
-- Name: COLUMN alert.type; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.alert.type IS 'FALL / FALL_SUSPECT / BEHAVIOR';


--
-- Name: COLUMN alert.status; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.alert.status IS 'FALL: OPEN → CONFIRMED(현장 확인) → CLOSED(낙상 후처리 초안 확정). NOT_FALL: OPEN → CLOSED(현장 확인과 함께)';


--
-- Name: COLUMN alert.tag_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.alert.tag_id IS '환자 태그 코드(예: patient-tag-01). BEHAVIOR 는 없을 수 있음';


--
-- Name: COLUMN alert.emr_patient_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.alert.emr_patient_id IS 'EMR 환자 ID. 태그 매핑 실패 시 NULL(환자 미확인 경보)';


--
-- Name: COLUMN alert.device_serial; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.alert.device_serial IS '감지 기기';


--
-- Name: COLUMN alert.ward_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.alert.ward_id IS '경보가 난 병동. 모르는 병동 코드면 NULL';


--
-- Name: COLUMN alert.room_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.alert.room_name IS '발생 당시 병실(EMR roomName, 예: 305호). 환자가 옮겨도 바꾸지 않음';


--
-- Name: COLUMN alert.bed_no; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.alert.bed_no IS '발생 당시 침상 번호(EMR bedNo)';


--
-- Name: COLUMN alert.fall_high_risk; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.alert.fall_high_risk IS '발생 당시 낙상 고위험 여부(EMR fallHighRisk). 환자 미확인이면 NULL';


--
-- Name: COLUMN alert.payload; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.alert.payload IS '유형별 부가 정보. FALL_SUSPECT 의 키는 docs/설계(ERD)/정리본/03_낙상.md 3.4';


--
-- Name: COLUMN alert.source; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.alert.source IS 'AUTO / MANUAL / REPLAY';


--
-- Name: COLUMN alert.occurred_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.alert.occurred_at IS '발생 시각(장비 시각)';


--
-- Name: COLUMN alert.arrived_by; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.alert.arrived_by IS '첫 방문 간호사 EMR staffId';


--
-- Name: COLUMN alert.confirmed_by; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.alert.confirmed_by IS '현장 확인 간호사 EMR staffId';


--
-- Name: COLUMN alert.result; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.alert.result IS '낙상 FALL / NOT_FALL, 이상 패턴 CHECKED / NO_ISSUE / ACTION_TAKEN';


--
-- Name: COLUMN alert.closed_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.alert.closed_at IS '종료 시각. CLOSED 면 반드시 있음. NOT_FALL 은 confirmed_at 과 같음';


--
-- Name: COLUMN alert.created_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.alert.created_at IS '서버 수신 시각';


--
-- Name: COLUMN alert.updated_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.alert.updated_at IS '마지막 갱신 시각(도착·확인·종료, 낙상 경보 묶기)';


--
-- Name: COLUMN alert.version; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.alert.version IS '낙관적 잠금 버전. 갱신할 때마다 1 증가';


--
-- Name: COLUMN alert.confirm_visit_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.alert.confirm_visit_id IS '현장 확인 간호사의 방문(경보 발생~확인 사이에 그 환자 곁). NULL 이면 도착 기록 없이 확인';


--
-- Name: audio_asset; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.audio_asset (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    owner_staff_id text NOT NULL,
    client_upload_id uuid NOT NULL,
    object_key text NOT NULL,
    mime_type text NOT NULL,
    size_bytes bigint NOT NULL,
    duration_ms bigint,
    checksum character varying(44),
    status text NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    deleted_by text,
    object_deleted_at timestamp with time zone,
    CONSTRAINT ck_audio_asset_checksum CHECK (((checksum IS NULL) OR ((checksum)::text ~ '^[A-Za-z0-9+/]{43}=$'::text))),
    CONSTRAINT ck_audio_asset_deleted_audit CHECK (((status <> 'DELETED'::text) OR ((deleted_at IS NOT NULL) AND (deleted_by IS NOT NULL)))),
    CONSTRAINT ck_audio_asset_duration CHECK (((duration_ms IS NULL) OR (duration_ms > 0))),
    CONSTRAINT ck_audio_asset_mime_type CHECK ((mime_type = ANY (ARRAY['audio/mp4'::text, 'audio/mpeg'::text, 'audio/aac'::text, 'audio/ogg'::text, 'audio/webm'::text, 'audio/x-m4a'::text]))),
    CONSTRAINT ck_audio_asset_object_deleted CHECK (((object_deleted_at IS NULL) OR (status = 'DELETED'::text))),
    CONSTRAINT ck_audio_asset_ready_duration CHECK (((status <> 'READY'::text) OR (duration_ms IS NOT NULL))),
    CONSTRAINT ck_audio_asset_size CHECK (((size_bytes > 0) AND (size_bytes <= 104857600))),
    CONSTRAINT ck_audio_asset_status CHECK ((status = ANY (ARRAY['UPLOAD_PENDING'::text, 'READY'::text, 'FAILED'::text, 'DELETED'::text])))
);


--
-- Name: TABLE audio_asset; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.audio_asset IS 'RustFS 원본 음성 객체의 소유권·업로드 검증 메타데이터';


--
-- Name: COLUMN audio_asset.owner_staff_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.audio_asset.owner_staff_id IS 'JWT에서 읽은 EMR staffId. FK 아님';


--
-- Name: COLUMN audio_asset.client_upload_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.audio_asset.client_upload_id IS 'Android 업로드 재시도 멱등키';


--
-- Name: COLUMN audio_asset.object_key; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.audio_asset.object_key IS '비공개 RustFS 객체 키. 클라이언트에 직접 노출하지 않음';


--
-- Name: COLUMN audio_asset.checksum; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.audio_asset.checksum IS 'x-amz-checksum-sha256과 같은 표준 base64 SHA-256(44자). V7 이후 필수';


--
-- Name: COLUMN audio_asset.deleted_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.audio_asset.deleted_at IS '확정 전 초안을 폐기해 음성 자산을 논리 삭제한 시각';


--
-- Name: COLUMN audio_asset.deleted_by; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.audio_asset.deleted_by IS '초안을 폐기한 간호사 staffId';


--
-- Name: COLUMN audio_asset.object_deleted_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.audio_asset.object_deleted_at IS 'RustFS 객체 삭제를 확인한 시각. NULL이면 회수 대상';


--
-- Name: behavior_finding; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.behavior_finding (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    emr_patient_id text NOT NULL,
    device_id uuid NOT NULL,
    day date NOT NULL,
    item text NOT NULL,
    level text NOT NULL,
    baseline_mean numeric,
    baseline_sd numeric,
    baseline_days smallint,
    current_value numeric NOT NULL,
    unit text NOT NULL,
    cum7 numeric,
    started_on date NOT NULL,
    days smallint NOT NULL,
    quality text NOT NULL,
    rules text[] NOT NULL,
    evidence jsonb,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_behavior_finding_item CHECK ((item = ANY (ARRAY['gait_speed'::text, 'activity_range'::text]))),
    CONSTRAINT ck_behavior_finding_level CHECK ((level = ANY (ARRAY['watch'::text, 'change'::text, 'recovered'::text])))
);


--
-- Name: TABLE behavior_finding; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.behavior_finding IS '하루 판정 결과. 같은 환자·항목은 하루 1건';


--
-- Name: COLUMN behavior_finding.item; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.behavior_finding.item IS 'gait_speed(보행 속도) / activity_range(활동 반경·이동 거리)';


--
-- Name: COLUMN behavior_finding.level; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.behavior_finding.level IS 'watch(주의) / change(변화, 경보) / recovered(기준선 안으로 복귀)';


--
-- Name: COLUMN behavior_finding.baseline_mean; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.behavior_finding.baseline_mean IS '직전 14일(ok 인 날) 평균';


--
-- Name: COLUMN behavior_finding.baseline_sd; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.behavior_finding.baseline_sd IS '직전 14일 표준편차(하한 적용)';


--
-- Name: COLUMN behavior_finding.baseline_days; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.behavior_finding.baseline_days IS '기준선에 쓴 날 수(7 미만이면 판정 안 함)';


--
-- Name: COLUMN behavior_finding.current_value; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.behavior_finding.current_value IS '당일 값. gait_speed 는 m/s, activity_range 는 하루 이동 거리 m';


--
-- Name: COLUMN behavior_finding.cum7; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.behavior_finding.cum7 IS '최근 7일 누적 변화(첫날 − 마지막날). gait_speed 만';


--
-- Name: COLUMN behavior_finding.started_on; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.behavior_finding.started_on IS '변화가 시작된 날(CUSUM 변화점 또는 처음 걸린 날)';


--
-- Name: COLUMN behavior_finding.days; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.behavior_finding.days IS '시작일부터 며칠째인지';


--
-- Name: COLUMN behavior_finding.rules; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.behavior_finding.rules IS '걸린 규칙. R1 급변 / R2 누적 / R3 추세 / R4 절대';


--
-- Name: COLUMN behavior_finding.evidence; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.behavior_finding.evidence IS '판정 근거(최근 값·기준선). 경보 카드와 환자 화면이 보여 줌';


--
-- Name: capture; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.capture (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    staff_id text NOT NULL,
    client_capture_id uuid NOT NULL,
    audio_asset_id uuid NOT NULL,
    template_type text NOT NULL,
    captured_at timestamp with time zone NOT NULL,
    alert_id uuid,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    ward_id text,
    generation_attempt integer DEFAULT 0 NOT NULL,
    next_generation_at timestamp with time zone,
    CONSTRAINT capture_generation_attempt_check CHECK ((generation_attempt >= 0)),
    CONSTRAINT ck_capture_template_type CHECK ((template_type = ANY (ARRAY['ROUNDING'::text, 'FALL_FOLLOWUP'::text])))
);


--
-- Name: TABLE capture; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.capture IS '한 번의 라운딩 대화 접수. Android 재시도는 staffId와 clientCaptureId로 식별';


--
-- Name: COLUMN capture.staff_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.capture.staff_id IS 'JWT에서 읽은 EMR staffId. FK 아님';


--
-- Name: COLUMN capture.audio_asset_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.capture.audio_asset_id IS '같은 직원이 올린 음성 자산만 연결(복합 FK). READY 여부는 서비스에서 확인';


--
-- Name: capture_candidate_tag; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.capture_candidate_tag (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    capture_id uuid NOT NULL,
    candidate_order integer NOT NULL,
    tag_id text NOT NULL,
    CONSTRAINT ck_capture_candidate_order CHECK ((candidate_order >= 1))
);


--
-- Name: TABLE capture_candidate_tag; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.capture_candidate_tag IS 'Android가 가까운 순서로 보낸 환자 태그 후보';


--
-- Name: COLUMN capture_candidate_tag.tag_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.capture_candidate_tag.tag_id IS 'device.code 형식의 원본 태그 ID. 미등록 태그도 보존하기 위해 FK 아님';


--
-- Name: daily_mobility; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.daily_mobility (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    device_id uuid NOT NULL,
    emr_patient_id text,
    day date NOT NULL,
    gait_speed_mps numeric,
    gait_speed_cv numeric,
    n_gait_segments integer DEFAULT 0 NOT NULL,
    sustained_walk_m numeric,
    total_distance_m numeric,
    radius_m numeric,
    zones_visited integer,
    valid_min integer DEFAULT 0 NOT NULL,
    quality text NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_daily_mobility_quality CHECK ((quality = ANY (ARRAY['ok'::text, 'insufficient'::text])))
);


--
-- Name: TABLE daily_mobility; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.daily_mobility IS '환자 태그의 하루 이동 지표. 02:00 에 전날 position_log 를 집계. 영구 보관';


--
-- Name: COLUMN daily_mobility.emr_patient_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.daily_mobility.emr_patient_id IS '집계 시점(그날 정오)에 태그에 연결돼 있던 환자. 없으면 NULL(판정 안 함)';


--
-- Name: COLUMN daily_mobility.day; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.daily_mobility.day IS '집계한 날(Asia/Seoul)';


--
-- Name: COLUMN daily_mobility.gait_speed_mps; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.daily_mobility.gait_speed_mps IS '직선 이동 구간(길이 3 m 이상, 직진도 0.9 이상) 속도의 중앙값. 구간 10개 미만이면 NULL';


--
-- Name: COLUMN daily_mobility.gait_speed_cv; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.daily_mobility.gait_speed_cv IS '같은 구간 속도의 변동계수(표준편차 / 평균)';


--
-- Name: COLUMN daily_mobility.n_gait_segments; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.daily_mobility.n_gait_segments IS '속도 계산에 쓴 직선 이동 구간 수';


--
-- Name: COLUMN daily_mobility.sustained_walk_m; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.daily_mobility.sustained_walk_m IS '멈춤 없이 걸은 최대 길이(m)';


--
-- Name: COLUMN daily_mobility.total_distance_m; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.daily_mobility.total_distance_m IS '이동 구간 길이 합(m). 정지 중 지터는 세지 않음';


--
-- Name: COLUMN daily_mobility.radius_m; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.daily_mobility.radius_m IS '회전 반경(m). 1 Hz 위치의 평균점에서 떨어진 거리의 RMS';


--
-- Name: COLUMN daily_mobility.zones_visited; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.daily_mobility.zones_visited IS '그날 머문 구역 종류 수';


--
-- Name: COLUMN daily_mobility.valid_min; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.daily_mobility.valid_min IS '위치가 있는 분 수. 240분 미만이면 insufficient';


--
-- Name: COLUMN daily_mobility.quality; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.daily_mobility.quality IS 'ok / insufficient. insufficient 인 날은 기준선·판정에서 뺌';


--
-- Name: device; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.device (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    code text NOT NULL,
    kind text NOT NULL,
    board text,
    uwb_addr text,
    ward_id uuid,
    staff_id text,
    ref_height_m numeric,
    battery_pct smallint,
    last_seen_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);


--
-- Name: TABLE device; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.device IS '장치(환자 태그·간호사 폰·앵커)';


--
-- Name: COLUMN device.code; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.device.code IS '팀 공통 논리 ID (예: patient-tag-01, anchor-A, nurse1). UWB 계약의 target_id·producer_id';


--
-- Name: COLUMN device.kind; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.device.kind IS 'patient_tag / nurse_phone / anchor (위치추적 정리본). 값 표기 미확정(CM-7)';


--
-- Name: COLUMN device.board; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.device.board IS 'c33_shield / stella / phone';


--
-- Name: COLUMN device.uwb_addr; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.device.uwb_addr IS '현재 UWB 주소. 폰은 세션마다 바뀔 수 있어 식별에 쓰지 않음';


--
-- Name: COLUMN device.staff_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.device.staff_id IS 'nurse_phone 일 때 EMR staffId (예: N-001). FK 아님';


--
-- Name: COLUMN device.ref_height_m; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.device.ref_height_m IS '미확정(D7). 대상 기준 높이(m)';


--
-- Name: COLUMN device.battery_pct; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.device.battery_pct IS '배터리(%)';


--
-- Name: COLUMN device.last_seen_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.device.last_seen_at IS '마지막 수신 시각. 같은 행에 쓰기가 몰리지 않게 몇 초 간격으로만 갱신';


--
-- Name: draft; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.draft (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    capture_id uuid NOT NULL,
    status text NOT NULL,
    emr_patient_id text,
    patient_match_status text NOT NULL,
    patient_match_method text,
    patient_match_reason text,
    initial_match_status text NOT NULL,
    initial_match_method text,
    initial_emr_patient_id text,
    confirmed_at timestamp with time zone,
    confirmed_by text,
    copied_at timestamp with time zone,
    copied_by text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    version integer DEFAULT 0 NOT NULL,
    send_attempt integer DEFAULT 0 NOT NULL,
    prepare_attempt integer DEFAULT 0 NOT NULL,
    send_uncertain boolean DEFAULT false NOT NULL,
    sending_started_at timestamp with time zone,
    next_send_at timestamp with time zone,
    next_prepare_at timestamp with time zone,
    sent_at timestamp with time zone,
    emr_record_id text,
    send_error text,
    resend_requested_at timestamp with time zone,
    resend_requested_by text,
    generation_outcome text,
    generation_attempt integer DEFAULT 0 NOT NULL,
    next_generation_at timestamp with time zone,
    generation_revision integer DEFAULT 0 NOT NULL,
    CONSTRAINT ck_draft_confirm_requires_patient CHECK (((status = 'DRAFT'::text) OR (patient_match_status = 'MATCHED'::text))),
    CONSTRAINT ck_draft_confirmed_audit CHECK (((status = 'DRAFT'::text) OR ((confirmed_at IS NOT NULL) AND (confirmed_by IS NOT NULL)))),
    CONSTRAINT ck_draft_copied_audit CHECK (((status <> 'COPIED'::text) OR ((copied_at IS NOT NULL) AND (copied_by IS NOT NULL)))),
    CONSTRAINT ck_draft_copy_requires_certain CHECK (((status <> ALL (ARRAY['SEND_FAILED'::text, 'COPIED'::text])) OR (send_uncertain = false))),
    CONSTRAINT ck_draft_generation_outcome CHECK (((generation_outcome IS NULL) OR (generation_outcome = ANY (ARRAY['SUCCEEDED'::text, 'SKIPPED_NO_MATCH'::text, 'UNEXPECTED_ERROR'::text, 'PRIVACY_CONTEXT_UNAVAILABLE'::text, 'TIMEOUT'::text, 'CONFIG_ERROR'::text, 'RATE_LIMITED'::text, 'UNAVAILABLE'::text, 'INVALID_RESPONSE'::text])))),
    CONSTRAINT ck_draft_initial_match CHECK ((((initial_match_status = 'REVIEW_REQUIRED'::text) AND (initial_emr_patient_id IS NULL) AND (initial_match_method IS NULL)) OR ((initial_match_status = 'MATCHED'::text) AND (initial_emr_patient_id IS NOT NULL) AND (initial_match_method = ANY (ARRAY['ACTIVE_VISIT'::text, 'TAG_PROXIMITY'::text, 'ALERT_PATIENT'::text]))))),
    CONSTRAINT ck_draft_initial_match_status CHECK ((initial_match_status = ANY (ARRAY['MATCHED'::text, 'REVIEW_REQUIRED'::text]))),
    CONSTRAINT ck_draft_match_method CHECK (((patient_match_method IS NULL) OR (patient_match_method = ANY (ARRAY['ACTIVE_VISIT'::text, 'TAG_PROXIMITY'::text, 'ALERT_PATIENT'::text, 'MANUAL'::text])))),
    CONSTRAINT ck_draft_match_status CHECK ((patient_match_status = ANY (ARRAY['MATCHED'::text, 'REVIEW_REQUIRED'::text]))),
    CONSTRAINT ck_draft_patient_match CHECK ((((patient_match_status = 'REVIEW_REQUIRED'::text) AND (emr_patient_id IS NULL) AND (patient_match_method IS NULL)) OR ((patient_match_status = 'MATCHED'::text) AND (emr_patient_id IS NOT NULL) AND (patient_match_method IS NOT NULL)))),
    CONSTRAINT ck_draft_prepare_attempt CHECK ((prepare_attempt >= 0)),
    CONSTRAINT ck_draft_resend_pending CHECK (((resend_requested_at IS NULL) OR (status = 'SEND_UNKNOWN'::text))),
    CONSTRAINT ck_draft_resend_requester CHECK (((resend_requested_at IS NULL) OR (resend_requested_by IS NOT NULL))),
    CONSTRAINT ck_draft_send_attempt CHECK ((send_attempt >= 0)),
    CONSTRAINT ck_draft_send_failure_error CHECK (((status <> ALL (ARRAY['SEND_FAILED'::text, 'SEND_UNKNOWN'::text])) OR (send_error IS NOT NULL))),
    CONSTRAINT ck_draft_sending_started CHECK (((status <> 'SENDING'::text) OR (sending_started_at IS NOT NULL))),
    CONSTRAINT ck_draft_sent_audit CHECK (((status <> 'SENT'::text) OR ((sent_at IS NOT NULL) AND (emr_record_id IS NOT NULL)))),
    CONSTRAINT ck_draft_status CHECK ((status = ANY (ARRAY['DRAFT'::text, 'CONFIRMED'::text, 'SENDING'::text, 'SENT'::text, 'SEND_FAILED'::text, 'SEND_UNKNOWN'::text, 'COPIED'::text]))),
    CONSTRAINT ck_draft_version CHECK ((version >= 0)),
    CONSTRAINT draft_generation_attempt_check CHECK ((generation_attempt >= 0)),
    CONSTRAINT draft_generation_revision_check CHECK ((generation_revision >= 0))
);


--
-- Name: TABLE draft; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.draft IS 'GMS가 만들고 간호사가 검토·확정하는 차팅 초안';


--
-- Name: COLUMN draft.status; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.draft.status IS 'DRAFT → CONFIRMED → SENDING → SENT/SEND_FAILED/SEND_UNKNOWN, SEND_FAILED → COPIED';


--
-- Name: COLUMN draft.emr_patient_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.draft.emr_patient_id IS 'EMR 환자 ID. REVIEW_REQUIRED이면 NULL';


--
-- Name: COLUMN draft.initial_match_status; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.draft.initial_match_status IS '초안 생성 시 서버 자동 매칭 상태. 간호사가 환자를 교정해도 바꾸지 않는다(자동 매칭 정확도·확인 필요 비율 지표)';


--
-- Name: COLUMN draft.initial_match_method; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.draft.initial_match_method IS '초안 생성 시 자동 매칭 방법. MANUAL은 들어가지 않는다';


--
-- Name: COLUMN draft.initial_emr_patient_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.draft.initial_emr_patient_id IS '초안 생성 시 자동 매칭된 EMR 환자 ID. 최종 emr_patient_id와 다르면 간호사가 교정한 것';


--
-- Name: COLUMN draft.version; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.draft.version IS '낙관적 잠금 버전';


--
-- Name: draft_field; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.draft_field (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    draft_id uuid NOT NULL,
    capture_id uuid NOT NULL,
    field_key text NOT NULL,
    value text,
    source text,
    initial_value text,
    initial_source text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_draft_field_initial_source CHECK (((initial_source IS NULL) OR (initial_source = ANY (ARRAY['LLM'::text, 'FALLBACK'::text, 'PATIENT_INFO'::text])))),
    CONSTRAINT ck_draft_field_initial_value_source CHECK ((((initial_value IS NULL) AND (initial_source IS NULL)) OR ((initial_value IS NOT NULL) AND (initial_source IS NOT NULL)))),
    CONSTRAINT ck_draft_field_key CHECK ((length(TRIM(BOTH FROM field_key)) > 0)),
    CONSTRAINT ck_draft_field_source CHECK (((source IS NULL) OR (source = ANY (ARRAY['LLM'::text, 'FALLBACK'::text, 'PATIENT_INFO'::text, 'NURSE_EDIT'::text])))),
    CONSTRAINT ck_draft_field_value_source CHECK ((((value IS NULL) AND (source IS NULL)) OR ((value IS NOT NULL) AND (source IS NOT NULL))))
);


--
-- Name: TABLE draft_field; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.draft_field IS '템플릿 필드 값. label·required·순서는 코드의 TemplateCatalog에서 제공';


--
-- Name: COLUMN draft_field.capture_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.draft_field.capture_id IS 'draft.capture_id와 같은 값. 근거 발화 복합 FK에 쓴다';


--
-- Name: COLUMN draft_field.initial_value; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.draft_field.initial_value IS '초안 생성 시 AI·대체 문장·환자 정보로 채운 값. 간호사가 고쳐도 바꾸지 않으며, value와 비교해 AI 초안 수정률을 계산한다';


--
-- Name: COLUMN draft_field.initial_source; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.draft_field.initial_source IS '초안 생성 시 값의 출처. NURSE_EDIT는 들어가지 않는다';


--
-- Name: draft_field_evidence; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.draft_field_evidence (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    draft_field_id uuid NOT NULL,
    capture_id uuid NOT NULL,
    utterance_id uuid NOT NULL,
    start_ms bigint NOT NULL,
    end_ms bigint NOT NULL,
    CONSTRAINT ck_evidence_range CHECK ((end_ms >= start_ms)),
    CONSTRAINT ck_evidence_start CHECK ((start_ms >= 0))
);


--
-- Name: TABLE draft_field_evidence; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.draft_field_evidence IS '차팅 필드의 근거 발화와 실제 원본 음성 재생 구간';


--
-- Name: COLUMN draft_field_evidence.capture_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.draft_field_evidence.capture_id IS '필드와 근거 발화가 같은 접수에 속함을 복합 FK로 보장하기 위한 값';


--
-- Name: COLUMN draft_field_evidence.start_ms; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.draft_field_evidence.start_ms IS '재생 구간 시작. 발화 구간 안에 있는지는 DraftFieldEvidence.link에서 확인';


--
-- Name: layout_version; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.layout_version (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    ward_id uuid NOT NULL,
    version text NOT NULL,
    bounds_min_x_m double precision NOT NULL,
    bounds_min_y_m double precision NOT NULL,
    bounds_max_x_m double precision NOT NULL,
    bounds_max_y_m double precision NOT NULL,
    extras jsonb NOT NULL,
    active boolean NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);


--
-- Name: TABLE layout_version; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.layout_version IS '병동 배치 설정 한 벌. 측정·위치에 실리는 config_version. 바꾸면 새 행';


--
-- Name: COLUMN layout_version.version; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.layout_version.version IS 'config_version 문자열 (예: lab-2026-11-09-v4). 전역 유일';


--
-- Name: COLUMN layout_version.extras; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.layout_version.extras IS '평면도·앵커 좌표 변환·앵커 실측·신호 앵커 별칭·앵커·침상·출입문·mmWave·관리자 설정값. 테이블이 정해지면 옮김';


--
-- Name: COLUMN layout_version.active; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.layout_version.active IS '현재 쓰는 버전. 병동당 하나';


--
-- Name: patient_link; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.patient_link (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    emr_patient_id text NOT NULL,
    device_id uuid NOT NULL,
    linked_at timestamp with time zone NOT NULL,
    unlinked_at timestamp with time zone
);


--
-- Name: TABLE patient_link; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.patient_link IS 'EMR 환자 ↔ 환자 태그 연결 이력. 환자 정보는 저장하지 않음';


--
-- Name: COLUMN patient_link.emr_patient_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.patient_link.emr_patient_id IS 'EMR 환자 ID (예: P-0001). FK 아님';


--
-- Name: COLUMN patient_link.unlinked_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.patient_link.unlinked_at IS '연결 종료(태그 교체·퇴원). NULL 이면 활성';


--
-- Name: position_log; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.position_log (
    id bigint NOT NULL,
    device_id uuid NOT NULL,
    measured_at timestamp with time zone NOT NULL,
    x_m real NOT NULL,
    y_m real NOT NULL,
    zone_id text,
    state text NOT NULL,
    source text NOT NULL,
    CONSTRAINT ck_position_log_source CHECK ((source = ANY (ARRAY['AUTO'::text, 'REPLAY'::text]))),
    CONSTRAINT ck_position_log_state CHECK ((state = ANY (ARRAY['valid'::text, 'degraded'::text])))
);


--
-- Name: TABLE position_log; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.position_log IS '환자 태그 위치 이력. 이동 중 1 Hz, 정지 중 10 초에 1개. 30일 뒤 삭제';


--
-- Name: COLUMN position_log.device_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.position_log.device_id IS 'kind = patient_tag 인 장치. 간호사 폰 위치는 저장하지 않음';


--
-- Name: COLUMN position_log.measured_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.position_log.measured_at IS '위치 계산에 쓴 거리를 측정한 시각(UTC)';


--
-- Name: COLUMN position_log.x_m; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.position_log.x_m IS '병동 도면 좌표 x(m)';


--
-- Name: COLUMN position_log.y_m; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.position_log.y_m IS '병동 도면 좌표 y(m)';


--
-- Name: COLUMN position_log.zone_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.position_log.zone_id IS '(x, y)가 들어 있는 구역';


--
-- Name: COLUMN position_log.state; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.position_log.state IS 'valid / degraded. stale·unknown 은 저장하지 않음';


--
-- Name: COLUMN position_log.source; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.position_log.source IS 'AUTO / REPLAY. REPLAY 는 재생·시연 플래그가 켜졌을 때만 집계에 포함';


--
-- Name: position_log_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.position_log_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: position_log_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.position_log_id_seq OWNED BY public.position_log.id;


--
-- Name: route_judgment; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.route_judgment (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    trip_id uuid NOT NULL,
    status text NOT NULL,
    deviation_type text,
    where_text text,
    note text,
    facts jsonb NOT NULL,
    votes smallint DEFAULT 0 NOT NULL,
    votes_different smallint DEFAULT 0 NOT NULL,
    model text,
    with_image boolean DEFAULT false NOT NULL,
    nurse_label text,
    nurse_note text,
    labeled_by text,
    labeled_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_route_judgment_label CHECK (((nurse_label IS NULL) OR (nurse_label = ANY (ARRAY['correct'::text, 'wrong'::text, 'usual'::text])))),
    CONSTRAINT ck_route_judgment_status CHECK ((status = ANY (ARRAY['learning'::text, 'routine'::text, 'same'::text, 'different'::text, 'skipped'::text, 'failed'::text]))),
    CONSTRAINT ck_route_judgment_type CHECK (((deviation_type IS NULL) OR (deviation_type = ANY (ARRAY['new_destination'::text, 'detour'::text, 'back_and_forth'::text, 'unusual_time'::text, 'direction_change'::text]))))
);


--
-- Name: TABLE route_judgment; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.route_judgment IS '이동 한 번의 경로 판정. 이동당 1건';


--
-- Name: COLUMN route_judgment.status; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.route_judgment.status IS 'learning(평소 기록이 모자람) / routine(평소 경로와 같아 GMS 를 부르지 않음) / same(GMS: 다르지 않음) / different(GMS: 평소와 다름, AI 추정) / skipped(GMS 꺼짐·하루 한도 초과) / failed(GMS 호출 실패)';


--
-- Name: COLUMN route_judgment.deviation_type; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.route_judgment.deviation_type IS 'different 일 때만. new_destination / detour / back_and_forth / unusual_time / direction_change';


--
-- Name: COLUMN route_judgment.where_text; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.route_judgment.where_text IS '어디서부터 달라졌는지(GMS 가 쓴 말)';


--
-- Name: COLUMN route_judgment.note; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.route_judgment.note IS '화면에 띄울 한 줄(GMS 가 쓴 말). 진단명은 쓰지 않는다';


--
-- Name: COLUMN route_judgment.facts; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.route_judgment.facts IS '코드가 계산해 GMS 에 준 사실(평소 목적지, 처음 지나는 칸 수, 되돌아온 횟수 등)';


--
-- Name: COLUMN route_judgment.votes; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.route_judgment.votes IS 'GMS 를 부른 횟수 중 형식이 맞는 응답 수';


--
-- Name: COLUMN route_judgment.votes_different; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.route_judgment.votes_different IS '그중 "다르다"고 한 수. 과반이어야 different';


--
-- Name: COLUMN route_judgment.with_image; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.route_judgment.with_image IS '지도 그림을 같이 보냈는지';


--
-- Name: COLUMN route_judgment.nurse_label; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.route_judgment.nurse_label IS '간호사 평가. correct(맞음) / wrong(아님) / usual(원래 그럼). 같은 환자의 다음 판정에 참고로 넣는다';


--
-- Name: route_trip; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.route_trip (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    device_id uuid NOT NULL,
    emr_patient_id text,
    started_at timestamp with time zone NOT NULL,
    ended_at timestamp with time zone NOT NULL,
    time_slot text NOT NULL,
    from_zone text,
    to_zone text,
    zone_seq jsonb NOT NULL,
    length_m real NOT NULL,
    cells jsonb NOT NULL,
    path jsonb NOT NULL,
    source text NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_route_trip_slot CHECK ((time_slot = ANY (ARRAY['day'::text, 'night'::text]))),
    CONSTRAINT ck_route_trip_source CHECK ((source = ANY (ARRAY['AUTO'::text, 'REPLAY'::text])))
);


--
-- Name: TABLE route_trip; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.route_trip IS '환자 태그의 이동 한 번(멈춤 → 이동 → 멈춤). position_log 에서 잘라 만든다';


--
-- Name: COLUMN route_trip.emr_patient_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.route_trip.emr_patient_id IS '이동을 시작한 시각에 태그에 연결돼 있던 환자. 없으면 NULL';


--
-- Name: COLUMN route_trip.time_slot; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.route_trip.time_slot IS 'day / night. 병동 배치 설정의 야간 시간(기본 22:00~06:00)으로 나눈다';


--
-- Name: COLUMN route_trip.from_zone; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.route_trip.from_zone IS '출발 지점의 구역 ID(position_log.zone_id)';


--
-- Name: COLUMN route_trip.to_zone; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.route_trip.to_zone IS '도착 지점의 구역 ID';


--
-- Name: COLUMN route_trip.zone_seq; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.route_trip.zone_seq IS '지나간 구역 ID 순서(연속 중복 제거). ["room-101", "corridor", "toilet"]';


--
-- Name: COLUMN route_trip.length_m; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.route_trip.length_m IS '이동 길이(점 사이 거리 합, m)';


--
-- Name: COLUMN route_trip.cells; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.route_trip.cells IS '지나간 격자 칸 순서(연속 중복 제거). 칸 이름은 "x,y"(기본 1 m 칸의 정수 좌표)';


--
-- Name: COLUMN route_trip.path; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.route_trip.path IS '위치 점 [[x, y], ...] (m, 0.1 단위). 지도 그림을 다시 그릴 때 쓴다';


--
-- Name: COLUMN route_trip.source; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.route_trip.source IS 'AUTO / REPLAY. 점 하나라도 재생·시연 위치면 REPLAY';


--
-- Name: utterance; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.utterance (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    capture_id uuid NOT NULL,
    sequence integer NOT NULL,
    speaker_label text NOT NULL,
    speaker text NOT NULL,
    text text NOT NULL,
    start_ms bigint NOT NULL,
    end_ms bigint NOT NULL,
    confidence double precision,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_utterance_confidence CHECK (((confidence IS NULL) OR ((confidence >= (0.0)::double precision) AND (confidence <= (1.0)::double precision)))),
    CONSTRAINT ck_utterance_range CHECK ((end_ms >= start_ms)),
    CONSTRAINT ck_utterance_sequence CHECK ((sequence >= 1)),
    CONSTRAINT ck_utterance_speaker CHECK ((speaker = ANY (ARRAY['NURSE'::text, 'PATIENT'::text, 'OTHER'::text, 'UNKNOWN'::text]))),
    CONSTRAINT ck_utterance_start CHECK ((start_ms >= 0))
);


--
-- Name: TABLE utterance; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.utterance IS '원본 음성의 시간순 화자 분리 STT 발화';


--
-- Name: visit; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.visit (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    staff_id text NOT NULL,
    nurse_name text,
    ward_id text,
    tag_id text NOT NULL,
    emr_patient_id text,
    started_at timestamp with time zone NOT NULL,
    ended_at timestamp with time zone,
    end_type text,
    source text NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_visit_end_type CHECK (((end_type IS NULL) OR (end_type = ANY (ARRAY['REQUESTED'::text, 'TIMEOUT'::text])))),
    CONSTRAINT ck_visit_ended CHECK (((ended_at IS NULL) = (end_type IS NULL))),
    CONSTRAINT ck_visit_range CHECK (((ended_at IS NULL) OR (ended_at >= started_at))),
    CONSTRAINT ck_visit_source CHECK ((source = ANY (ARRAY['AUTO'::text, 'MANUAL'::text, 'REPLAY'::text])))
);


--
-- Name: TABLE visit; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.visit IS '간호사 환자 방문. 앱 UWB 근접으로 시작·종료';


--
-- Name: COLUMN visit.staff_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.visit.staff_id IS '방문 간호사 EMR staffId(JWT)';


--
-- Name: COLUMN visit.nurse_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.visit.nurse_name IS '방문 간호사 이름(JWT). visit.changed payload 의 nurseName';


--
-- Name: COLUMN visit.ward_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.visit.ward_id IS '방문 간호사 병동 코드(JWT). 실시간 알림을 보낼 병동';


--
-- Name: COLUMN visit.tag_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.visit.tag_id IS '앱이 보낸 환자 태그 코드(device.code)';


--
-- Name: COLUMN visit.emr_patient_id; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.visit.emr_patient_id IS '시작 시각에 태그에 연결돼 있던 환자. 미등록·미연결 태그면 NULL(도착 기록·현장 확인·lastVisits 에서 빠짐)';


--
-- Name: COLUMN visit.ended_at; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.visit.ended_at IS '종료 시각. NULL 이면 열린 방문';


--
-- Name: COLUMN visit.end_type; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.visit.end_type IS 'REQUESTED(앱 종료 요청) / TIMEOUT(30분 자동 종료)';


--
-- Name: COLUMN visit.source; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.visit.source IS 'AUTO / MANUAL / REPLAY';


--
-- Name: ward; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.ward (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    code text NOT NULL,
    name text NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);


--
-- Name: TABLE ward; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.ward IS '병동';


--
-- Name: COLUMN ward.code; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.ward.code IS 'EMR 병동 ID (예: ward-3)';


--
-- Name: zone; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.zone (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    layout_version_id uuid NOT NULL,
    seq integer NOT NULL,
    code text NOT NULL,
    kind text,
    name text,
    room_name text,
    polygon jsonb NOT NULL
);


--
-- Name: TABLE zone; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.zone IS '구역 다각형(입원실·복도·화장실·출입문)';


--
-- Name: COLUMN zone.seq; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.zone.seq IS '등록 순서(0부터). 위치 서버는 앞에서부터 처음 맞는 구역을 쓴다';


--
-- Name: COLUMN zone.code; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.zone.code IS '구역 코드. 위치의 zone_id (예: room-101, corridor)';


--
-- Name: COLUMN zone.kind; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.zone.kind IS 'room / corridor / toilet / exit (대시보드 ZoneKind). 값 확정 전(CM-5)이라 CHECK 없음, NULL 허용';


--
-- Name: COLUMN zone.name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.zone.name IS '표시 이름 (예: 305호). API 의 label';


--
-- Name: COLUMN zone.room_name; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.zone.room_name IS '입원실이면 EMR roomName (예: 305호)';


--
-- Name: COLUMN zone.polygon; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.zone.polygon IS '[[x, y], ...] (m)';


--
-- Name: position_log id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.position_log ALTER COLUMN id SET DEFAULT nextval('public.position_log_id_seq'::regclass);


--
-- Data for Name: accel_batch; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.accel_batch (id, device_id, boot_id, seq_from, seq_to, sample_count, seq, t_ms, ax_g, ay_g, az_g, range_g, placement, measured_at, received_at, gateway_id, source) FROM stdin;
\.


--
-- Data for Name: alert; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.alert (id, event_id, type, status, tag_id, emr_patient_id, device_serial, ward_id, room_name, bed_no, fall_high_risk, payload, source, occurred_at, arrived_at, arrived_by, confirmed_at, confirmed_by, result, closed_at, created_at, updated_at, version, confirm_visit_id) FROM stdin;
\.


--
-- Data for Name: audio_asset; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.audio_asset (id, owner_staff_id, client_upload_id, object_key, mime_type, size_bytes, duration_ms, checksum, status, created_at, updated_at, deleted_at, deleted_by, object_deleted_at) FROM stdin;
\.


--
-- Data for Name: behavior_finding; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.behavior_finding (id, emr_patient_id, device_id, day, item, level, baseline_mean, baseline_sd, baseline_days, current_value, unit, cum7, started_on, days, quality, rules, evidence, created_at, updated_at) FROM stdin;
\.


--
-- Data for Name: capture; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.capture (id, staff_id, client_capture_id, audio_asset_id, template_type, captured_at, alert_id, created_at, ward_id, generation_attempt, next_generation_at) FROM stdin;
\.


--
-- Data for Name: capture_candidate_tag; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.capture_candidate_tag (id, capture_id, candidate_order, tag_id) FROM stdin;
\.


--
-- Data for Name: daily_mobility; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.daily_mobility (id, device_id, emr_patient_id, day, gait_speed_mps, gait_speed_cv, n_gait_segments, sustained_walk_m, total_distance_m, radius_m, zones_visited, valid_min, quality, created_at, updated_at) FROM stdin;
\.


--
-- Data for Name: device; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.device (id, code, kind, board, uwb_addr, ward_id, staff_id, ref_height_m, battery_pct, last_seen_at, created_at) FROM stdin;
ade63447-4d57-4bd7-ade6-ffbfcf041e13	patient-tag-01	patient_tag	stella	\N	e8656689-1e23-4ab3-b461-957a7e8d13a2	\N	\N	\N	\N	2026-11-18 04:23:34.330086+00
156c5187-6e06-45bf-8286-4e82e43b6557	patient-tag-02	patient_tag	stella	\N	e8656689-1e23-4ab3-b461-957a7e8d13a2	\N	\N	\N	\N	2026-11-18 04:23:34.330086+00
afa41bdf-f9cd-4a81-a02c-5e21f8f67b5c	patient-tag-03	patient_tag	stella	\N	e8656689-1e23-4ab3-b461-957a7e8d13a2	\N	\N	\N	\N	2026-11-18 04:23:34.330086+00
\.


--
-- Data for Name: draft; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.draft (id, capture_id, status, emr_patient_id, patient_match_status, patient_match_method, patient_match_reason, initial_match_status, initial_match_method, initial_emr_patient_id, confirmed_at, confirmed_by, copied_at, copied_by, created_at, updated_at, version, send_attempt, prepare_attempt, send_uncertain, sending_started_at, next_send_at, next_prepare_at, sent_at, emr_record_id, send_error, resend_requested_at, resend_requested_by, generation_outcome, generation_attempt, next_generation_at, generation_revision) FROM stdin;
\.


--
-- Data for Name: draft_field; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.draft_field (id, draft_id, capture_id, field_key, value, source, initial_value, initial_source, created_at, updated_at) FROM stdin;
\.


--
-- Data for Name: draft_field_evidence; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.draft_field_evidence (id, draft_field_id, capture_id, utterance_id, start_ms, end_ms) FROM stdin;
\.


--
-- Data for Name: layout_version; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.layout_version (id, ward_id, version, bounds_min_x_m, bounds_min_y_m, bounds_max_x_m, bounds_max_y_m, extras, active, created_at) FROM stdin;
06b3ce57-b7cb-437a-9955-94ed1024f2df	e8656689-1e23-4ab3-b461-957a7e8d13a2	lab-2026-11-09-v4	-4.9	0	19.5	13.6	{"beds": [], "plan": {"walls": [{"a": [-4.9, 0], "b": [19.5, 0], "id": "outer-bottom", "thickness": 0.25}, {"a": [19.5, 0], "b": [19.5, 13.6], "id": "outer-right", "thickness": 0.25}, {"a": [19.5, 13.6], "b": [-4.9, 13.6], "id": "outer-top", "thickness": 0.25}, {"a": [-4.9, 13.6], "b": [-4.9, 0], "id": "outer-left", "thickness": 0.25}, {"a": [0, 0], "b": [0, 8.1], "id": "room303-left", "thickness": 0.25}, {"a": [0, 10.6], "b": [0, 13.6], "id": "staff-left", "thickness": 0.25}, {"a": [14.6, 0], "b": [14.6, 8.1], "id": "room305-right", "thickness": 0.25}, {"a": [7.3, 0], "b": [7.3, 8.1], "id": "room-between", "thickness": 0.15}, {"a": [0, 8.1], "b": [5.9, 8.1], "id": "room303-front-left", "thickness": 0.15}, {"a": [6.8, 8.1], "b": [7.3, 8.1], "id": "room303-front-right", "thickness": 0.15}, {"a": [7.3, 8.1], "b": [13.2, 8.1], "id": "room305-front-left", "thickness": 0.15}, {"a": [14.1, 8.1], "b": [14.6, 8.1], "id": "room305-front-right", "thickness": 0.15}, {"a": [0, 10.6], "b": [9.05, 10.6], "id": "staff-front", "thickness": 0.15}, {"a": [11.35, 10.6], "b": [11.35, 13.6], "id": "block-left", "thickness": 0.15}, {"a": [11.35, 10.6], "b": [19.5, 10.6], "id": "block-bottom", "thickness": 0.15}, {"a": [-4.9, 5.7], "b": [-1.3, 5.7], "id": "stairs-top", "thickness": 0.15}, {"a": [14.6, 8.1], "b": [18.1, 8.1], "id": "toilet-top", "thickness": 0.15}], "solids": [{"id": "block", "polygon": [[11.35, 10.6], [19.5, 10.6], [19.5, 13.6], [11.35, 13.6]]}], "windows": [{"a": [1.55, 0], "b": [5.75, 0], "id": "win-303", "thickness": 0.25}, {"a": [8.85, 0], "b": [13.05, 0], "id": "win-305", "thickness": 0.25}], "openings": [{"a": [5.9, 8.1], "b": [6.8, 8.1], "id": "door-303", "kind": "sliding", "side": -1}, {"a": [13.2, 8.1], "b": [14.1, 8.1], "id": "door-305", "kind": "sliding", "side": -1}, {"a": [9.05, 10.6], "b": [11.35, 10.6], "id": "door-staff", "kind": "double", "side": 1}]}, "doors": [], "walls": [], "anchors": [], "settings": {"nightEnd": "06:00", "bedRadiusM": 1.5, "nightStart": "22:00", "approachRadiusM": 3}, "mapTransform": {"tx": 14.3, "ty": 7.75, "rotDeg": 180}, "mmwaveSensors": [], "signalAnchors": [{"id": "A", "aliases": ["c33-02"]}, {"id": "B", "aliases": []}, {"id": "C", "aliases": []}], "anchorsMeasured": {"A": [0, 0], "B": [4.1, -0.34], "C": [2.8, 7.75]}}	t	2026-11-18 04:23:39.278531+00
\.


--
-- Data for Name: patient_link; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.patient_link (id, emr_patient_id, device_id, linked_at, unlinked_at) FROM stdin;
\.


--
-- Data for Name: position_log; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.position_log (id, device_id, measured_at, x_m, y_m, zone_id, state, source) FROM stdin;
\.


--
-- Data for Name: route_judgment; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.route_judgment (id, trip_id, status, deviation_type, where_text, note, facts, votes, votes_different, model, with_image, nurse_label, nurse_note, labeled_by, labeled_at, created_at) FROM stdin;
\.


--
-- Data for Name: route_trip; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.route_trip (id, device_id, emr_patient_id, started_at, ended_at, time_slot, from_zone, to_zone, zone_seq, length_m, cells, path, source, created_at) FROM stdin;
\.


--
-- Data for Name: utterance; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.utterance (id, capture_id, sequence, speaker_label, speaker, text, start_ms, end_ms, confidence, created_at) FROM stdin;
\.


--
-- Data for Name: visit; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.visit (id, staff_id, nurse_name, ward_id, tag_id, emr_patient_id, started_at, ended_at, end_type, source, created_at) FROM stdin;
\.


--
-- Data for Name: ward; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.ward (id, code, name, created_at) FROM stdin;
e8656689-1e23-4ab3-b461-957a7e8d13a2	ward-3	3병동	2026-11-18 04:23:33.127422+00
35968f87-47d9-4f82-81e8-f608875b8e4b	ward-2	2병동	2026-11-18 04:23:33.127422+00
\.


--
-- Data for Name: zone; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.zone (id, layout_version_id, seq, code, kind, name, room_name, polygon) FROM stdin;
46b0619a-22dd-42f0-8be8-67ae51dde72f	06b3ce57-b7cb-437a-9955-94ed1024f2df	2	corridor	corridor	복도	\N	[[0, 8.1], [19.5, 8.1], [19.5, 10.6], [0, 10.6]]
ae88ca6e-c5b8-4131-8499-1b99a50c5c45	06b3ce57-b7cb-437a-9955-94ed1024f2df	3	staff-only	room	관계자 외 출입 금지	\N	[[0, 10.6], [11.35, 10.6], [11.35, 13.6], [0, 13.6]]
7a905bb0-e2ee-48b6-87cd-838f4aa7631e	06b3ce57-b7cb-437a-9955-94ed1024f2df	4	lounge	corridor	휴게실	\N	[[-4.9, 5.7], [0, 5.7], [0, 13.6], [-4.9, 13.6]]
f57ba224-c926-49bd-b16b-6cd7f0dbed3d	06b3ce57-b7cb-437a-9955-94ed1024f2df	5	stairs	exit	비상계단	\N	[[-4.9, 0], [0, 0], [0, 5.7], [-4.9, 5.7]]
caa12337-9397-4054-a700-f013679743fb	06b3ce57-b7cb-437a-9955-94ed1024f2df	6	toilet	toilet	화장실	\N	[[14.6, 0], [19.5, 0], [19.5, 8.1], [14.6, 8.1]]
eecce7ce-d873-4b12-b17d-279318a039a3	06b3ce57-b7cb-437a-9955-94ed1024f2df	1	room-101	room	221호	221호	[[7.3, 0], [14.6, 0], [14.6, 8.1], [7.3, 8.1]]
10104849-a956-409e-accb-10e602a7d53c	06b3ce57-b7cb-437a-9955-94ed1024f2df	0	room-303	room	222호	222호	[[0, 0], [7.3, 0], [7.3, 8.1], [0, 8.1]]
\.


--
-- Name: position_log_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.position_log_id_seq', 1, false);


--
-- Name: audio_asset ck_audio_asset_checksum_required; Type: CHECK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE public.audio_asset
    ADD CONSTRAINT ck_audio_asset_checksum_required CHECK ((checksum IS NOT NULL)) NOT VALID;


--
-- Name: accel_batch pk_accel_batch; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.accel_batch
    ADD CONSTRAINT pk_accel_batch PRIMARY KEY (id);


--
-- Name: alert pk_alert; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.alert
    ADD CONSTRAINT pk_alert PRIMARY KEY (id);


--
-- Name: audio_asset pk_audio_asset; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.audio_asset
    ADD CONSTRAINT pk_audio_asset PRIMARY KEY (id);


--
-- Name: behavior_finding pk_behavior_finding; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.behavior_finding
    ADD CONSTRAINT pk_behavior_finding PRIMARY KEY (id);


--
-- Name: capture pk_capture; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.capture
    ADD CONSTRAINT pk_capture PRIMARY KEY (id);


--
-- Name: capture_candidate_tag pk_capture_candidate_tag; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.capture_candidate_tag
    ADD CONSTRAINT pk_capture_candidate_tag PRIMARY KEY (id);


--
-- Name: daily_mobility pk_daily_mobility; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.daily_mobility
    ADD CONSTRAINT pk_daily_mobility PRIMARY KEY (id);


--
-- Name: device pk_device; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.device
    ADD CONSTRAINT pk_device PRIMARY KEY (id);


--
-- Name: draft pk_draft; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.draft
    ADD CONSTRAINT pk_draft PRIMARY KEY (id);


--
-- Name: draft_field pk_draft_field; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.draft_field
    ADD CONSTRAINT pk_draft_field PRIMARY KEY (id);


--
-- Name: draft_field_evidence pk_draft_field_evidence; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.draft_field_evidence
    ADD CONSTRAINT pk_draft_field_evidence PRIMARY KEY (id);


--
-- Name: layout_version pk_layout_version; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.layout_version
    ADD CONSTRAINT pk_layout_version PRIMARY KEY (id);


--
-- Name: patient_link pk_patient_link; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.patient_link
    ADD CONSTRAINT pk_patient_link PRIMARY KEY (id);


--
-- Name: position_log pk_position_log; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.position_log
    ADD CONSTRAINT pk_position_log PRIMARY KEY (id);


--
-- Name: route_judgment pk_route_judgment; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.route_judgment
    ADD CONSTRAINT pk_route_judgment PRIMARY KEY (id);


--
-- Name: route_trip pk_route_trip; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.route_trip
    ADD CONSTRAINT pk_route_trip PRIMARY KEY (id);


--
-- Name: utterance pk_utterance; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.utterance
    ADD CONSTRAINT pk_utterance PRIMARY KEY (id);


--
-- Name: visit pk_visit; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.visit
    ADD CONSTRAINT pk_visit PRIMARY KEY (id);


--
-- Name: ward pk_ward; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ward
    ADD CONSTRAINT pk_ward PRIMARY KEY (id);


--
-- Name: zone pk_zone; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.zone
    ADD CONSTRAINT pk_zone PRIMARY KEY (id);


--
-- Name: accel_batch uk_accel_batch_first_seq; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.accel_batch
    ADD CONSTRAINT uk_accel_batch_first_seq UNIQUE (device_id, boot_id, seq_from);


--
-- Name: alert uk_alert_event_id; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.alert
    ADD CONSTRAINT uk_alert_event_id UNIQUE (event_id);


--
-- Name: audio_asset uk_audio_asset_id_owner; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.audio_asset
    ADD CONSTRAINT uk_audio_asset_id_owner UNIQUE (id, owner_staff_id);


--
-- Name: audio_asset uk_audio_asset_object_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.audio_asset
    ADD CONSTRAINT uk_audio_asset_object_key UNIQUE (object_key);


--
-- Name: audio_asset uk_audio_asset_owner_client; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.audio_asset
    ADD CONSTRAINT uk_audio_asset_owner_client UNIQUE (owner_staff_id, client_upload_id);


--
-- Name: behavior_finding uk_behavior_finding_day; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.behavior_finding
    ADD CONSTRAINT uk_behavior_finding_day UNIQUE (emr_patient_id, item, day);


--
-- Name: capture uk_capture_audio_asset; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.capture
    ADD CONSTRAINT uk_capture_audio_asset UNIQUE (audio_asset_id);


--
-- Name: capture_candidate_tag uk_capture_candidate_order; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.capture_candidate_tag
    ADD CONSTRAINT uk_capture_candidate_order UNIQUE (capture_id, candidate_order);


--
-- Name: capture_candidate_tag uk_capture_candidate_tag; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.capture_candidate_tag
    ADD CONSTRAINT uk_capture_candidate_tag UNIQUE (capture_id, tag_id);


--
-- Name: capture uk_capture_staff_client; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.capture
    ADD CONSTRAINT uk_capture_staff_client UNIQUE (staff_id, client_capture_id);


--
-- Name: daily_mobility uk_daily_mobility; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.daily_mobility
    ADD CONSTRAINT uk_daily_mobility UNIQUE (device_id, day);


--
-- Name: device uk_device_code; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.device
    ADD CONSTRAINT uk_device_code UNIQUE (code);


--
-- Name: draft uk_draft_capture; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.draft
    ADD CONSTRAINT uk_draft_capture UNIQUE (capture_id);


--
-- Name: draft uk_draft_emr_record; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.draft
    ADD CONSTRAINT uk_draft_emr_record UNIQUE (emr_record_id);


--
-- Name: draft_field_evidence uk_draft_field_evidence; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.draft_field_evidence
    ADD CONSTRAINT uk_draft_field_evidence UNIQUE (draft_field_id, utterance_id, start_ms, end_ms);


--
-- Name: draft_field uk_draft_field_id_capture; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.draft_field
    ADD CONSTRAINT uk_draft_field_id_capture UNIQUE (id, capture_id);


--
-- Name: draft_field uk_draft_field_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.draft_field
    ADD CONSTRAINT uk_draft_field_key UNIQUE (draft_id, field_key);


--
-- Name: draft uk_draft_id_capture; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.draft
    ADD CONSTRAINT uk_draft_id_capture UNIQUE (id, capture_id);


--
-- Name: layout_version uk_layout_version_version; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.layout_version
    ADD CONSTRAINT uk_layout_version_version UNIQUE (version);


--
-- Name: route_judgment uk_route_judgment_trip; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.route_judgment
    ADD CONSTRAINT uk_route_judgment_trip UNIQUE (trip_id);


--
-- Name: route_trip uk_route_trip_start; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.route_trip
    ADD CONSTRAINT uk_route_trip_start UNIQUE (device_id, started_at);


--
-- Name: utterance uk_utterance_capture_sequence; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.utterance
    ADD CONSTRAINT uk_utterance_capture_sequence UNIQUE (capture_id, sequence);


--
-- Name: utterance uk_utterance_id_capture; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.utterance
    ADD CONSTRAINT uk_utterance_id_capture UNIQUE (id, capture_id);


--
-- Name: ward uk_ward_code; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ward
    ADD CONSTRAINT uk_ward_code UNIQUE (code);


--
-- Name: zone uk_zone_layout_version_code; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.zone
    ADD CONSTRAINT uk_zone_layout_version_code UNIQUE (layout_version_id, code);


--
-- Name: ix_accel_batch_boot_seq_to; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_accel_batch_boot_seq_to ON public.accel_batch USING btree (device_id, boot_id, seq_to);


--
-- Name: ix_accel_batch_device_received; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_accel_batch_device_received ON public.accel_batch USING btree (device_id, received_at);


--
-- Name: ix_alert_patient_occurred; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_alert_patient_occurred ON public.alert USING btree (emr_patient_id, occurred_at DESC);


--
-- Name: ix_alert_status_occurred; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_alert_status_occurred ON public.alert USING btree (status, occurred_at);


--
-- Name: ix_alert_ward_occurred; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_alert_ward_occurred ON public.alert USING btree (ward_id, occurred_at DESC);


--
-- Name: ix_audio_asset_delete_pending; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_audio_asset_delete_pending ON public.audio_asset USING btree (deleted_at, id) WHERE ((status = 'DELETED'::text) AND (object_deleted_at IS NULL));


--
-- Name: ix_audio_asset_owner_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_audio_asset_owner_status ON public.audio_asset USING btree (owner_staff_id, status);


--
-- Name: ix_capture_alert; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_capture_alert ON public.capture USING btree (alert_id) WHERE (alert_id IS NOT NULL);


--
-- Name: ix_capture_staff_captured; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_capture_staff_captured ON public.capture USING btree (staff_id, captured_at DESC);


--
-- Name: ix_daily_mobility_patient_day; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_daily_mobility_patient_day ON public.daily_mobility USING btree (emr_patient_id, day);


--
-- Name: ix_device_ward; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_device_ward ON public.device USING btree (ward_id);


--
-- Name: ix_draft_patient_updated; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_draft_patient_updated ON public.draft USING btree (emr_patient_id, updated_at DESC) WHERE (emr_patient_id IS NOT NULL);


--
-- Name: ix_draft_regeneration; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_draft_regeneration ON public.draft USING btree (next_generation_at, id) WHERE ((status = 'DRAFT'::text) AND (next_generation_at IS NOT NULL));


--
-- Name: ix_draft_send_confirmed; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_draft_send_confirmed ON public.draft USING btree (confirmed_at, id) WHERE (status = 'CONFIRMED'::text);


--
-- Name: ix_draft_send_resend; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_draft_send_resend ON public.draft USING btree (resend_requested_at, id) WHERE ((status = 'SEND_UNKNOWN'::text) AND (resend_requested_at IS NOT NULL));


--
-- Name: ix_draft_send_retry; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_draft_send_retry ON public.draft USING btree (next_send_at, id) WHERE ((status = 'SENDING'::text) AND (next_send_at IS NOT NULL));


--
-- Name: ix_draft_send_stale; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_draft_send_stale ON public.draft USING btree (sending_started_at, id) WHERE ((status = 'SENDING'::text) AND (next_send_at IS NULL));


--
-- Name: ix_draft_status_updated; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_draft_status_updated ON public.draft USING btree (status, updated_at);


--
-- Name: ix_evidence_utterance; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_evidence_utterance ON public.draft_field_evidence USING btree (utterance_id);


--
-- Name: ix_layout_version_ward; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_layout_version_ward ON public.layout_version USING btree (ward_id);


--
-- Name: ix_patient_link_device; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_patient_link_device ON public.patient_link USING btree (device_id);


--
-- Name: ix_patient_link_emr_patient; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_patient_link_emr_patient ON public.patient_link USING btree (emr_patient_id);


--
-- Name: ix_position_log_device_time; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_position_log_device_time ON public.position_log USING btree (device_id, measured_at);


--
-- Name: ix_position_log_time; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_position_log_time ON public.position_log USING btree (measured_at);


--
-- Name: ix_route_judgment_labeled; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_route_judgment_labeled ON public.route_judgment USING btree (labeled_at) WHERE (nurse_label IS NOT NULL);


--
-- Name: ix_route_trip_ended; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_route_trip_ended ON public.route_trip USING btree (ended_at);


--
-- Name: ix_route_trip_patient_time; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_route_trip_patient_time ON public.route_trip USING btree (emr_patient_id, started_at);


--
-- Name: ix_visit_open_started; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_visit_open_started ON public.visit USING btree (started_at) WHERE (ended_at IS NULL);


--
-- Name: ix_visit_patient_started; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_visit_patient_started ON public.visit USING btree (emr_patient_id, started_at DESC);


--
-- Name: uk_layout_version_active_ward; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_layout_version_active_ward ON public.layout_version USING btree (ward_id) WHERE active;


--
-- Name: uk_patient_link_active_device; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_patient_link_active_device ON public.patient_link USING btree (device_id) WHERE (unlinked_at IS NULL);


--
-- Name: uk_visit_open_staff_patient; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_visit_open_staff_patient ON public.visit USING btree (staff_id, emr_patient_id) WHERE ((ended_at IS NULL) AND (emr_patient_id IS NOT NULL));


--
-- Name: uk_visit_open_staff_unlinked_tag; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uk_visit_open_staff_unlinked_tag ON public.visit USING btree (staff_id, tag_id) WHERE ((ended_at IS NULL) AND (emr_patient_id IS NULL));


--
-- Name: accel_batch fk_accel_batch_device; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.accel_batch
    ADD CONSTRAINT fk_accel_batch_device FOREIGN KEY (device_id) REFERENCES public.device(id);


--
-- Name: alert fk_alert_confirm_visit; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.alert
    ADD CONSTRAINT fk_alert_confirm_visit FOREIGN KEY (confirm_visit_id) REFERENCES public.visit(id);


--
-- Name: alert fk_alert_ward; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.alert
    ADD CONSTRAINT fk_alert_ward FOREIGN KEY (ward_id) REFERENCES public.ward(id);


--
-- Name: behavior_finding fk_behavior_finding_device; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.behavior_finding
    ADD CONSTRAINT fk_behavior_finding_device FOREIGN KEY (device_id) REFERENCES public.device(id);


--
-- Name: capture fk_capture_alert; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.capture
    ADD CONSTRAINT fk_capture_alert FOREIGN KEY (alert_id) REFERENCES public.alert(id);


--
-- Name: capture fk_capture_audio_asset_owner; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.capture
    ADD CONSTRAINT fk_capture_audio_asset_owner FOREIGN KEY (audio_asset_id, staff_id) REFERENCES public.audio_asset(id, owner_staff_id);


--
-- Name: capture_candidate_tag fk_capture_candidate_capture; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.capture_candidate_tag
    ADD CONSTRAINT fk_capture_candidate_capture FOREIGN KEY (capture_id) REFERENCES public.capture(id);


--
-- Name: daily_mobility fk_daily_mobility_device; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.daily_mobility
    ADD CONSTRAINT fk_daily_mobility_device FOREIGN KEY (device_id) REFERENCES public.device(id);


--
-- Name: device fk_device_ward; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.device
    ADD CONSTRAINT fk_device_ward FOREIGN KEY (ward_id) REFERENCES public.ward(id);


--
-- Name: draft fk_draft_capture; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.draft
    ADD CONSTRAINT fk_draft_capture FOREIGN KEY (capture_id) REFERENCES public.capture(id);


--
-- Name: draft_field fk_draft_field_draft; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.draft_field
    ADD CONSTRAINT fk_draft_field_draft FOREIGN KEY (draft_id, capture_id) REFERENCES public.draft(id, capture_id);


--
-- Name: draft_field_evidence fk_evidence_draft_field; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.draft_field_evidence
    ADD CONSTRAINT fk_evidence_draft_field FOREIGN KEY (draft_field_id, capture_id) REFERENCES public.draft_field(id, capture_id);


--
-- Name: draft_field_evidence fk_evidence_utterance; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.draft_field_evidence
    ADD CONSTRAINT fk_evidence_utterance FOREIGN KEY (utterance_id, capture_id) REFERENCES public.utterance(id, capture_id);


--
-- Name: layout_version fk_layout_version_ward; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.layout_version
    ADD CONSTRAINT fk_layout_version_ward FOREIGN KEY (ward_id) REFERENCES public.ward(id);


--
-- Name: patient_link fk_patient_link_device; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.patient_link
    ADD CONSTRAINT fk_patient_link_device FOREIGN KEY (device_id) REFERENCES public.device(id);


--
-- Name: position_log fk_position_log_device; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.position_log
    ADD CONSTRAINT fk_position_log_device FOREIGN KEY (device_id) REFERENCES public.device(id);


--
-- Name: route_judgment fk_route_judgment_trip; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.route_judgment
    ADD CONSTRAINT fk_route_judgment_trip FOREIGN KEY (trip_id) REFERENCES public.route_trip(id) ON DELETE CASCADE;


--
-- Name: route_trip fk_route_trip_device; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.route_trip
    ADD CONSTRAINT fk_route_trip_device FOREIGN KEY (device_id) REFERENCES public.device(id) ON DELETE CASCADE;


--
-- Name: utterance fk_utterance_capture; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.utterance
    ADD CONSTRAINT fk_utterance_capture FOREIGN KEY (capture_id) REFERENCES public.capture(id);


--
-- Name: zone fk_zone_layout_version; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.zone
    ADD CONSTRAINT fk_zone_layout_version FOREIGN KEY (layout_version_id) REFERENCES public.layout_version(id);


--
-- PostgreSQL database dump complete
--

\unrestrict riO0E7i9mEqw476jh2VaXeduxLp8E07whigpMGSLXJLB3D2ob1kvpAPrB4uNVTR

