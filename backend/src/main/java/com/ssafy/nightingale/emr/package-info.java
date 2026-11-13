/**
 * EMR 연동 경계. 기존 EMR 데이터(직원 계정, 환자 명단)는 {@code client} 의 인터페이스({@code EmrStaffClient}, {@code
 * EmrPatientClient})로만 읽는다(차팅 계획서 설계 원칙 1). 구현체는 Mock EMR(backend/mock-emr)을 HTTP 로 부른다. 주소는 {@code
 * nightingale.emr.base-url}. 실제 EMR 이 생기면 구현체만 바꾼다.
 *
 * <p>환자 명단은 {@code service.EmrPatientService} 가 병동별로 메모리에만 두고 다른 도메인에 준다. 이름·진단은 DB 에 저장하지 않는다. EMR
 * 이 응답하지 않으면 마지막 명단을 {@code emrStale} 로 표시해 계속 쓴다. 로그인은 마지막 값으로 버틸 수 없어 503 이다. {@code
 * service.EmrRosterRefresher} 가 {@code nightingale.emr.refresh-interval}(기본 30초)마다 메모리에 있는 병동을 다시
 * 읽고, 바뀐 환자를 {@code patient.changed} 로 알린다(EMR-03).
 *
 * <p>간호기록 저장(MEMR-05)은 차팅이 {@code EmrNursingRecordClient} 로 보낸다. 전송이 실패해도 기록은 '확정' 상태로 남기고 다시 보낸다.
 * 간호기록 목록(MEMR-06)은 차팅이 {@code EmrNursingRecordReader} 로 요청마다 읽는다(대시보드의 환자 간호기록). 저장하지 않는다.
 */
package com.ssafy.nightingale.emr;
