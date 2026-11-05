package com.ssafy.nightingale.charting.ai;

import com.ssafy.nightingale.charting.Speaker;

/**
 * GMS 로 보내는 발화 하나
 *
 * <ul>
 *   <li>alias: Capture 안 시간순 별칭(u1, u2…). 원본 utteranceId UUID 대신 사용
 *   <li>text: 환자 이름 마스킹을 마친 문장
 *   <li>전송 형식은 JSON 배열(GmsFdarModelClient). 문장 속 개행·대괄호가 다른 발화로 보이지 않게 함
 * </ul>
 */
public record ConversationLine(String alias, Speaker speaker, String text) {}
