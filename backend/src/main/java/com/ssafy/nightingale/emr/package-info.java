/**
 * EMR 연동 경계. 기존 EMR 데이터(환자 명단·입원정보·처방·측정값)는 {@code EmrAdapter} 인터페이스로만 읽고 쓴다(차팅 계획서 설계 원칙 1).
 *
 * <ul>
 *   <li>{@code mock}: 인메모리·JSON 가상 환자. 기본값
 *   <li>{@code fhir}: HAPI FHIR 등 FHIR R4 서버. 확정 기록은 {@code DocumentReference}·{@code
 *       Observation}·{@code Consent} 로 전송
 * </ul>
 *
 * <p>구현체는 {@code nightingale.emr.mode} 로 고른다. 실제 EMR 이 생기면 구현체만 추가한다. EMR 전송이 실패해도 기록은 '확정' 상태로 남기고
 * 다시 보낸다.
 */
package com.ssafy.nightingale.emr;
