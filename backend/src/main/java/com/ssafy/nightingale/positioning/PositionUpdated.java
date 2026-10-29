package com.ssafy.nightingale.positioning;

import java.time.Instant;

/**
 * WebSocket {@code position.updated} 의 payload. 필드는 backend/README 의 실시간 통로 예시와 웹 대시보드 {@code
 * frontend/src/api/types.ts} 의 {@code Position} 과 같다.
 *
 * @param targetId 대상 논리 ID. 예) {@code patient-tag-01}
 * @param targetKind 대상 종류(환자 태그 / 간호사 폰)
 * @param emrPatientId 태그와 연결된 EMR 환자 ID. 연결이 없으면 null
 * @param x 병동 도면 좌표 x(m). 원점·방향은 배치 설정을 따른다. 위치를 모르면 null
 * @param y 병동 도면 좌표 y(m). 위치를 모르면 null
 * @param zoneId (x, y)가 들어 있는 구역. 위치를 모르면 null
 * @param state 위치를 믿어도 되는 정도
 * @param measuredAt 위치 계산에 쓴 거리를 측정한 시각(UTC)
 * @param replay 재생 도구·개발용으로 넣은 위치면 true. 대시보드가 '재생' 배지를 붙인다
 */
public record PositionUpdated(
    String targetId,
    TargetKind targetKind,
    String emrPatientId,
    Double x,
    Double y,
    String zoneId,
    PositionState state,
    Instant measuredAt,
    boolean replay) {}
