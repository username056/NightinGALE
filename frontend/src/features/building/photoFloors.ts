// 건물 사진(1672×941) 위 층 영역. 사진 픽셀로 잰 층 경계를 정면·옆면 다각형으로 만든다
import { FLOORS } from './building.ts'

export const IMG_W = 1672
export const IMG_H = 941

/**
 * 화면에 보일 사진 부분(사진 픽셀). 무대 기준(1296×864)과 같은 3:2 로 잘라 시연 화면에서 잘림 없이 맞는다.
 * 사진 높이를 거의 다 쓰고(앞 도로 조금), 왼쪽은 층 안내 카드 자리, 오른쪽은 층 이름표 자리를 남겼다.
 * 16:9 처럼 더 넓은 창에서는 위아래가 조금 잘린다(slice)
 */
export const VIEW = { x: 100, y: 0, w: 1410, h: 940 }

/**
 * 층 경계 높이(사진 y, 위에서부터: 지붕 · 5/4 · 4/3 · 3/2 · 2/1 · 바닥).
 * 정면 왼쪽 끝(x 428) · 정면 오른쪽 끝(x 1215) · 옆면 끝(x 1364) 세 줄에서 잰 값
 */
const X_LEFT = 428
const X_CORNER = 1215
const X_SIDE = 1364
const FRONT_LEFT = [269, 369, 441, 517, 600, 694]
const FRONT_RIGHT = [203, 316, 407, 503, 594, 697]
const SIDE_RIGHT = [334, 409, 475, 537, 600, 684]

/** 층 k(1부터)의 경계 인덱스(위·아래) */
function edges(level: number): [number, number] {
  return [FLOORS.length - level, FLOORS.length - level + 1]
}

function pts(points: [number, number][]) {
  return points.map(([x, y]) => `${x},${y}`).join(' ')
}

/** 층 k 의 정면·옆면 다각형 */
export function floorPolygons(level: number) {
  const [t, b] = edges(level)
  return {
    front: pts([
      [X_LEFT, FRONT_LEFT[t]],
      [X_CORNER, FRONT_RIGHT[t]],
      [X_CORNER, FRONT_RIGHT[b]],
      [X_LEFT, FRONT_LEFT[b]],
    ]),
    side: pts([
      [X_CORNER, FRONT_RIGHT[t]],
      [X_SIDE, SIDE_RIGHT[t]],
      [X_SIDE, SIDE_RIGHT[b]],
      [X_CORNER, FRONT_RIGHT[b]],
    ]),
    /** 이름표 자리(옆면 끝 가운데) */
    label: [X_SIDE + 8, (SIDE_RIGHT[t] + SIDE_RIGHT[b]) / 2] as const,
    /** 들어갈 때 확대 기준점(정면 오른쪽 날개 가운데, 사진 비율) */
    focus: [
      ((X_LEFT + X_CORNER * 2) / 3 - VIEW.x) / VIEW.w,
      ((FRONT_RIGHT[t] + FRONT_RIGHT[b]) / 2 - VIEW.y) / VIEW.h,
    ] as const,
  }
}
