package com.ssafy.nightingale.global.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/**
 * 오류 응답 본문의 {@code code}. 상수 이름이 그대로 {@code code} 값이 된다.
 *
 * <p>이름은 {@code <영역>_<내용>} 으로 짓고 같은 영역끼리 모아 둔다. 영역은 COMMON(공통), SERVICE(내부 서비스 인증), 이후 도메인 패키지
 * 이름(PATIENT, CHARTING 등)을 쓴다.
 */
@Getter
@RequiredArgsConstructor
public enum ErrorCode {

  // COMMON
  COMMON_INTERNAL_SERVER_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "서버 작업 중 예상치 못한 오류가 발생했습니다."),
  COMMON_INVALID_REQUEST(HttpStatus.BAD_REQUEST, "요청 값이 비었거나 형식이 틀렸습니다."),
  COMMON_UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다. 토큰이 없거나 만료되었습니다."),
  COMMON_FORBIDDEN(HttpStatus.FORBIDDEN, "권한이 없습니다."),

  // SERVICE: 내부 서비스 인증(/api/internal/**)
  SERVICE_KEY_INVALID(HttpStatus.UNAUTHORIZED, "유효한 서비스 키가 필요합니다."),
  SERVICE_ACCESS_DENIED(HttpStatus.FORBIDDEN, "이 서비스가 호출할 수 없는 내부 API 입니다."),

  // NURSE: 로그인(API-01)
  NURSE_LOGIN_FAILED(HttpStatus.UNAUTHORIZED, "아이디 또는 비밀번호가 틀렸습니다."),

  // WARD: 병동
  WARD_NOT_FOUND(HttpStatus.NOT_FOUND, "병동을 찾을 수 없습니다."),
  WARD_LAYOUT_NOT_FOUND(HttpStatus.NOT_FOUND, "병동에 등록된 배치가 없습니다."),
  WARD_LAYOUT_INVALID(HttpStatus.BAD_REQUEST, "배치 내용이 맞지 않습니다. details 를 확인하세요."),
  WARD_LAYOUT_VERSION_DUPLICATED(HttpStatus.CONFLICT, "이미 있는 configVersion 입니다."),

  // DEVICE: 장치
  DEVICE_NOT_FOUND(HttpStatus.NOT_FOUND, "장치를 찾을 수 없습니다."),
  DEVICE_DUPLICATED(HttpStatus.CONFLICT, "이미 등록된 장치 ID 입니다."),

  // PATIENT: 환자 조회, 환자–태그 연결
  PATIENT_NOT_FOUND(HttpStatus.NOT_FOUND, "환자를 찾을 수 없습니다."),
  PATIENT_LINK_NOT_PATIENT_TAG(HttpStatus.BAD_REQUEST, "환자 태그에만 환자를 연결할 수 있습니다."),
  PATIENT_LINK_TAG_IN_USE(HttpStatus.CONFLICT, "다른 환자에게 연결된 태그입니다. 먼저 연결을 해제하세요."),

  // ALERT: 경보
  ALERT_NOT_FOUND(HttpStatus.NOT_FOUND, "경보를 찾을 수 없습니다."),
  ALERT_NOT_OPEN(HttpStatus.CONFLICT, "열린 경보가 아니라 바꿀 수 없습니다."),
  ALERT_RESULT_NOT_ALLOWED(
      HttpStatus.CONFLICT,
      "이 경보 종류에는 쓸 수 없는 확인 결과입니다. 낙상 경보는 FALL·NOT_FALL, 위험 구역 접근 경보는 CHECKED 입니다."),

  // VISIT: 방문
  VISIT_NOT_FOUND(HttpStatus.NOT_FOUND, "방문을 찾을 수 없습니다."),
  VISIT_NOT_OWNED(HttpStatus.FORBIDDEN, "본인이 시작한 방문만 끝낼 수 있습니다."),

  // CHARTING: 구술 접수·초안
  CHARTING_AUDIO_NOT_FOUND(HttpStatus.NOT_FOUND, "음성 자산을 찾을 수 없습니다."),
  CHARTING_AUDIO_NOT_OWNED(HttpStatus.FORBIDDEN, "본인이 올린 음성만 접수할 수 있습니다."),
  CHARTING_AUDIO_NOT_READY(HttpStatus.CONFLICT, "업로드 확인이 끝나지 않은 음성이라 접수할 수 없습니다."),
  CHARTING_AUDIO_ALREADY_USED(HttpStatus.CONFLICT, "이미 다른 접수에 연결된 음성입니다."),
  CHARTING_UTTERANCE_OUT_OF_AUDIO(HttpStatus.BAD_REQUEST, "발화 종료 시각이 음성 길이를 넘습니다."),
  CHARTING_AUDIO_UPLOAD_ID_REUSED(
      HttpStatus.CONFLICT, "같은 업로드 ID 로 다른 파일 정보(형식·크기·체크섬)가 왔습니다. 새 업로드 ID 로 요청하세요."),
  CHARTING_AUDIO_NOT_UPLOADED(HttpStatus.CONFLICT, "저장소에 음성 파일이 아직 없습니다. 업로드를 마친 뒤 다시 요청하세요."),
  CHARTING_AUDIO_UPLOAD_MISMATCH(HttpStatus.CONFLICT, "업로드한 파일이 발급 때 알린 형식·크기·체크섬과 다릅니다."),
  CHARTING_AUDIO_FAILED(HttpStatus.CONFLICT, "검증에 실패한 음성 자산입니다. 새 업로드 ID 로 처음부터 다시 올리세요."),
  CHARTING_AUDIO_EXPIRED(
      HttpStatus.CONFLICT, "접수되지 않은 음성의 보존 기간이 지나 삭제되었습니다. 새 업로드 ID 로 다시 올려 주세요."),
  CHARTING_AUDIO_DELETED(HttpStatus.CONFLICT, "초안 폐기로 삭제된 음성입니다. 새로 녹음해 다시 올려 주세요."),
  CHARTING_AUDIO_NOT_PLAYABLE(HttpStatus.CONFLICT, "재생할 수 있는 상태의 음성이 아닙니다."),
  CHARTING_STORAGE_UNAVAILABLE(
      HttpStatus.SERVICE_UNAVAILABLE, "음성 저장소를 쓸 수 없어 처리하지 못했습니다. 잠시 후 다시 시도하세요."),
  CHARTING_TRANSCRIPTION_FAILED(
      HttpStatus.BAD_GATEWAY, "음성 인식(STT) 서비스가 응답하지 않았거나 결과를 읽지 못했습니다. 잠시 후 다시 시도하세요."),
  CHARTING_SERVER_JOB_NOT_FOUND(
      HttpStatus.NOT_FOUND, "서버 처리 작업이 없습니다. 같은 요청(같은 clientCaptureId)을 다시 보내 주세요."),
  CHARTING_DRAFT_FIELD_DUPLICATED(HttpStatus.BAD_REQUEST, "같은 초안 필드가 요청에 중복되어 있습니다."),
  CHARTING_DRAFT_FIELD_UNKNOWN(HttpStatus.BAD_REQUEST, "차팅 양식에 없는 필드입니다."),
  CHARTING_RECORD_FIELD_DUPLICATED(HttpStatus.BAD_REQUEST, "같은 간호기록 필드가 요청에 중복되어 있습니다."),
  CHARTING_RECORD_FIELD_UNKNOWN(HttpStatus.BAD_REQUEST, "차팅 양식에 없는 간호기록 필드입니다."),
  CHARTING_FIELD_VALUE_TOO_LONG(HttpStatus.BAD_REQUEST, "간호기록 필드 값이 허용 길이를 넘습니다."),
  CHARTING_MANUAL_RECORD_REJECTED(HttpStatus.BAD_REQUEST, "EMR이 간호기록 요청을 거절했습니다. 입력 내용을 확인해 주세요."),
  CHARTING_MANUAL_RECORD_SEND_DISABLED(
      HttpStatus.SERVICE_UNAVAILABLE, "EMR 전송이 꺼져 있어 간호기록을 저장할 수 없습니다."),
  CHARTING_MANUAL_RECORD_ID_CONFLICT(
      HttpStatus.CONFLICT, "같은 요청 ID가 다른 환자의 기록에 사용되었습니다. 새 요청 ID로 다시 보내 주세요."),
  CHARTING_MANUAL_RECORD_RESULT_UNKNOWN(
      HttpStatus.SERVICE_UNAVAILABLE,
      "EMR 저장 결과를 확인하지 못했습니다. 중복 저장을 막기 위해 같은 내용을 같은 요청 ID로 다시 보내 주세요."),
  CHARTING_DRAFT_NOT_FOUND(HttpStatus.NOT_FOUND, "초안을 찾을 수 없습니다."),
  CHARTING_CAPTURE_NOT_FOUND(HttpStatus.NOT_FOUND, "구술 접수를 찾을 수 없습니다."),
  CHARTING_DRAFT_VERSION_CONFLICT(HttpStatus.CONFLICT, "초안이 다른 요청에서 수정되었습니다. 최신 초안을 다시 조회하세요."),
  CHARTING_DRAFT_NOT_EDITABLE(HttpStatus.CONFLICT, "DRAFT 상태의 초안만 수정할 수 있습니다."),
  CHARTING_PATIENT_NOT_ASSIGNED(HttpStatus.CONFLICT, "환자를 지정한 뒤 초안을 확정하세요."),
  CHARTING_FOCUS_REQUIRED(HttpStatus.BAD_REQUEST, "Focus 필드는 비워 둘 수 없습니다."),
  CHARTING_ALERT_NOT_CONFIRMED(HttpStatus.CONFLICT, "낙상 후속 기록으로 닫을 수 없는 상태의 경보입니다."),
  CHARTING_ALERT_NOT_FALL_TYPE(HttpStatus.CONFLICT, "낙상 경보에만 낙상 후속 기록을 남길 수 있습니다."),
  CHARTING_ALERT_TAG_MISMATCH(HttpStatus.CONFLICT, "환자 미확인 경보의 태그가 구술 후보 태그에 없습니다."),
  CHARTING_ALERT_NOT_FALL(HttpStatus.CONFLICT, "낙상 아님으로 확인된 경보에는 낙상 후처리 기록을 남길 수 없습니다."),
  CHARTING_ALERT_PATIENT_MISMATCH(HttpStatus.CONFLICT, "경보 환자와 초안 환자가 다릅니다."),
  CHARTING_DRAFT_ALREADY_SENT(HttpStatus.CONFLICT, "이미 EMR로 전송된 초안입니다."),
  CHARTING_DRAFT_NOT_COPYABLE(HttpStatus.CONFLICT, "전송 실패가 확정된 초안만 복사 완료로 기록할 수 있습니다."),
  CHARTING_DICTATION_ALREADY_RESOLVED(
      HttpStatus.CONFLICT, "이미 환자가 정해졌거나 확정된 구술입니다. 미처리 목록을 다시 조회하세요."),
  CHARTING_DRAFT_NOT_RESENDABLE(HttpStatus.CONFLICT, "저장 여부를 모르는(SEND_UNKNOWN) 초안만 다시 보낼 수 있습니다."),
  CHARTING_DRAFT_SENDING(HttpStatus.CONFLICT, "EMR 로 보내는 중입니다. 잠시 뒤 초안을 다시 조회하세요."),
  CHARTING_DRAFT_SEND_DISABLED(HttpStatus.SERVICE_UNAVAILABLE, "EMR 자동 전송이 꺼져 있어 다시 보낼 수 없습니다."),

  // EMR
  EMR_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "EMR 이 응답하지 않아 처리할 수 없습니다.");

  private final HttpStatus status;
  private final String message;

  /** 응답 본문에 실리는 코드. 상수 이름과 같다. */
  public String getCode() {
    return name();
  }
}
