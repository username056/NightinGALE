package com.ssafy.nightingale.charting.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class ConversationPseudonymizerTest {

  private final ConversationPseudonymizer pseudonymizer =
      ConversationPseudonymizer.of("김영희", List.of("박순자", "김영희", " ", "김영"));

  @Test
  void matchedPatientAndOtherWardPatientsGetDifferentTokens() {
    assertThat(pseudonymizer.mask("김영희님, 옆 침대 박순자님도 괜찮으세요?"))
        .isEqualTo("[PATIENT]님, 옆 침대 [OTHER_PATIENT]님도 괜찮으세요?");
  }

  @Test
  void longerNamesAreReplacedBeforeNamesTheyContain() {
    assertThat(pseudonymizer.mask("김영 할머니, 김영희 할머니"))
        .isEqualTo("[OTHER_PATIENT] 할머니, [PATIENT] 할머니");
  }

  @Test
  void partialNamesAndNonPatientNamesStayAsTheyAre() {
    assertThat(pseudonymizer.mask("영희 할머니, 박간호사가 왔어요")).isEqualTo("영희 할머니, 박간호사가 왔어요");
  }

  @Test
  void birthDateAndRoomNumberFromThePatientCheckAreMasked() {
    assertThat(pseudonymizer.mask("김영희. 1941년 3월 9일.")).isEqualTo("[PATIENT]. [DATE].");
    assertThat(pseudonymizer.mask("네, 303호 김영희 님 맞으세요. 1941.03.09 생"))
        .isEqualTo("네, [ROOM] [PATIENT] 님 맞으세요. [DATE] 생");
  }

  @Test
  void nursingTermsStartingWithHoAreNotRoomNumbers() {
    String charted = "통증 5/10 호소함. NRS 10 호소, 120 호흡, 300 호전 없음, 1204 호출함";

    assertThat(pseudonymizer.mask(charted)).isEqualTo(charted);
    assertThat(pseudonymizer.containsPatientInfo(charted)).isFalse();
  }

  @Test
  void datesWithoutYearAndBreathingAreLeftAlone() {
    assertThat(pseudonymizer.mask("3월 9일부터 기침, 호흡 20회, 혈압 152/88"))
        .isEqualTo("3월 9일부터 기침, 호흡 20회, 혈압 152/88");
  }

  @Test
  void postCheckCatchesTokensAndAnyRosterName() {
    assertThat(pseudonymizer.containsPatientInfo("[PATIENT] 두통 호소함.")).isTrue();
    assertThat(pseudonymizer.containsPatientInfo("[OTHER_PATIENT] 두통 호소함.")).isTrue();
    assertThat(pseudonymizer.containsPatientInfo("박순자 두통 호소함.")).isTrue();
    assertThat(pseudonymizer.containsPatientInfo("[ROOM] 환자 두통 호소함.")).isTrue();
    assertThat(pseudonymizer.containsPatientInfo("303호 환자 두통 호소함.")).isTrue();
    assertThat(pseudonymizer.containsPatientInfo("두통 호소함.")).isFalse();
  }
}
