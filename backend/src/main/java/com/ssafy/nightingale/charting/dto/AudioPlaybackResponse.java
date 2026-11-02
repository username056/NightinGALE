package com.ssafy.nightingale.charting.dto;

import java.net.URI;
import java.time.Instant;

/** 프론트가 원본 음성을 재생할 때 받는 단기 서명 URL. RustFS 인증 정보는 포함하지 않는다. */
public record AudioPlaybackResponse(URI playbackUrl, Instant expiresAt) {}
