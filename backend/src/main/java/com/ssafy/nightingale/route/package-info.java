/**
 * 경로 판정(S15P31C101-474): 환자 태그의 이동 한 번이 그 환자가 평소 다니던 경로와 다른지 GMS(LLM)로 판정한다. 설계는 {@code
 * docs/이상행동/경로_판정_GMS.md}.
 *
 * <pre>
 * position_log (behavior.PositionLogWriter 가 쌓는다. 여기서는 읽기만)
 *    └─ RouteScanner (전용 스레드, 10초마다)
 *         ├─ TripSegmenter        멈춤 → 이동 → 멈춤으로 잘라 route_trip 에 저장
 *         └─ RouteJudgmentService 최근에 끝난 이동만 판정해 route_judgment 에 저장
 *              ├─ RouteFactsCalculator 평소 기록(직전 14일 이동)과 비교한 사실을 계산
 *              ├─ 평소 기록이 모자라면 learning, 평소 경로와 같으면 routine (GMS 를 부르지 않음)
 *              ├─ RouteMapRenderer     평소 이동(회색)·이번 이동(빨간색)을 그린 지도 PNG
 *              └─ GmsRouteJudge        사실·칸 순서·그림을 주고 "다른가"를 여러 번 물어 과반으로 결정
 * RouteController  GET /api/patients/{id}/routes, 지도 그림, 간호사 평가
 * </pre>
 *
 * <ul>
 *   <li>숫자 계산은 전부 코드가 하고 GMS 는 "이 차이가 의미 있는가"만 판단한다. GMS 가 댄 근거는 코드가 계산한 사실 이름과 대조한다.
 *   <li>"평소와 다름"은 문헌 기준이 있는 판정이 아니라 AI 추정이다. 하루 지표의 문헌 규칙 판정({@code behavior})과 따로 저장·표시하고, 경보는 만들지
 *       않는다. 진단명을 붙이지 않는다.
 *   <li>GMS 에는 환자 이름·ID 를 보내지 않는다. 가는 것은 시각·구역·칸·숫자와 지도 그림뿐이다.
 *   <li>기존 코드는 바꾸지 않았다. 위치 이력·배치·장치·환자 연결은 읽기만 하고, 설정은 {@link
 *       com.ssafy.nightingale.route.RouteProperties} 의 기본값으로 둔다.
 * </ul>
 */
package com.ssafy.nightingale.route;
