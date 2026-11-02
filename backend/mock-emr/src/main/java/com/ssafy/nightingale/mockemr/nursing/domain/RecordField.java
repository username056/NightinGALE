package com.ssafy.nightingale.mockemr.nursing.domain;

/** 간호기록의 칸 하나. 우리 서버 초안의 칸({@code DraftFieldDto})과 같은 모양이다. */
public record RecordField(String key, String value) {}
