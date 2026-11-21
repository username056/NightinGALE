package com.ssafy.nightingale.charting.pipeline;

import java.util.List;

/**
 * STT·화자 분리 구간. 시각은 녹음 시작 기준 초. cluster 는 화자 분리 익명 라벨(없으면 null).
 *
 * @param tokens 토큰(단어) 시작 시각과 조각. 조각의 '▁' 는 공백
 */
public record SpeechSegment(
    double start, double end, String text, Integer cluster, List<Token> tokens) {

  public SpeechSegment {
    text = text == null ? "" : text;
    tokens = tokens == null ? List.of() : List.copyOf(tokens);
  }

  public static SpeechSegment turn(double start, double end, int cluster) {
    return new SpeechSegment(start, end, "", cluster, List.of());
  }

  SpeechSegment withCluster(int c) {
    return new SpeechSegment(start, end, text, c, tokens);
  }

  /** 토큰 하나 */
  public record Token(double start, String piece) {}
}
