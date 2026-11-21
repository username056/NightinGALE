/**
 * 서버 처리 접수(B): 앱이 원본 음성과 기기 화자 분리 구간만 보내면 서버가 STT → 화자 붙이기 → 역할 배정 → 발화 변환을 하고 기존 접수({@code
 * CaptureService})로 넘긴다. 규칙은 android speech-core(Merge·RoleAssign·ToCapture)와 ai/stt-eval 과 같다
 * (ai/stt-eval/parity 테스트 벡터).
 */
package com.ssafy.nightingale.charting.pipeline;
