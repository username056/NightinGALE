// 이름판이 겹치지 않게 층을 정한다(디자인 v2). 같은 침상 근처 환자처럼 화면에서 가까운 이름판은 위로 한 칸씩 올린다.
// 화면 아래(가까운) 이름판부터 0층에 두고, 먼저 놓인 이름판과 겹치면 다음 층으로 올린다.

export interface PlateBox {
  id: string
  /** 마커의 화면 좌표 */
  x: number
  y: number
  /** 이름판 폭 */
  w: number
}

/** 이름판 층(0 이 기본). h 는 이름판 높이, gap 은 이름판 사이 여백(같은 화면 단위) */
export function stackPlates(plates: PlateBox[], h: number, gap = 0.08): Map<string, number> {
  const placed: { p: PlateBox; level: number }[] = []
  const levels = new Map<string, number>()
  // 아래(가까운) 것부터, 같으면 id 순으로 정해 매번 같은 결과가 나오게 한다
  const order = [...plates].sort((a, b) => b.y - a.y || a.id.localeCompare(b.id))
  for (const p of order) {
    let level = 0
    const top = (q: PlateBox, l: number) => q.y - l * (h + gap)
    while (
      placed.some(
        (o) =>
          Math.abs(o.p.x - p.x) < (o.p.w + p.w) / 2 + gap &&
          Math.abs(top(o.p, o.level) - top(p, level)) < h + gap,
      )
    ) {
      level += 1
    }
    placed.push({ p, level })
    levels.set(p.id, level)
  }
  return levels
}
