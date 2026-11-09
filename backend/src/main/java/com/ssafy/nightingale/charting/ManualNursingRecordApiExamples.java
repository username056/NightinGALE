package com.ssafy.nightingale.charting;

/** Swagger 예시. */
final class ManualNursingRecordApiExamples {

  static final String REQUEST =
      """
      {
        "clientRecordId":"aa4d6f9e-50a9-4bc6-b6c8-c2daed9b3871",
        "emrPatientId":"P-0003",
        "recordedAt":"2026-11-09T06:30:00Z",
        "fields":[
          {"fieldKey":"focus","value":"두통"},
          {"fieldKey":"data","value":"통증 점수 4점"}
        ]
      }
      """;

  static final String RESPONSE = "{\"recordId\":\"EMR-REC-0001\"}";

  private ManualNursingRecordApiExamples() {}
}
