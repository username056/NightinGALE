package com.ssafy.nightingale.charting.pipeline;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/**
 * STT 구간에 화자 분리 클러스터 붙이기. speech-core Merge.kt·ai/stt-eval/merge.py 와 같은 규칙
 * (parity/merge_cases.json).
 *
 * <ol>
 *   <li>토큰 시각이 있는 구간: 토큰마다 그 시각을 덮는(없으면 가장 가까운) 화자 구간의 클러스터를 붙이고 클러스터가 바뀌는 곳에서 나눈다. {@link
 *       #MIN_RUN_SEC} 보다 짧은 조각은 앞 조각(첫 조각이면 뒤 조각)에 합친다
 *   <li>토큰 시각이 없는 구간: 겹치는 시간이 가장 긴 클러스터. 겹침이 없으면 가장 가까운 화자 구간
 *   <li>화자 구간이 하나도 없으면 모두 클러스터 0
 * </ol>
 */
public final class SegmentMerge {

  public static final double MIN_RUN_SEC = 0.4;

  private SegmentMerge() {}

  private static double gap(double t0, double t1, SpeechSegment d) {
    return Math.max(0.0, Math.max(d.start() - t1, t0 - d.end()));
  }

  private static double overlap(SpeechSegment s, SpeechSegment d) {
    return Math.max(0.0, Math.min(s.end(), d.end()) - Math.max(s.start(), d.start()));
  }

  /** 여러 구간이 덮으면 먼저 시작한 쪽, 아무것도 없으면 가장 가까운 구간(목록 순서상 첫 최소값) */
  private static int clusterAt(double t, List<SpeechSegment> diar) {
    SpeechSegment best = null;
    for (SpeechSegment d : diar) {
      if (best == null) {
        best = d;
        continue;
      }
      int c = Double.compare(gap(t, t, d), gap(t, t, best));
      if (c < 0 || (c == 0 && d.start() < best.start())) {
        best = d;
      }
    }
    return best.cluster();
  }

  static String join(List<String> pieces) {
    String joined = String.join("", pieces).replace('▁', ' ').trim();
    return Arrays.stream(joined.split("\\s+"))
        .filter(s -> !s.isEmpty())
        .collect(Collectors.joining(" "));
  }

  private static final class Run {
    final int cluster;
    double start;
    final List<SpeechSegment.Token> tokens;

    Run(int cluster, double start, List<SpeechSegment.Token> tokens) {
      this.cluster = cluster;
      this.start = start;
      this.tokens = tokens;
    }
  }

  public static List<SpeechSegment> attachClusters(
      List<SpeechSegment> stt, List<SpeechSegment> diar) {
    if (diar.isEmpty()) {
      return stt.stream().map(s -> s.withCluster(0)).toList();
    }
    List<SpeechSegment> out = new ArrayList<>();
    for (SpeechSegment s : stt) {
      if (s.tokens().isEmpty()) {
        // 겹침 최대, 같으면 가까운 쪽, 그래도 같으면 먼저 시작한 쪽. 완전히 같으면 목록의 첫 번째
        Comparator<SpeechSegment> order =
            Comparator.<SpeechSegment>comparingDouble(d -> overlap(s, d))
                .thenComparingDouble(d -> -gap(s.start(), s.end(), d))
                .thenComparingDouble(d -> -d.start());
        SpeechSegment best = diar.get(0);
        for (SpeechSegment d : diar) {
          if (order.compare(d, best) > 0) {
            best = d;
          }
        }
        out.add(s.withCluster(best.cluster()));
        continue;
      }

      List<Run> runs = new ArrayList<>();
      for (SpeechSegment.Token tok : s.tokens()) {
        int c = clusterAt(tok.start(), diar);
        Run last = runs.isEmpty() ? null : runs.get(runs.size() - 1);
        if (last != null && last.cluster == c) {
          last.tokens.add(tok);
        } else {
          runs.add(new Run(c, tok.start(), new ArrayList<>(List.of(tok))));
        }
      }

      int k = 0;
      while (runs.size() > 1 && k < runs.size()) {
        double len = (k + 1 < runs.size() ? runs.get(k + 1).start : s.end()) - runs.get(k).start;
        if (len < MIN_RUN_SEC) {
          if (k == 0) {
            runs.get(1).start = runs.get(0).start;
            runs.get(1).tokens.addAll(0, runs.get(0).tokens);
          } else {
            runs.get(k - 1).tokens.addAll(runs.get(k).tokens);
          }
          runs.remove(k);
          List<Run> merged = new ArrayList<>();
          for (Run r : runs) {
            Run last = merged.isEmpty() ? null : merged.get(merged.size() - 1);
            if (last != null && last.cluster == r.cluster) {
              last.tokens.addAll(r.tokens);
            } else {
              merged.add(r);
            }
          }
          runs = merged;
          k = 0;
        } else {
          k++;
        }
      }

      if (runs.size() == 1) {
        out.add(s.withCluster(runs.get(0).cluster));
        continue;
      }
      for (int i = 0; i < runs.size(); i++) {
        Run r = runs.get(i);
        double end = i + 1 < runs.size() ? runs.get(i + 1).start : s.end();
        out.add(
            new SpeechSegment(
                i == 0 ? s.start() : r.start,
                end,
                join(r.tokens.stream().map(SpeechSegment.Token::piece).toList()),
                r.cluster,
                List.copyOf(r.tokens)));
      }
    }
    return out;
  }
}
