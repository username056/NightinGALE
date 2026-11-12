package com.ssafy.nightingale.charting;

/**
 * {@link CaptureController} OpenAPI 예제. 요청 예제는 공유 fixture({@code
 * docs/api/fixtures/capture-create-request.json})와 같아야 하며 CaptureApiTest 가 비교한다.
 */
final class CaptureApiExamples {

  static final String REQUEST =
      """
      {
        "clientCaptureId": "7b8c9d0e-1f2a-4b3c-8d4e-5f6a7b8c9d0e",
        "capturedAt": "2026-11-03T05:12:30Z",
        "templateType": "ROUNDING",
        "candidateTagIds": ["patient-tag-01", "patient-tag-02"],
        "alertId": null,
        "audio": { "audioAssetId": "6a8af62a-2bd2-49f8-a880-10be2190ba1c" },
        "utterances": [
          {
            "sequence": 1,
            "speakerLabel": "SPEAKER_1",
            "speaker": "NURSE",
            "text": "어르신, 밤사이 불편한 데 있으셨어요?",
            "startMs": 0,
            "endMs": 3200,
            "confidence": 0.97
          },
          {
            "sequence": 2,
            "speakerLabel": "SPEAKER_2",
            "speaker": "PATIENT",
            "text": "오늘 아침부터 머리가 아파요.",
            "startMs": 3400,
            "endMs": 7100,
            "confidence": 0.94
          }
        ]
      }
      """;

  static final String ACCEPTED =
      """
      {"captureId": "3a4b5c6d-7e8f-4a0b-9c1d-2e3f4a5b6c7d"}
      """;

  static final String INVALID_REQUEST =
      """
      {"type": "about:blank", "title": "Bad Request", "status": 400,
       "detail": "FALL_FOLLOWUP은 alertId가 필요하고, ROUNDING은 alertId를 보내지 않습니다.",
       "instance": "/api/captures", "code": "COMMON_INVALID_REQUEST"}
      """;

  static final String UTTERANCE_OUT_OF_AUDIO =
      """
      {"type": "about:blank", "title": "Bad Request", "status": 400,
       "detail": "발화 종료 시각이 음성 길이를 넘습니다.", "instance": "/api/captures",
       "code": "CHARTING_UTTERANCE_OUT_OF_AUDIO",
       "details": {"sequence": 2, "endMs": 7100, "durationMs": 6000}}
      """;

  static final String UNAUTHORIZED =
      """
      {"type": "about:blank", "title": "Unauthorized", "status": 401,
       "detail": "로그인이 필요합니다. 토큰이 없거나 만료되었습니다.", "instance": "/api/captures",
       "code": "COMMON_UNAUTHORIZED"}
      """;

  static final String FORBIDDEN_ROLE =
      """
      {"type": "about:blank", "title": "Forbidden", "status": 403,
       "detail": "권한이 없습니다.", "instance": "/api/captures",
       "code": "COMMON_FORBIDDEN"}
      """;

  static final String AUDIO_NOT_OWNED =
      """
      {"type": "about:blank", "title": "Forbidden", "status": 403,
       "detail": "본인이 올린 음성만 접수할 수 있습니다.", "instance": "/api/captures",
       "code": "CHARTING_AUDIO_NOT_OWNED"}
      """;

  static final String AUDIO_NOT_FOUND =
      """
      {"type": "about:blank", "title": "Not Found", "status": 404,
       "detail": "음성 자산을 찾을 수 없습니다.", "instance": "/api/captures",
       "code": "CHARTING_AUDIO_NOT_FOUND"}
      """;

  static final String ALERT_NOT_FOUND =
      """
      {"type": "about:blank", "title": "Not Found", "status": 404,
       "detail": "경보를 찾을 수 없습니다.", "instance": "/api/captures", "code": "ALERT_NOT_FOUND"}
      """;

  static final String ALERT_NOT_FALL =
      """
      {"type": "about:blank", "title": "Conflict", "status": 409,
       "detail": "낙상 아님으로 확인된 경보에는 낙상 후처리 기록을 남길 수 없습니다.", "instance": "/api/captures",
       "code": "CHARTING_ALERT_NOT_FALL"}
      """;

  static final String ALERT_NOT_FALL_TYPE =
      """
      {"type": "about:blank", "title": "Conflict", "status": 409,
       "detail": "낙상 경보에만 낙상 후속 기록을 남길 수 있습니다.", "instance": "/api/captures",
       "code": "CHARTING_ALERT_NOT_FALL_TYPE"}
      """;

  static final String ALERT_TAG_MISMATCH =
      """
      {"type": "about:blank", "title": "Conflict", "status": 409,
       "detail": "환자 미확인 경보의 태그가 구술 후보 태그에 없습니다.", "instance": "/api/captures",
       "code": "CHARTING_ALERT_TAG_MISMATCH"}
      """;

  static final String AUDIO_NOT_READY =
      """
      {"type": "about:blank", "title": "Conflict", "status": 409,
       "detail": "업로드 확인이 끝나지 않은 음성이라 접수할 수 없습니다.", "instance": "/api/captures",
       "code": "CHARTING_AUDIO_NOT_READY"}
      """;

  static final String AUDIO_DELETED =
      """
      {"type": "about:blank", "title": "Conflict", "status": 409,
       "detail": "초안 폐기로 삭제된 음성입니다. 새로 녹음해 다시 올려 주세요.",
       "instance": "/api/captures", "code": "CHARTING_AUDIO_DELETED"}
      """;

  static final String AUDIO_EXPIRED =
      """
      {"type": "about:blank", "title": "Conflict", "status": 409,
       "detail": "접수되지 않은 음성의 보존 기간이 지나 삭제되었습니다. 새 업로드 ID 로 다시 올려 주세요.",
       "instance": "/api/captures", "code": "CHARTING_AUDIO_EXPIRED"}
      """;

  static final String AUDIO_ALREADY_USED =
      """
      {"type": "about:blank", "title": "Conflict", "status": 409,
       "detail": "이미 다른 접수에 연결된 음성입니다.", "instance": "/api/captures",
       "code": "CHARTING_AUDIO_ALREADY_USED"}
      """;

  static final String DRAFT_PENDING =
      """
      {"captureId": "3a4b5c6d-7e8f-4a0b-9c1d-2e3f4a5b6c7d", "draftId": null}
      """;

  static final String DRAFT_FOUND =
      """
      {"captureId": "3a4b5c6d-7e8f-4a0b-9c1d-2e3f4a5b6c7d",
       "draftId": "11111111-1111-1111-1111-111111111111"}
      """;

  static final String CAPTURE_NOT_FOUND =
      """
      {"type": "about:blank", "title": "Not Found", "status": 404,
       "detail": "구술 접수를 찾을 수 없습니다.", "code": "CHARTING_CAPTURE_NOT_FOUND"}
      """;

  private CaptureApiExamples() {}
}
