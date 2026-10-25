/**
 * 위치 계산. 앵커별 거리 → 시각 정렬(200 ms 창, 후보값) → 높이 보정 → 최소제곱 삼변측량 → {@code PatientPosition}(x, y, zone,
 * state=valid/degraded/stale/unknown, residual, config_version) → 경로 저장.
 *
 * <p>규칙은 UWB 개발 계획서 5·6.2·7 절. 유효 기준점 3개 미만이면 현재 좌표를 valid 로 내보내지 않는다. 폰–환자 근접 선택(1.5 m, 30 초)도 여기서
 * 계산해 {@code charting} 의 방문 생성에 넘긴다. 하드웨어 없는 검증은 {@code tools/uwb_sim} 의 참값 거리로 한다(U8).
 */
package com.ssafy.nightingale.positioning;
