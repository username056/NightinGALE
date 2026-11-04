# positioning

같은 높이 앵커 3개로 태그의 2차원 좌표를 푸는 식의 검증 스크립트. 식과 결과 설명은 [docs/위치추정/UWB_2D_위치추정_알고리즘.md](../../../docs/위치추정/UWB_2D_위치추정_알고리즘.md).

| 파일 | 내용 |
|---|---|
| trilat2d.py | 선형 차분해 `solve_xy`, 보조 높이 `solve_z`. 실행하면 노이즈·바이어스·앵커 배치·이상치 시뮬레이션 결과를 표로 출력 |
| roundtrip.py | 앱 지도(map_ward.json, 221호 왼쪽 아래 원점·y 위) 픽셀 → m → 앵커 3개 거리 → 계산 → 픽셀 왕복 검증. 앱 쪽 같은 검증은 staff-app `FloorMapTransformTest` |
| crosscheck.py | 같은 입력을 3차원 비선형 최소제곱(가우스–뉴턴)으로 풀어 선형해와 비교 |

```bash
python trilat2d.py
python crosscheck.py
python roundtrip.py
```

표준 라이브러리만 쓴다(Python 3.8 이상).
