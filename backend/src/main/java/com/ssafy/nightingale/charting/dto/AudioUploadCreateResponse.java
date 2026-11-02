package com.ssafy.nightingale.charting.dto;

import java.net.URI;
import java.time.Instant;
import java.util.UUID;

/** 백엔드가 발급한 음성 자산 ID와 제한시간 RustFS 업로드 URL. */
public record AudioUploadCreateResponse(UUID audioAssetId, URI uploadUrl, Instant expiresAt) {}
