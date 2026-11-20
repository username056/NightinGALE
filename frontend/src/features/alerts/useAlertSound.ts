import { useEffect, useRef } from 'react'
import { config } from '../../config.ts'
import { usePlatform } from '../../platform/index.ts'
import type { WardState } from '../../realtime/index.ts'
import { alertPlace, EVENT_KIND_LABEL, needsResponse } from './labels.ts'

/**
 * 새로 열린 경보마다 경보음을 한 번 내고 OS 알림을 띄운다(허용된 경우만).
 * 화면을 처음 열 때 이미 열려 있던 경보는 울리지 않는다. 소리가 잠겨 있으면 배너가 "소리 꺼짐"을 보인다
 */
export function useAlertSound(ward: WardState) {
  const { sound, notifier } = usePlatform()
  const known = useRef<Set<string> | null>(null)
  const { openEvents, patients } = ward
  const zones = ward.layout.zones

  useEffect(() => {
    const ids = Object.keys(openEvents)
    if (known.current) {
      for (const id of ids) {
        if (known.current.has(id)) continue
        const event = openEvents[id]
        // 이미 현장 확인된 경보(재연결 중에 확인됨 등)는 울리지 않는다
        if (!needsResponse(event)) continue
        // 패턴 변화는 급하지 않아 짧은 알림음만. 경보음을 끈 설정(config.alertSound)이면 소리 없이 알림만
        if (config.alertSound) sound.play(event.kind === 'pattern_change' ? 'chime' : 'alarm')
        const patient = patients.find((p) => p.emrPatientId === event.emrPatientId)
        const place = alertPlace(event, patient, zones)
        notifier.notify(`${EVENT_KIND_LABEL[event.kind]} · ${patient?.name ?? ''}`, place)
      }
    }
    known.current = new Set(ids)
  }, [openEvents, patients, zones, sound, notifier])
}
