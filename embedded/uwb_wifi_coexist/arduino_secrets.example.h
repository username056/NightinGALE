// 이 파일을 arduino_secrets.h로 복사해 값을 채운다. arduino_secrets.h는 커밋하지 않는다(.gitignore).
// C33은 2.4GHz·WPA2-Personal만 연결된다. 5GHz 전용이나 WPA2-Enterprise SSID는 쓸 수 없다
#define SECRET_SSID "your-ssid"
#define SECRET_PASS "your-password"
// 수신기(udp_receiver.py)를 실행하는 PC의 IP. 같은 핫스팟에 연결한 뒤 ipconfig로 확인한다
#define UDP_HOST "192.168.0.10"
