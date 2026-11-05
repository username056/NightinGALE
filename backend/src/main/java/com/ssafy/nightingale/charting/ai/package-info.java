/**
 * 구술 발화 → FDAR 초안 추출(#319)
 *
 * <ul>
 *   <li>입력: Capture 의 시간순 발화 + 매칭된 환자 이름(마스킹용)
 *   <li>처리: 환자 전체 이름 치환 → 짧은 별칭(u1, u2…) 부여 → GMS 호출 → 근거 별칭·출력 후검증
 *   <li>DB 저장·환자 매칭 없음. 저장은 {@code DraftGenerationService}(#320), 매칭은 {@code PatientMatcher}(#322)
 *   <li>자동 재시도 없음. 실패는 {@link com.ssafy.nightingale.charting.ai.FdarExtractionException} 의 유형으로 전달
 * </ul>
 */
package com.ssafy.nightingale.charting.ai;
