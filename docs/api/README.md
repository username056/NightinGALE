# API 연동 예제

Android·Frontend 가 백엔드 API를 직접 시험할 때 쓰는 요청 예제다. Swagger 예제와 자동 테스트도 이 폴더의 같은 JSON을 읽는다.

- [`API_명세서.md`](API_명세서.md): 전체 HTTP API, WebSocket 메시지, MQTT 토픽 명세(인증·공개 범위·출처 파일 포함)
- [`charting.md`](charting.md): 현재 차팅 API 전체 흐름, 재시도 규칙, 검증 명령

- `fixtures/capture-create-request.json`: `POST /api/captures` 라운딩 구술 접수 예제
- `fixtures/draft-review-response.json`: `GET /api/drafts/{draftId}` 초안 검토 응답 예제

예제의 `audio.audioAssetId`는 설명용 고정 UUID다. 실제 호출할 때는 로그인한 간호사가 업로드하고 `READY` 확인을 마친 음성 자산 ID로 바꾼다.

초안 응답 예제에는 환자로 해석되지 않은 태그 후보와 아직 값이 없는 Focus DAR 필드도 포함한다. NURSE 역할이면 작성자와 관계없이 조회·수정할 수 있다.
