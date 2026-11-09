package com.ssafy.nightingale.charting.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.net.URI;
import java.time.Instant;

/**
 * 원본 음성 재생 URL
 *
 * <ul>
 *   <li>객체 키·RustFS 인증 정보 미포함
 *   <li>URL 자체가 열람 권한. 앱·서버 로그와 캐시에 남기지 않음
 * </ul>
 */
public record AudioPlaybackResponse(
    @Schema(description = "서명된 GET URL. 재생 버튼을 누를 때 받아 바로 사용") URI playbackUrl,
    @Schema(description = "URL 만료 시각. 지나면 저장소가 403, 한 번 다시 발급") Instant expiresAt) {}
