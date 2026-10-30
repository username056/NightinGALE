package com.ssafy.nightingale.nurse.domain;

/**
 * 로그인한 간호사. 토큰에서 꺼내며 컨트롤러에서 {@code @AuthenticationPrincipal NurseRef} 로 받는다(차팅 쪽 작성자·처리자).
 *
 * @param staffId EMR 직원 ID (예: N-001)
 * @param role EMR 역할 (NURSE, HEAD_NURSE)
 * @param shift 로그인 때 정한 근무조. 인계(Handover)의 근무조로 쓴다
 */
public record NurseRef(String staffId, String name, String role, String wardId, Shift shift) {}
