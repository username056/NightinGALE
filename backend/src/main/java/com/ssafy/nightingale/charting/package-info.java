/**
 * 간호 차팅 파이프라인(차팅 계획서 F1~F4). {@code Visit}, {@code RecordingSession}, {@code Utterance}(수정 불가 원본),
 * {@code ChartDraft}·{@code ChartItem}(근거 발화 ID 필수), {@code NursingRecord}·{@code RecordRevision},
 * {@code Consent}.
 *
 * <p>흐름: 녹음 업로드(객체 저장소, DB 는 키만) → STT·화자 분리 → 환자 식별 결합(불확실하면 '확인 필요') → LLM 초안(JSON) → 간호사 검토·확정 →
 * {@code emr} 로 내보내기. 근거 발화 없는 항목은 저장 단계에서 막는다. 상태 흐름: 녹음 중 → 업로드 완료 → 전사 완료 → (확인 필요) → 초안 → 검토 중
 * → 확정 → EMR 전송 완료.
 */
package com.ssafy.nightingale.charting;
