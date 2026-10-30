package com.ssafy.nightingale.emr.client;

/** EMR 이 확인해 준 직원. Mock EMR MEMR-01 응답과 같은 필드. */
public record EmrStaff(String staffId, String name, String role, String wardId) {}
