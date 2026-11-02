package com.ssafy.nightingale.charting.dto;

import com.ssafy.nightingale.charting.AudioAssetStatus;
import java.util.UUID;

/** 업로드 완료 검증을 거친 음성 자산 상태. */
public record AudioAssetResponse(UUID audioAssetId, AudioAssetStatus status, long durationMs) {}
