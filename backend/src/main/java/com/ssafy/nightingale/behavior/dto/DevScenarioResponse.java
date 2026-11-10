package com.ssafy.nightingale.behavior.dto;

import java.time.LocalDate;

/**
 * @param from 첫 날
 * @param to 마지막 날
 * @param rows 넣은 하루 집계 수
 * @param findings 남긴 판정 수
 * @param published 표시 모듈(pattern)이 받은 판정 수
 */
public record DevScenarioResponse(
    LocalDate from, LocalDate to, int rows, int findings, int published) {}
