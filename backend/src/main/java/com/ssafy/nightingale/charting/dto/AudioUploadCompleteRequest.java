package com.ssafy.nightingale.charting.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

/** Android가 RustFS 업로드를 마친 뒤 백엔드에 검증을 요청할 때 보내는 값. */
public record AudioUploadCompleteRequest(
    @Schema(
            description =
                "업로드 URL 발급 때 보낸 것과 같은 SHA-256 base64(44자). complete 단계에서 저장소 객체의 체크섬과"
                    + " 대조한다. 발급 때 보내지 않았으면 null",
            example = "47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU=",
            nullable = true)
        @Pattern(regexp = AudioUploadCreateRequest.SHA256_BASE64_PATTERN)
        String checksum,
    @Schema(description = "앱이 측정한 음성 길이(ms). 서버가 미디어를 분석하지 않는 한 신뢰값", example = "154000")
        @NotNull
        @Positive
        Long durationMs) {}
