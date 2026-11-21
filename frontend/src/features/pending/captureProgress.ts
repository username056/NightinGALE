// 녹음 처리 진행 줄(미처리 목록 맨 위). 리듀서 captureProgress 를 지금 시각으로 걸러 보여 준다.
import type { CaptureStage } from '../../api/types.ts'
import type { CaptureProgress } from '../../realtime/reducer.ts'

/**
 * 단계 이름과 몇 번째인지. 화자 구분·받아 적기·화자 정리는 한 단계(음성 변환)로 보여 준다.
 * 끝난 단계는 step 없음
 */
const CONVERTING = { label: '음성 변환', detail: '음성을 텍스트로 변환 중', step: 2 }

export const STAGE: Record<CaptureStage, { label: string; detail: string; step?: number }> = {
  RECORDING: { label: '녹음 중', detail: '간호사 폰에서 녹음 중', step: 1 },
  RECORDED: CONVERTING,
  UPLOADED: CONVERTING,
  TRANSCRIBING: CONVERTING,
  ASSIGNING: CONVERTING,
  DRAFTING: { label: '초안 작성', detail: '초안 작성 중', step: 3 },
  NO_SPEECH: { label: '말소리 없음', detail: '말소리를 인식하지 못했습니다' },
  FAILED: { label: '처리 실패', detail: '처리하지 못했습니다' },
}

export const TOTAL_STEPS = 3

/** 폰 처리 단계(RECORDED)에서 소식이 없으면 폰에서 처리하지 못한 것으로 본다 */
export const PHONE_SILENT_MS = 3 * 60_000
/** 서버 단계에서 소식이 없을 때 */
export const SERVER_SILENT_MS = 5 * 60_000
/** 끝났거나 소식이 끊긴 줄을 남겨 두는 시간 */
export const LINGER_MS = 2 * 60_000

export interface ProgressRow {
  progress: CaptureProgress
  /** 소식이 끊겨 멈춘 것으로 보는지 */
  silent: boolean
  /** 실패·말소리 없음·소식 끊김 */
  ended: boolean
}

/** 보여 줄 줄. 최근 녹음이 위 */
export function visibleProgress(
  progress: Record<string, CaptureProgress>,
  now: number,
): ProgressRow[] {
  const rows: ProgressRow[] = []
  for (const p of Object.values(progress)) {
    const age = now - Date.parse(p.at)
    if (p.stage === 'NO_SPEECH' || p.stage === 'FAILED') {
      if (age <= LINGER_MS) rows.push({ progress: p, silent: false, ended: true })
      continue
    }
    if (p.stage === 'RECORDING') {
      rows.push({ progress: p, silent: false, ended: false })
      continue
    }
    const limit = p.stage === 'RECORDED' ? PHONE_SILENT_MS : SERVER_SILENT_MS
    if (age <= limit) rows.push({ progress: p, silent: false, ended: false })
    else if (age <= limit + LINGER_MS) rows.push({ progress: p, silent: true, ended: true })
  }
  return rows.sort((a, b) => b.progress.startedAt.localeCompare(a.progress.startedAt))
}

/** 1분 3초 같은 경과 시간 */
export function formatElapsed(fromIso: string, now: number): string {
  const s = Math.max(0, Math.floor((now - Date.parse(fromIso)) / 1000))
  if (s < 60) return `${s}초`
  return `${Math.floor(s / 60)}분 ${s % 60}초`
}
