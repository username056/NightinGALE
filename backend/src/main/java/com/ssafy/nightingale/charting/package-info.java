/**
 * 간호 차팅 V3 저장 모델.
 *
 * <p>흐름: RustFS 원본 음성({@code AudioAsset}) → 접수({@code Capture}) → 시간순 화자 분리 STT({@code Utterance})
 * → 환자 매칭과 GMS 초안({@code Draft}, {@code DraftField}) → 근거 발화·음성 구간({@code DraftFieldEvidence}) →
 * 간호사 검토·확정·복사 또는 EMR 전송.
 *
 * <p>원본 음성 바이트는 DB에 저장하지 않으며, 후보 태그는 가까운 순서를 유지한다. 환자 매칭이 불확실하면 {@code REVIEW_REQUIRED}로 저장하고 간호사가
 * 환자를 지정하기 전에는 확정하지 않는다. 초안과 필드는 확정 후에도 처리 상태를 남기며, 원문·음성의 보존 및 삭제 시점은 별도 정책으로 정한다.
 */
package com.ssafy.nightingale.charting;
