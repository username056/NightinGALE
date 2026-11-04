package com.ssafy.nightingale.charting.dto;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** 음성 업로드 checksum 은 SHA-256 base64(44자)만 받는다. DTO 검증만 Validator 로 따로 확인한다. */
class AudioChecksumValidationTest {

  /** 빈 파일의 SHA-256 을 base64 로 쓴 값. */
  private static final String SHA256_BASE64 = "47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU=";

  /** 같은 다이제스트를 hex 로 쓴 값. 형식이 달라 거절돼야 한다. */
  private static final String SHA256_HEX =
      "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";

  private static ValidatorFactory factory;
  private static Validator validator;

  @BeforeAll
  static void setUp() {
    factory = Validation.buildDefaultValidatorFactory();
    validator = factory.getValidator();
  }

  @AfterAll
  static void tearDown() {
    factory.close();
  }

  @Test
  void uploadCreateAcceptsBase64Checksum() {
    assertThat(validator.validate(createRequest(SHA256_BASE64))).isEmpty();
  }

  /** 체크섬이 업로드 URL 서명에 들어가 저장소가 내용을 검사하므로 발급 때는 필수(S15P31C101-541) */
  @Test
  void uploadCreateRejectsMissingChecksum() {
    assertThat(validator.validate(createRequest(null)))
        .extracting(violation -> violation.getPropertyPath().toString())
        .containsExactly("checksum");
  }

  @Test
  void uploadCreateRejectsHexChecksum() {
    assertThat(validator.validate(createRequest(SHA256_HEX)))
        .extracting(violation -> violation.getPropertyPath().toString())
        .containsExactly("checksum");
  }

  @Test
  void uploadCompleteAcceptsBase64Checksum() {
    assertThat(validator.validate(new AudioUploadCompleteRequest(SHA256_BASE64, 154000L)))
        .isEmpty();
  }

  /** complete 의 체크섬은 선택. 대조는 서버가 발급 때 저장한 값으로 함 */
  @Test
  void uploadCompleteAcceptsMissingChecksum() {
    assertThat(validator.validate(new AudioUploadCompleteRequest(null, 154000L))).isEmpty();
  }

  @Test
  void uploadCompleteRejectsHexChecksum() {
    assertThat(validator.validate(new AudioUploadCompleteRequest(SHA256_HEX, 154000L)))
        .extracting(violation -> violation.getPropertyPath().toString())
        .containsExactly("checksum");
  }

  private static AudioUploadCreateRequest createRequest(String checksum) {
    return new AudioUploadCreateRequest(UUID.randomUUID(), "audio/mp4", 2480123L, checksum);
  }
}
