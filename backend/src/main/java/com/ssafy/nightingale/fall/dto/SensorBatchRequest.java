package com.ssafy.nightingale.fall.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.List;

/**
 * FD-01 가속도 묶음. 게이트웨이 하나가 여러 태그의 샘플을 한 번에 보낸다.
 *
 * <p>같은 태그는 앞 요청의 ACK 를 받은 뒤 다음 묶음을 보낸다(태그별 직렬 전송). 판정이 묶음 순서대로 돌기 때문이다.
 *
 * @param gatewayId 보낸 게이트웨이(예: c33-01)
 * @param clockSynced 게이트웨이 시계가 NTP 로 맞춰졌는지. false 면 {@code lastSampleRxAtMs} 를 믿지 않는다
 * @param accel 태그별 샘플 묶음
 */
public record SensorBatchRequest(
    String gatewayId, boolean clockSynced, @NotEmpty List<@NotNull @Valid TagAccel> accel) {

  /**
   * 태그 하나에서 한 번에 받는 샘플 수. 50Hz 면 10초 분량. 넘으면 앞부분만 받고 {@code TRUNCATED} 로 응답한다. 게이트웨이는 {@code
   * ackSeq} 다음부터 다시 보내면 된다
   */
  public static final int MAX_SAMPLES_PER_TAG = 500;

  /**
   * 태그 하나의 샘플 묶음.
   *
   * @param tagId 태그 코드({@code device.code}, 예: patient-tag-01)
   * @param bootId 태그 부팅 ID. 재부팅하면 바뀌고 seq 는 다시 시작
   * @param placement 착용 위치(예: chest_left)
   * @param rangeG 측정 범위(±g)
   * @param lastSampleRxAtMs 게이트웨이가 마지막 샘플을 받은 시각(epoch ms). 시계가 맞으면 샘플의 공통 시각을 여기서 역산한다
   * @param battery 태그 배터리(%). 없으면 null
   * @param samples 순번 오름차순 샘플
   */
  public record TagAccel(
      @NotBlank String tagId,
      @NotBlank String bootId,
      @NotBlank String placement,
      @NotNull @Positive Integer rangeG,
      Long lastSampleRxAtMs,
      @Min(0) @Max(100) Integer battery,
      @NotEmpty List<@NotNull @Valid AccelSample> samples) {

    /** 마지막 샘플. 샘플은 비어 있지 않다(검증) */
    public AccelSample lastSample() {
      return samples.getLast();
    }
  }

  /**
   * 샘플 하나.
   *
   * @param seq 부팅 안에서 1씩 오르는 순번. 누락 확인용
   * @param tMs 태그 단조 시각(ms)
   * @param ax x축 가속도(g)
   */
  public record AccelSample(
      @NotNull Long seq,
      @JsonProperty("tMs") @NotNull Long tMs,
      @NotNull Double ax,
      @NotNull Double ay,
      @NotNull Double az) {}
}
