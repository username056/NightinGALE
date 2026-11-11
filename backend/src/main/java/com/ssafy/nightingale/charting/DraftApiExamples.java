package com.ssafy.nightingale.charting;

/** 초안 검토 API의 OpenAPI 예제. 공용 fixture와 같은 계약을 유지한다. */
final class DraftApiExamples {

  static final String REVIEW =
      """
      {
        "draftId": "11111111-1111-1111-1111-111111111111",
        "captureId": "22222222-2222-2222-2222-222222222222",
        "staffId": "N-001",
        "version": 3,
        "status": "DRAFT",
        "templateType": "ROUNDING",
        "alertId": null,
        "confirmedAt": null,
        "confirmedBy": null,
        "copiedAt": null,
        "copiedBy": null,
        "patientMatch": {
          "status": "MATCHED",
          "method": "TAG_PROXIMITY",
          "patientId": "P-0001",
          "reason": "가장 가까운 환자 태그와 일치",
          "candidates": [
            {"tagId":"patient-tag-01","patientId":"P-0001","displayName":"김환자","roomName":"305호","bedNo":2},
            {"tagId":"patient-tag-99","patientId":null,"displayName":null,"roomName":null,"bedNo":null}
          ]
        },
        "audio": {
          "audioAssetId": "33333333-3333-3333-3333-333333333333",
          "available": true,
          "durationMs": 15000
        },
        "utterances": [
          {
            "utteranceId":"44444444-4444-4444-4444-444444444444",
            "sequence":1,
            "speakerLabel":"SPEAKER_1",
            "speaker":"PATIENT",
            "startMs":0,
            "endMs":3200,
            "text":"오늘 아침부터 머리가 아파요.",
            "confidence":0.94,
            "annotations":[]
          }
        ],
        "fields": [
          {"fieldKey":"focus","label":"Focus","value":"두통","required":true,"source":"LLM","evidence":[{"utteranceId":"44444444-4444-4444-4444-444444444444","startMs":0,"endMs":3200}]},
          {"fieldKey":"data","label":"D (Data)","value":"오늘 아침부터 두통을 호소함.","required":false,"source":"LLM","evidence":[{"utteranceId":"44444444-4444-4444-4444-444444444444","startMs":0,"endMs":3200}]},
          {"fieldKey":"action","label":"A (Action)","value":null,"required":false,"source":null,"evidence":[]},
          {"fieldKey":"response","label":"R (Response)","value":null,"required":false,"source":null,"evidence":[]}
        ],
        "warnings": [],
        "copyText": null
      }
      """;

  static final String PATIENT_REQUEST =
      """
      {"version":3,"patientId":"P-0002"}
      """;

  static final String FIELDS_REQUEST =
      """
      {"version":3,"fields":[{"fieldKey":"data","value":"두통을 호소함. 부종 없음."},{"fieldKey":"response","value":null}]}
      """;

  static final String UPDATED =
      """
      {"draftId":"11111111-1111-1111-1111-111111111111","version":4,"status":"DRAFT","updatedAt":"2026-11-04T02:00:00Z"}
      """;

  static final String CONFIRMED =
      """
      {"draftId":"11111111-1111-1111-1111-111111111111","status":"CONFIRMED","confirmedAt":"2026-11-06T02:00:00Z","confirmedBy":"N-0001"}
      """;

  static final String DISCARDED =
      """
      {"draftId":"11111111-1111-1111-1111-111111111111","discardedAt":"2026-11-09T06:30:00Z"}
      """;

  static final String COPIED =
      """
      {"draftId":"11111111-1111-1111-1111-111111111111","status":"COPIED","copiedAt":"2026-11-06T02:10:00Z","copiedBy":"N-0001"}
      """;

  static final String RESEND_REQUESTED =
      """
      {"draftId":"11111111-1111-1111-1111-111111111111","status":"SEND_UNKNOWN","resendRequestedAt":"2026-11-07T02:10:00Z","resendRequestedBy":"N-0001"}
      """;

  static final String INVALID_FIELD =
      """
      {"type":"about:blank","title":"Bad Request","status":400,"detail":"차팅 양식에 없는 필드입니다.","code":"CHARTING_DRAFT_FIELD_UNKNOWN","details":{"fieldKey":"unknown"}}
      """;

  static final String FORBIDDEN =
      """
      {"type":"about:blank","title":"Forbidden","status":403,"detail":"권한이 없습니다.","code":"COMMON_FORBIDDEN"}
      """;

  static final String NOT_FOUND =
      """
      {"type":"about:blank","title":"Not Found","status":404,"detail":"초안을 찾을 수 없습니다.","code":"CHARTING_DRAFT_NOT_FOUND"}
      """;

  static final String CONFLICT =
      """
      {"type":"about:blank","title":"Conflict","status":409,"detail":"초안이 다른 요청에서 수정되었습니다. 최신 초안을 다시 조회하세요.","code":"CHARTING_DRAFT_VERSION_CONFLICT","details":{"expectedVersion":3,"currentVersion":4}}
      """;

  static final String UNAUTHORIZED =
      """
      {"type":"about:blank","title":"Unauthorized","status":401,"detail":"로그인이 필요합니다. 토큰이 없거나 만료되었습니다.","code":"COMMON_UNAUTHORIZED"}
      """;

  static final String EMR_UNAVAILABLE =
      """
      {"type":"about:blank","title":"Service Unavailable","status":503,"detail":"EMR 이 응답하지 않아 처리할 수 없습니다.","code":"EMR_UNAVAILABLE"}
      """;

  static final String PATIENT_LIST =
      """
      [
        {
          "draftId":"11111111-1111-1111-1111-111111111111",
          "captureId":"22222222-2222-2222-2222-222222222222",
          "version":3,
          "status":"DRAFT",
          "templateType":"ROUNDING",
          "capturedAt":"2026-11-05T05:20:00Z",
          "confirmedAt":null,
          "fields":[
            {"fieldKey":"focus","value":"오심"},
            {"fieldKey":"data","value":"식사 후 메스꺼움 호소."},
            {"fieldKey":"action","value":"침상 머리 30도 올림."},
            {"fieldKey":"response","value":null}
          ]
        }
      ]
      """;

  static final String INVALID_LIST_QUERY =
      """
      {"type":"about:blank","title":"Bad Request","status":400,"detail":"요청 값이 비었거나 형식이 틀렸습니다.","code":"COMMON_INVALID_REQUEST","details":{"date":"today"}}
      """;

  private DraftApiExamples() {}
}
