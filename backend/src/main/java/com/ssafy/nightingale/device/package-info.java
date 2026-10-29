/**
 * 장치. 태그·앵커·mmWave 센서·간호사 폰 등록, 태그 ID ↔ UWB 주소 대응표, 배터리·마지막 수신 시각(센서 연결 상태 패널).
 *
 * <p>앵커·폰의 측거 원시값은 같은 서버에서 도는 위치 팀 프로그램이 받아 계산하므로 이 Java 서버에는 ingest API 가 없다. 계산된 위치는 {@code
 * positioning} 이 받는다.
 */
package com.ssafy.nightingale.device;
