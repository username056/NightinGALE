package com.ssafy.nightingale.charting;

/** 환자 EMR 간호기록 목록 Swagger 예시 */
final class EmrNursingRecordApiExamples {

  static final String LIST =
      """
      [
        {
          "recordId": "EMR-REC-1017",
          "templateType": "FALL_FOLLOWUP",
          "templateName": "낙상 후속 기록",
          "recordedAt": "2026-11-12T12:44:00Z",
          "authorStaffId": "N-002",
          "authorName": "간호사 B",
          "source": "NIGHTINGALE",
          "fields": [
            {"fieldKey":"focus","label":"Focus","value":"낙상"},
            {"fieldKey":"data","label":"D (Data)","value":"침상 옆 바닥에 앉아 있음"},
            {"fieldKey":"action","label":"A (Action)","value":""},
            {"fieldKey":"response","label":"R (Response)","value":""}
          ]
        },
        {
          "recordId": "EMR-REC-1003",
          "templateType": "ROUNDING",
          "templateName": "라운딩",
          "recordedAt": "2026-11-10T17:10:00Z",
          "authorStaffId": "N-002",
          "authorName": "간호사 B",
          "source": "EMR",
          "fields": [
            {"fieldKey":"focus","label":"Focus","value":"수면 장애"},
            {"fieldKey":"data","label":"D (Data)","value":"01시 깨어 침상에 앉아 있음."},
            {"fieldKey":"action","label":"A (Action)","value":"따뜻한 물을 드리고 조명을 낮춤."},
            {"fieldKey":"response","label":"R (Response)","value":"02시 잠듦."}
          ]
        }
      ]
      """;

  static final String UNAUTHORIZED =
      """
      {"type":"about:blank","title":"Unauthorized","status":401,"detail":"로그인이 필요합니다. 토큰이 없거나 만료되었습니다.","code":"COMMON_UNAUTHORIZED"}
      """;

  static final String NOT_FOUND =
      """
      {"type":"about:blank","title":"Not Found","status":404,"detail":"환자를 찾을 수 없습니다.","code":"PATIENT_NOT_FOUND"}
      """;

  static final String EMR_UNAVAILABLE =
      """
      {"type":"about:blank","title":"Service Unavailable","status":503,"detail":"EMR 이 응답하지 않아 처리할 수 없습니다.","code":"EMR_UNAVAILABLE"}
      """;

  private EmrNursingRecordApiExamples() {}
}
