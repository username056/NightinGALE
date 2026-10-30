package com.ssafy.nightingale.safety;

import com.ssafy.nightingale.common.model.Source;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 경보 생성 입력
 *
 * <ul>
 *   <li>경보를 만드는 모든 모듈(낙상 백엔드, 백엔드 1 패턴 변화)이 같은 형식으로 넘김
 *   <li>환자·병동·병실·침상·낙상 고위험 여부: 부르는 쪽이 발생 시점 기준으로 채움(ERD 02_차팅 2.1, CH-8)
 *   <li>유형마다 다른 정보: {@code payload} 에만 담음
 *   <li>상태·도착·확인·종료 컬럼: 백엔드 2 가 채움
 * </ul>
 *
 * @param eventId 보낸 쪽 이벤트 ID. 같은 값이 다시 오면 새 경보 안 만듦(UK)
 * @param type 경보 유형
 * @param source 입력 출처. 재생 데이터는 {@code REPLAY}
 * @param tagId 환자 태그 코드. 없을 수 있음
 * @param emrPatientId 발생 시점 환자. 태그 매핑 실패 시 null(환자 미확인 경보로 생성)
 * @param wardCode 경보가 난 병동 코드(예: ward-3). 실시간 알림에 그대로 씀, 저장 시 ward.id(uuid)로 바꿈
 * @param roomName 발생 당시 병실(EMR roomName)
 * @param bedNo 발생 당시 침상 번호(EMR bedNo)
 * @param fallHighRisk 발생 당시 낙상 고위험 여부. 환자 미확인이면 null
 * @param deviceSerial 감지 기기. 낙상 의심은 태그가 곧 감지 기기라 비움(CH-4)
 * @param occurredAt 발생 시각(UTC)
 * @param payload 유형별 부가 정보. 키는 camelCase, null 값 허용(예: 레이더 없음). 시각은 {@code Instant} 대신 ISO-8601
 *     문자열({@code Instant} 는 숫자로 저장됨)
 */
public record AlertCreateCommand(
    String eventId,
    AlertType type,
    Source source,
    String tagId,
    String emrPatientId,
    String wardCode,
    String roomName,
    Integer bedNo,
    Boolean fallHighRisk,
    String deviceSerial,
    Instant occurredAt,
    Map<String, Object> payload) {

  public AlertCreateCommand {
    if (eventId == null || eventId.isBlank()) {
      throw new IllegalArgumentException("eventId 는 비어 있을 수 없습니다.");
    }
    Objects.requireNonNull(type, "type");
    Objects.requireNonNull(source, "source");
    Objects.requireNonNull(occurredAt, "occurredAt");
    // Map.copyOf 는 null 값 거부 → 경보 유실. null 허용·순서 유지 읽기 전용 복사본
    payload =
        payload == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(payload));
  }
}
