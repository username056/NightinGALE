package com.ssafy.nightingale.charting.dto;

import com.ssafy.nightingale.charting.AudioAssetStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.net.URI;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * 업로드 URL 발급 결과
 *
 * <ul>
 *   <li>UPLOAD_PENDING: uploadUrl 에 uploadHeaders 를 그대로 붙여 PUT
 *   <li>READY: 같은 업로드 ID 로 이미 완료된 자산. URL 없음. 바로 Capture 접수
 *   <li>status 는 요청 시점 기준. 최종 상태는 complete 응답으로 확인
 * </ul>
 */
public record AudioUploadCreateResponse(
    @Schema(description = "백엔드가 발급한 음성 자산 ID") UUID audioAssetId,
    @Schema(description = "UPLOAD_PENDING 또는 READY", example = "UPLOAD_PENDING")
        AudioAssetStatus status,
    @Schema(description = "제한시간 업로드 URL. READY 면 null", nullable = true) URI uploadUrl,
    @Schema(description = "uploadUrl 만료 시각(UTC). READY 면 null", nullable = true) Instant expiresAt,
    @Schema(
            description =
                "PUT 에 그대로 붙일 헤더(Content-Type, x-amz-checksum-sha256 등). Content-Length 는 HTTP"
                    + " 클라이언트가 파일 크기로 넣는다. READY 면 null",
            example =
                "{\"content-type\": \"audio/mp4\", \"x-amz-checksum-sha256\": \"47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU=\"}",
            nullable = true)
        Map<String, String> uploadHeaders) {

  public static AudioUploadCreateResponse pending(
      UUID audioAssetId, URI uploadUrl, Instant expiresAt, Map<String, String> uploadHeaders) {
    return new AudioUploadCreateResponse(
        audioAssetId, AudioAssetStatus.UPLOAD_PENDING, uploadUrl, expiresAt, uploadHeaders);
  }

  public static AudioUploadCreateResponse ready(UUID audioAssetId) {
    return new AudioUploadCreateResponse(audioAssetId, AudioAssetStatus.READY, null, null, null);
  }
}
