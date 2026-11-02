package com.ssafy.nightingale.charting.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.util.UUID;

/** Android가 RustFS 업로드 URL을 발급받을 때 보내는 메타데이터. */
public record AudioUploadCreateRequest(
    @Schema(description = "앱이 생성한 업로드 재시도 중복 방지 ID") @NotNull UUID clientUploadId,
    @Schema(description = "허용된 음성 MIME 타입", example = "audio/mp4")
        @NotBlank
        @Pattern(regexp = "^audio/(mp4|mpeg|aac|ogg|webm|x-m4a)$")
        String mimeType,
    @Schema(description = "업로드 예정 크기(byte), 최대 100 MiB", example = "2480123")
        @NotNull
        @Positive
        @Max(MAX_UPLOAD_SIZE_BYTES)
        Long sizeBytes,
    @Schema(
            description =
                "파일 SHA-256 다이제스트의 base64(44자). S3 x-amz-checksum-sha256 헤더와 같은 형식으로, 업로드"
                    + " URL 서명에 넣어 저장소가 업로드 때 검사한다. 계산하지 않으면 null",
            example = "47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU=",
            nullable = true)
        @Pattern(regexp = SHA256_BASE64_PATTERN)
        String checksum) {

  public static final long MAX_UPLOAD_SIZE_BYTES = 100L * 1024 * 1024;

  /** SHA-256(32바이트)을 패딩 포함 base64 로 쓴 44자. */
  public static final String SHA256_BASE64_PATTERN = "^[A-Za-z0-9+/]{43}=$";
}
