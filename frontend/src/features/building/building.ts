// 병원 건물(층·병동) 구성. 백엔드에 건물·층 API 가 아직 없어 웹 설정으로 둔다.
// 들어갈 수 있는 병동은 로그인한 간호사의 병동 하나다(토큰이 한 병동 것, RequireAuth).
// 그 병동이 몇 층의 어느 이름인지는 HOME_FLOOR 로 정한다. 나머지 층은 보여 주기만 한다.

export type FloorKind = 'ward' | 'care' | 'lobby'

export interface Floor {
  /** 1부터. 화면에는 "nF" */
  level: number
  /** 층 이름. 병동이면 병동 이름 */
  name: string
  /** 한 줄 설명(층 안내 목록). 병동은 병동 종류만 */
  note: string
  kind: FloorKind
  /** 로그인한 간호사의 병동이 있는 층. 하나만 true */
  home?: boolean
  /** 시연용 병동(목 환자). 있으면 들어가서 같은 지도에 목 환자를 본다(features/demo-ward) */
  demo?: string
}

export const HOSPITAL_NAME = 'NightinGALE 요양병원'

/** 아래층부터 */
export const FLOORS: Floor[] = [
  { level: 1, name: '로비 · 외래', note: '원무 · 외래 진료 · 약제', kind: 'lobby' },
  {
    level: 2,
    name: '2병동',
    note: '요양 병동',
    kind: 'ward',
    home: true,
  },
  { level: 3, name: '3병동', note: '요양 병동', kind: 'ward', demo: 'demo-3' },
  { level: 4, name: '4병동', note: '치매 전담 병동', kind: 'ward', demo: 'demo-4' },
  { level: 5, name: '재활 · 검사', note: '물리치료 · 영상 검사', kind: 'care' },
]

export const HOME_FLOOR: Floor = FLOORS.find((f) => f.home) ?? FLOORS[0]

/** 상단 바에 쓸 내 병동 이름. 서버 병동 이름 대신 건물 구성의 이름을 쓴다 */
export function homeWardName(): string {
  return HOME_FLOOR.name
}

export function floorLabel(floor: Floor): string {
  return `${floor.level}F`
}

/** 받침이 있으면 '은', 없으면 '는'(예: 3병동은, 외래는). 한글이 아니면 '은(는)' */
export function topic(word: string): string {
  const last = word.trim().slice(-1)
  const code = last.charCodeAt(0) - 0xac00
  if (code < 0 || code > 11171) return '은(는)'
  return code % 28 === 0 ? '는' : '은'
}
