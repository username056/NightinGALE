/**
 * 장치와 수집(ingest). 태그·앵커·mmWave 센서 등록, 배터리·마지막 수신 시각(센서 연결 상태 패널), 앵커·폰이 올리는 측거 원시값 수신.
 *
 * <ul>
 *   <li>{@code POST /api/ingest/anchor}: 앵커 A·B(C33 Wi-Fi)와 앵커 C(시리얼 브리지)의 측거 배치
 *   <li>{@code POST /api/ranges/phone}: 간호사 폰의 앵커별 거리
 * </ul>
 *
 * <p>입력 계약은 UWB 개발 계획서 6.1. 단위는 m·ms 로 통일하고, 중복 식별은 producer·boot_id·session·sequence·anchor·target
 * 조합. 수신 시각({@code received_at})을 서버가 붙이고 측정 시각과 동일시하지 않는다. 원시값은 그대로 저장하고 해석은 {@code positioning} 이
 * 한다.
 */
package com.ssafy.nightingale.device;
