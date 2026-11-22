package com.ssafy.nightingale.charting.pipeline;

import com.ssafy.nightingale.charting.Speaker;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 대화(DIALOGUE) 화자 역할 배정. speech-core RoleAssign.kt·ai/stt-eval/role_assign.py 와 같은 규칙
 * (parity/capture_cases.json).
 *
 * <ol>
 *   <li>간호사 등록 음성 유사도(기기가 계산해 보냄)가 가장 높은 클러스터가 임계값 이상이면 NURSE
 *   <li>아니면 질문형 문장 비율이 가장 높은 클러스터, 없거나 동률이면 첫 발화자를 NURSE. 낮은 신뢰
 *   <li>나머지 중 발화 시간(같으면 글자 수)이 가장 긴 클러스터 → PATIENT, 그 외 → OTHER
 * </ol>
 *
 * <p>등록 음성 임베딩은 기기에만 있어 서버는 클러스터별 유사도만 받는다.
 */
public final class RoleAssigner {

  public static final double DEFAULT_THRESHOLD = 0.5;

  private static final Pattern QUESTION_END =
      Pattern.compile("(\\?|까요?|나요|가요|(?<!주)세요|셨어요|습니까|는지요)[\\s.!?]*$");
  private static final Pattern QUESTION_WORD = Pattern.compile("(어디|언제|어떻게|어떠|얼마나|몇|무슨|뭐|왜|괜찮으)");

  private RoleAssigner() {}

  /** 배정 결과. 배정에 없는 클러스터는 UNKNOWN */
  public record Assignment(Map<Integer, Speaker> roles, boolean enrolled) {
    public boolean lowConfidence() {
      return !enrolled;
    }

    public Speaker roleOf(Integer cluster) {
      Speaker s = roles.get(cluster);
      return s == null ? Speaker.UNKNOWN : s;
    }
  }

  static boolean isQuestion(String text) {
    String t = text.trim();
    return QUESTION_END.matcher(t).find() || QUESTION_WORD.matcher(t).find();
  }

  /**
   * @param nurseSimilarity 클러스터 → 등록 음성 유사도. 등록이 없으면 빈 맵
   */
  public static Assignment assign(
      List<SpeechSegment> segments, Map<Integer, Double> nurseSimilarity, double threshold) {
    List<SpeechSegment> ordered =
        segments.stream().sorted(Comparator.comparingDouble(SpeechSegment::start)).toList();
    List<Integer> clusters =
        new ArrayList<>(
            ordered.stream()
                .map(SpeechSegment::cluster)
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new)));
    if (clusters.isEmpty()) {
      return new Assignment(Map.of(), false);
    }

    Integer bestCluster = null;
    double bestSim = Double.NEGATIVE_INFINITY;
    for (Integer c : clusters) { // 첫 발화 순. 동률이면 앞쪽
      Double sim = nurseSimilarity.get(c);
      if (sim != null && sim > bestSim) {
        bestSim = sim;
        bestCluster = c;
      }
    }

    int nurse;
    boolean enrolled;
    if (bestCluster != null && bestSim >= threshold) {
      nurse = bestCluster;
      enrolled = true;
    } else {
      Map<Integer, Double> ratio = new LinkedHashMap<>();
      for (Integer c : clusters) {
        List<String> texts =
            ordered.stream()
                .filter(s -> c.equals(s.cluster()) && !s.text().isBlank())
                .map(SpeechSegment::text)
                .toList();
        ratio.put(
            c,
            texts.isEmpty()
                ? 0.0
                : (double) texts.stream().filter(RoleAssigner::isQuestion).count() / texts.size());
      }
      double top = ratio.values().stream().mapToDouble(Double::doubleValue).max().orElse(0);
      List<Integer> leaders = clusters.stream().filter(c -> ratio.get(c) == top).toList();
      nurse = top > 0 && leaders.size() == 1 ? leaders.get(0) : clusters.get(0);
      enrolled = false;
    }

    Map<Integer, Speaker> roles = new LinkedHashMap<>();
    roles.put(nurse, Speaker.NURSE);
    List<Integer> rest = clusters.stream().filter(c -> c != nurse).toList();
    if (!rest.isEmpty()) {
      Integer patient = null;
      double bestDur = 0;
      int bestLen = 0;
      for (Integer c : rest) { // 발화 시간, 같으면 글자 수. 동률이면 먼저 말한 쪽
        double dur = 0;
        int len = 0;
        for (SpeechSegment s : ordered) {
          if (c.equals(s.cluster())) {
            dur += s.end() - s.start();
            len += s.text().trim().length();
          }
        }
        if (patient == null || dur > bestDur || (dur == bestDur && len > bestLen)) {
          patient = c;
          bestDur = dur;
          bestLen = len;
        }
      }
      for (Integer c : rest) {
        roles.put(c, c.equals(patient) ? Speaker.PATIENT : Speaker.OTHER);
      }
    }
    return new Assignment(roles, enrolled);
  }
}
