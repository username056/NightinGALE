package com.ssafy.nightingale.nurse.dto;

import java.time.Instant;

public record LoginResponse(
    String accessToken, String tokenType, Instant expiresAt, NurseResponse nurse) {}
