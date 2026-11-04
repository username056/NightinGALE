package com.ssafy.nightingale.dev;

import com.ssafy.nightingale.positioning.IngestOutcome;
import com.ssafy.nightingale.positioning.PositionReport;
import java.util.ArrayList;
import java.util.List;

/**
 * 가짜 위치 입구(API-09)의 응답. 보낸 순서대로 건별 결과를 돌려줘 스크립트가 "왜 지도에 안 보이는지"를 알 수 있게 한다.
 *
 * @param received 받은 건수
 * @param published 그 병동 구독자에게 {@code position.updated} 로 나간 건수
 * @param results 건별 결과. 나올 수 있는 값: {@link IngestOutcome#PUBLISHED}, {@link
 *     IngestOutcome#STORED}(500ms 간격 때문에 메모리만 갱신), {@link IngestOutcome#DROPPED_NOT_PATIENT_TAG},
 *     {@link IngestOutcome#DROPPED_UNKNOWN_DEVICE}, {@link IngestOutcome#DROPPED_NO_WARD}(장치에 병동이
 *     없음), {@link IngestOutcome#DROPPED_OUT_OF_ORDER}, {@link IngestOutcome#FAILED}. {@link
 *     IngestOutcome#DROPPED_MALFORMED} 는 컨트롤러가 미리 검증해 400 으로 거절하므로 여기서는 나오지 않는다
 */
public record DevPositionsResponse(int received, int published, List<Item> results) {

  public record Item(String targetId, IngestOutcome outcome) {}

  static DevPositionsResponse of(List<PositionReport> reports, List<IngestOutcome> outcomes) {
    List<Item> items = new ArrayList<>(reports.size());
    int published = 0;
    for (int i = 0; i < reports.size(); i++) {
      IngestOutcome outcome = outcomes.get(i);
      if (outcome == IngestOutcome.PUBLISHED) {
        published++;
      }
      items.add(new Item(reports.get(i).targetId(), outcome));
    }
    return new DevPositionsResponse(reports.size(), published, items);
  }
}
