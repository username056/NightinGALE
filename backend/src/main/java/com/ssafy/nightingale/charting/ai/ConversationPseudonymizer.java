package com.ssafy.nightingale.charting.ai;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 발화 속 환자 이름 가명 처리와 결과 후검증
 *
 * <ul>
 *   <li>매칭된 환자 전체 이름 → {@value #PATIENT_TOKEN}
 *   <li>같은 병동 다른 입원 환자 전체 이름 → {@value #OTHER_PATIENT_TOKEN}. 같은 병동 안 오매칭·다인실 다른 환자 이름 전송 방지
 *   <li>긴 이름부터 치환: 한 이름이 다른 이름을 포함할 때 짧은 이름이 먼저 일부만 바꾸는 것 방지
 *   <li>연도까지 있는 전체 날짜(생년월일 등) → {@value #DATE_TOKEN}, 병실 번호("303호") → {@value #ROOM_TOKEN}. 라운딩마다
 *       하는 환자 확인 절차에서 매번 나오는 식별 정보
 *   <li>미처리(알려진 한계): 다른 병동 환자로 오매칭, 이름 일부("영희님"), STT 오인식, 보호자 등 환자 아닌 사람 이름, 연도 없는 날짜·나이·진단 등 자유
 *       텍스트
 * </ul>
 */
public final class ConversationPseudonymizer {

  public static final String PATIENT_TOKEN = "[PATIENT]";
  public static final String OTHER_PATIENT_TOKEN = "[OTHER_PATIENT]";
  public static final String DATE_TOKEN = "[DATE]";
  public static final String ROOM_TOKEN = "[ROOM]";

  private static final List<String> TOKENS =
      List.of(PATIENT_TOKEN, OTHER_PATIENT_TOKEN, DATE_TOKEN, ROOM_TOKEN);

  /** 연도까지 있는 날짜. 연도 없는 날짜("3월 9일부터")는 증상 시점으로 쓰여 그대로 둠 */
  private static final Pattern FULL_DATE =
      Pattern.compile(
          "\\d{4}\\s*년\\s*\\d{1,2}\\s*월\\s*\\d{1,2}\\s*일|\\d{4}\\s*[./-]\\s*\\d{1,2}\\s*[./-]\\s*\\d{1,2}");

  /**
   * 병실 번호("303호", "303 호실")
   *
   * <ul>
   *   <li>3~4자리만: "통증 5/10 호소" 같은 점수 뒤 숫자 오탐 줄임
   *   <li>호로 시작하는 간호 용어 제외: 호소·호흡·호전·호출·호칭·호응
   * </ul>
   */
  private static final Pattern ROOM = Pattern.compile("\\d{3,4}\\s*호(?![소흡전출칭응])실?");

  /** 이름 → 토큰. 긴 이름 먼저 */
  private final Map<String, String> replacements;

  private ConversationPseudonymizer(Map<String, String> replacements) {
    this.replacements = replacements;
  }

  /**
   * @param patientName 매칭된 환자 이름. 비어 있으면 안 됨(호출자가 먼저 확인)
   * @param otherPatientNames 같은 병동 다른 입원 환자 이름. 매칭 환자와 같은 이름·빈 값은 무시
   */
  public static ConversationPseudonymizer of(
      String patientName, Collection<String> otherPatientNames) {
    String patient = patientName.strip();
    Map<String, String> byName = new LinkedHashMap<>();
    byName.put(patient, PATIENT_TOKEN);
    for (String other : otherPatientNames) {
      if (other == null || other.isBlank()) {
        continue;
      }
      byName.putIfAbsent(other.strip(), OTHER_PATIENT_TOKEN);
    }
    List<String> names = new ArrayList<>(byName.keySet());
    names.sort(Comparator.comparingInt(String::length).reversed());
    Map<String, String> ordered = new LinkedHashMap<>();
    for (String name : names) {
      ordered.put(name, byName.get(name));
    }
    return new ConversationPseudonymizer(ordered);
  }

  public String mask(String text) {
    if (text == null) {
      return null;
    }
    String masked = text;
    for (Map.Entry<String, String> entry : replacements.entrySet()) {
      masked = masked.replace(entry.getKey(), entry.getValue());
    }
    masked = FULL_DATE.matcher(masked).replaceAll(Matcher.quoteReplacement(DATE_TOKEN));
    return ROOM.matcher(masked).replaceAll(Matcher.quoteReplacement(ROOM_TOKEN));
  }

  /** 출력 후검증: 토큰, 명단의 이름, 전체 날짜·병실 번호가 남아 있으면 true(#545 환자 정보는 필드 텍스트에 넣지 않음) */
  public boolean containsPatientInfo(String value) {
    for (String token : TOKENS) {
      if (value.contains(token)) {
        return true;
      }
    }
    if (FULL_DATE.matcher(value).find() || ROOM.matcher(value).find()) {
      return true;
    }
    for (String name : replacements.keySet()) {
      if (value.contains(name)) {
        return true;
      }
    }
    return false;
  }
}
