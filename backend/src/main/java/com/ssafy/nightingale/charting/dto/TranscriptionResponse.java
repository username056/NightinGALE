package com.ssafy.nightingale.charting.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 서버 STT 결과. 앱은 이 구간에 기기 화자 분리 결과를 붙여(speech-core Merge) /api/captures 발화를 만든다.
 *
 * <p>시각은 녹음 시작 기준 초. 서버는 화자·역할을 정하지 않는다.
 */
public record TranscriptionResponse(
    @Schema(description = "STT 모델", example = "whisper-1") String model,
    @Schema(description = "음성 길이(초). 모델이 주지 않으면 null", nullable = true) Double durationSec,
    @Schema(description = "인식 구간. 말소리가 없으면 빈 배열") List<Segment> segments) {

  /** 인식 구간 하나. words 는 단어 시각을 받지 못했으면 빈 배열 */
  public record Segment(
      @Schema(example = "3.2") double start,
      @Schema(example = "7.1") double end,
      @Schema(example = "어디가 불편하세요?") String text,
      List<Word> words) {}

  /** 단어 하나 */
  public record Word(
      @Schema(example = "3.2") double start,
      @Schema(example = "3.6") double end,
      @Schema(example = "어디가") String word) {}
}
