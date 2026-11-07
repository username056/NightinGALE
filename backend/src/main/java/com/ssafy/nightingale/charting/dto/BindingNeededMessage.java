package com.ssafy.nightingale.charting.dto;

import java.util.UUID;

/**
 * {@code charting.binding.needed} payload. ID 만 담음(발화 원문·환자 이름 없음)
 *
 * @param dictationId 웹 정의의 구술 ID = 접수(capture) ID
 * @param draftId 그 접수의 초안. 앱이 바로 초안을 조회하도록 함께 보냄
 */
public record BindingNeededMessage(UUID dictationId, UUID draftId) {}
