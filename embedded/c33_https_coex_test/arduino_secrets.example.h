// 이 파일을 arduino_secrets.h로 복사해 값을 채운다. arduino_secrets.h는 커밋하지 않는다(.gitignore).
// C33은 2.4GHz·WPA2-Personal만 연결된다. 아이폰 핫스팟은 「호환성 최대화」를 켠다
#define SECRET_SSID "your-ssid"
#define SECRET_PASS "your-password"
// 서버 .env 의 GATEWAY_SERVICE_KEY. 비워 두면 서버가 401 로 답한다(HTTPS 연결만 확인할 때)
#define SECRET_GATEWAY_KEY ""
