package com.ssafy.nightingale.behavior.dto;

import jakarta.validation.constraints.NotBlank;
import java.time.LocalDate;

/**
 * 개발용: 시연 시나리오 한 벌. 정상 며칠 뒤 속도·거리가 떨어지는 하루 집계를 만들어 넣고 날짜 순으로 판정까지 돌린다.
 *
 * @param tagId 태그 장치 코드
 * @param emrPatientId 환자
 * @param endDay 마지막 날. 비우면 어제
 * @param days 며칠치. 비우면 14
 * @param declineFromDay 몇째 날부터 떨어지는지(1부터). 비우면 떨어지지 않는 정상 환자
 * @param baselineMps 평소 보행 속도. 비우면 0.85(평창 ASPRA 남성 평균)
 * @param speedDrop 보행 속도 하락 비율. 비우면 0.18(0.85 → 0.70)
 * @param distanceDrop 이동 거리·연속 보행 하락 비율(회전 반경은 절반). 비우면 0.3
 * @param seed 난수 씨앗. 같은 씨앗이면 같은 값
 * @param evaluate 넣은 뒤 날짜 순으로 판정을 돌릴지. 비우면 true
 */
public record DevScenarioRequest(
    @NotBlank String tagId,
    @NotBlank String emrPatientId,
    LocalDate endDay,
    Integer days,
    Integer declineFromDay,
    Double baselineMps,
    Double speedDrop,
    Double distanceDrop,
    Long seed,
    Boolean evaluate) {}
