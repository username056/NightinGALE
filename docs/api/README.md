# API 연동 예제

Android·Frontend 가 백엔드 API를 직접 시험할 때 쓰는 요청 예제다. Swagger 예제와 자동 테스트도 이 폴더의 같은 JSON을 읽는다.

- `fixtures/capture-create-request.json`: `POST /api/captures` 라운딩 구술 접수 예제

예제의 `audio.audioAssetId`는 설명용 고정 UUID다. 실제 호출할 때는 로그인한 간호사가 업로드하고 `READY` 확인을 마친 음성 자산 ID로 바꾼다.
