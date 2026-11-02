package com.ssafy.nightingale.fall.scoring;

import com.ssafy.nightingale.fall.detect.Sample;
import java.util.List;

/**
 * FD-02 요청. 태그 버퍼의 최근 2초 원본(50Hz 면 100샘플). 리샘플링·필터는 AI 가 한다.
 *
 * @param placement 착용 위치. 모델이 착용 조건과 묶여 배포되므로 같이 보낸다
 * @param rangeG 측정 범위(±g). 포화 판단에 쓴다
 * @param samples 순번 오름차순. 빠진 순번이 있으면 AI 가 결측으로 처리한다
 */
public record ScoreRequest(
    String tagId, String bootId, String placement, int rangeG, List<Sample> samples) {}
