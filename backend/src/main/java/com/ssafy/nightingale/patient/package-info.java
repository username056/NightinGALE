/**
 * 환자 참조. 환자 원본(이름·진단·처방)은 EMR 이 원천이고 여기는 {@code emrPatientId} 를 태그에 연결하는 {@code PatientLink}(연결
 * 시작·종료 시각) 만 둔다(차팅 계획서 데이터 모델). 고위험 여부는 EMR 값을 읽어 쓰고 저장하지 않는다. 외출 허가 등록·해제({@code POST
 * /api/patients/{id}/leave})도 여기.
 *
 * <p>환자 정보가 필요하면 {@code emr} 패키지의 어댑터로 조회한다. 로그에는 이름 대신 가명 ID 를 쓴다.
 */
package com.ssafy.nightingale.patient;
