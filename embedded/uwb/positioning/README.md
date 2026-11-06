# positioning

같은 높이 앵커 3개로 태그의 2차원 좌표를 푸는 식의 검증 스크립트. 식과 결과 설명은 [docs/위치추정/UWB_2D_위치추정_알고리즘.md](../../../docs/위치추정/UWB_2D_위치추정_알고리즘.md).

| 파일 | 내용 |
|---|---|
| trilat2d.py | 선형 차분해 `solve_xy`, 보조 높이 `solve_z`. 실행하면 노이즈·바이어스·앵커 배치·이상치 시뮬레이션 결과를 표로 출력 |
| roundtrip.py | 앱 지도(map_ward.json, 221호 왼쪽 아래 원점·y 위) 픽셀 → m → 앵커 3개 거리 → 계산 → 픽셀 왕복 검증. 앱 쪽 같은 검증은 staff-app `FloorMapTransformTest` |
| crosscheck.py | 같은 입력을 3차원 비선형 최소제곱(가우스–뉴턴)으로 풀어 선형해와 비교 |
| verify_half.py | 221호 문 쪽 절반(13.5 × 7.5 m) 배치 A(0,0)·B(13.2,0.3)·C(6.75,7.2) 검증: 노이즈 0 정확 복원, 가우스–뉴턴 일치, σ 5/10 cm 오차, z 범위, 지도 변환 왕복 |
| position_filter.py | 위치 계산 뒤 필터. 점프 거부(1.5 m/주기, 연속 3번 넘으면 리셋) → 경계 검사 → 칼만(등속) → 공백 3 s stale. 서버 솔버에 그대로 붙일 모듈 |
| test_position_filter.py | 필터 검증: 걷는 궤적 + 노이즈·NLOS·큰 오류에서 평균 29→16 cm, 최대 400→52 cm, 순간이동 26→10회. 정지 중 튄 값 1개 차단, 재등장 리셋, stale 전환 |
| jump_filter.py | 필터 설계 비교 실험(단순 거부·중앙값·칼만·문턱 크기). 문턱 0.8 m 아래는 역효과라는 근거 |

```bash
python trilat2d.py
python crosscheck.py
python roundtrip.py
```

표준 라이브러리만 쓴다(Python 3.8 이상).
