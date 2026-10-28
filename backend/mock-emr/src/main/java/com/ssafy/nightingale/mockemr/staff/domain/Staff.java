package com.ssafy.nightingale.mockemr.staff.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** EMR 직원 계정. 비밀번호는 시연용 평문이라 응답에 넣지 않는다. */
public record Staff(
    String staffId, String loginId, String password, String name, StaffRole role, String wardId) {

  /**
   * 비밀번호가 맞는지. 길이와 상관없이 바이트를 끝까지 비교한다. 지금은 요청 검증({@code @NotBlank})이 null 을 막지만, 다른 곳에서 불러도 터지지 않게
   * null 이면 틀린 것으로 본다.
   */
  public boolean passwordMatches(String candidate) {
    if (candidate == null) {
      return false;
    }
    return MessageDigest.isEqual(
        password.getBytes(StandardCharsets.UTF_8), candidate.getBytes(StandardCharsets.UTF_8));
  }
}
