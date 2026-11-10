package com.ssafy.nightingale.behavior;

import com.ssafy.nightingale.behavior.dto.DailyMobilityView;
import com.ssafy.nightingale.behavior.dto.FindingView;
import com.ssafy.nightingale.behavior.dto.MobilityHistoryResponse;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 환자 화면용 조회. 하루 집계와 판정을 날짜 범위로 돌려준다 */
@Service
@RequiredArgsConstructor
public class BehaviorQueryService {

  private final BehaviorProperties props;
  private final DailyMobilityRepository dailies;
  private final BehaviorFindingRepository findings;

  /**
   * 어제까지 {@code days}일의 집계·판정. 오늘은 02:00 에 집계되므로 어제가 마지막이다.
   *
   * @param days 1~60
   */
  public MobilityHistoryResponse history(String emrPatientId, int days) {
    LocalDate to = LocalDate.now(props.zone()).minusDays(1);
    LocalDate from = to.minusDays(days - 1L);
    List<DailyMobility> rows = dailies.findByPatient(emrPatientId, from, to);
    List<BehaviorFinding> found = findings.findByPatient(emrPatientId, from, to);
    LocalDate baselineFrom = to.minusDays(props.baselineDays() - 1L);
    int baselineDays =
        (int)
            rows.stream()
                .filter(m -> !m.day().isBefore(baselineFrom) && m.ok() && m.gaitSpeedMps() != null)
                .count();
    return new MobilityHistoryResponse(
        emrPatientId,
        from,
        to,
        baselineDays,
        baselineDays >= props.minBaselineDays() ? "ready" : "learning",
        rows.stream().map(DailyMobilityView::from).toList(),
        found.stream().map(FindingView::from).toList());
  }
}
