package com.ssafy.nightingale.charting.pipeline;

import com.ssafy.nightingale.charting.Speaker;
import com.ssafy.nightingale.charting.dto.UtteranceDto;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * 구간 → /api/captures 발화 목록. speech-core ToCapture.kt·ai/stt-eval/to_capture.py 와 같은 규칙.
 *
 * <ul>
 *   <li>빈 발화 제거. 남은 발화가 없으면 빈 목록(말소리 없음)
 *   <li>시작 순 정렬. 같은 화자(역할·클러스터 모두 같음)의 연속 구간은 간격이 {@link #MERGE_GAP_SEC} 이하면 합친다
 *   <li>sequence 는 1부터, ms 는 가장 가까운 값(floor(x + 0.5)), speakerLabel 은 클러스터 + 1, confidence 는 null
 * </ul>
 */
public final class UtteranceBuilder {

  public static final double MERGE_GAP_SEC = 1.0;

  private UtteranceBuilder() {}

  static String speakerLabel(Integer cluster) {
    return "SPEAKER_" + ((cluster == null ? 0 : cluster) + 1);
  }

  static long ms(double sec) {
    return Math.max(0L, (long) Math.floor(sec * 1000 + 0.5));
  }

  private static final class Run {
    final Speaker role;
    final Integer cluster;
    final double start;
    double end;
    final StringBuilder text;

    Run(Speaker role, Integer cluster, double start, double end, String text) {
      this.role = role;
      this.cluster = cluster;
      this.start = start;
      this.end = end;
      this.text = new StringBuilder(text);
    }
  }

  public static List<UtteranceDto> convert(
      List<SpeechSegment> segments, RoleAssigner.Assignment assignment) {
    List<Run> merged = new ArrayList<>();
    for (SpeechSegment s :
        segments.stream().sorted(Comparator.comparingDouble(SpeechSegment::start)).toList()) {
      String text = s.text().replaceAll("\\s+", " ").trim();
      if (text.isEmpty()) {
        continue;
      }
      Speaker role = assignment.roleOf(s.cluster());
      Run last = merged.isEmpty() ? null : merged.get(merged.size() - 1);
      if (last != null
          && last.role == role
          && Objects.equals(last.cluster, s.cluster())
          && s.start() - last.end <= MERGE_GAP_SEC) {
        last.end = Math.max(last.end, s.end());
        last.text.append(' ').append(text);
      } else {
        merged.add(new Run(role, s.cluster(), s.start(), s.end(), text));
      }
    }
    List<UtteranceDto> out = new ArrayList<>(merged.size());
    for (int i = 0; i < merged.size(); i++) {
      Run r = merged.get(i);
      out.add(
          new UtteranceDto(
              i + 1,
              speakerLabel(r.cluster),
              r.role,
              r.text.toString(),
              ms(r.start),
              ms(r.end),
              null));
    }
    return out;
  }
}
