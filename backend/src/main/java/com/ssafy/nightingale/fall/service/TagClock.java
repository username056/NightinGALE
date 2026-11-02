package com.ssafy.nightingale.fall.service;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * 게이트웨이 시계가 맞지 않을 때 태그 단조 시각 → 공통 시각 변환값을 부팅별로 추정한다(FL-7).
 *
 * <ul>
 *   <li>서버 수신 시각 − 태그 시각은 실제 변환값보다 전송 지연만큼 크다. 게이트웨이가 Wi-Fi 끊김으로 묵혔다 보낸 묶음이면 더 크다
 *   <li>그래서 부팅마다 지금까지 본 가장 작은 값(지연이 가장 짧았던 묶음)을 쓴다. 늦게 온 묶음은 값을 키우기만 해서 영향을 주지 않는다
 *   <li>부팅 첫 묶음이 늦게 왔어도, 그 뒤 제때 온 묶음 하나로 바로잡힌다(첫 묶음 값으로 고정하지 않는 이유)
 *   <li>메모리에만 둔다. 서버를 다시 켜면 처음부터 다시 잡는다. 부팅 하나에 값 하나라 쌓이는 양은 작다
 * </ul>
 */
final class TagClock {

  private final ConcurrentMap<String, Long> minOffsets = new ConcurrentHashMap<>();

  /**
   * @param observedOffsetMs 이번 묶음의 서버 수신 시각(epoch ms) − 마지막 샘플 태그 시각
   * @return 이 부팅에서 지금까지 본 가장 작은 변환값
   */
  long serverOffset(UUID deviceId, String bootId, long observedOffsetMs) {
    return minOffsets.merge(deviceId + ":" + bootId, observedOffsetMs, Math::min);
  }
}
