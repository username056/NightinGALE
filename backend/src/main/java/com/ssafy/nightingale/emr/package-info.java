/**
 * EMR 연동 경계. 기존 EMR 데이터(환자 명단·입원정보·처방·측정값)는 {@code EmrAdapter} 인터페이스로만 읽고 쓴다(차팅 계획서 설계 원칙 1).
 *
 * <p>구현체는 Mock EMR(backend/mock-emr)을 HTTP 로 부른다. 주소는 {@code nightingale.emr.base-url}. 실제 EMR 이
 * 생기면 구현체만 바꾼다. EMR 전송이 실패해도 기록은 '확정' 상태로 남기고 다시 보낸다.
 */
package com.ssafy.nightingale.emr;
