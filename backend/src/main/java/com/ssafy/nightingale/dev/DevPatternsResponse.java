package com.ssafy.nightingale.dev;

import com.ssafy.nightingale.pattern.dto.PatternAlertOutcome;
import com.ssafy.nightingale.pattern.dto.PatternItem;
import com.ssafy.nightingale.pattern.dto.PatternOutcome;
import java.util.List;

/**
 * 개발용 판정 입구의 응답. 보낸 순서대로 건별 결과를 돌려줘 스크립트가 "왜 카드에 안 보이는지"를 알 수 있게 한다.
 *
 * @param received 받은 건수
 * @param published 환자 병동 구독자에게 {@code pattern.detected} 로 나간 건수
 * @param results 건별 결과
 */
public record DevPatternsResponse(int received, int published, List<Item> results) {

  /**
   * @param outcome 판정을 메모리에 두고 보냈는지
   * @param alert BEHAVIOR 경보를 만들었는지. change 가 아니면 NONE, 같은 판정 ID 로 다시 넣었으면 DUPLICATE
   */
  public record Item(
      String emrPatientId, PatternItem item, PatternOutcome outcome, PatternAlertOutcome alert) {}

  static DevPatternsResponse of(List<Item> items) {
    int published =
        (int) items.stream().filter(i -> i.outcome() == PatternOutcome.PUBLISHED).count();
    return new DevPatternsResponse(items.size(), published, items);
  }
}
