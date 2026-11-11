// 센서 연결 상태(계획서 3절 상단 바, FE-12). 요약 "센서 9/10"을 누르면 장치별 연결·배터리·마지막 수신을 펼친다.
// 장치 상태는 스냅샷 devices + device.status 봉투로만 만든다. 끊긴 장치가 위로 온다.
// 간호사에게 중요한 정보가 아니라 평소에는 접어 두고, 실측 도면의 앵커 신호(extra)도 같은 펼침 안에 둔다(디자인 v2).
import { useState, type ReactNode } from 'react'
import type { DeviceKind, DeviceStatus } from '../../api/types.ts'
import { formatAgo } from '../../lib/time.ts'
import styles from './SensorStatus.module.css'

const KIND_LABEL: Record<DeviceKind, string> = {
  anchor: '앵커',
  mmwave: 'mmWave',
  patient_tag: '환자 태그',
  nurse_phone: '간호사 폰',
}

const KIND_ORDER: DeviceKind[] = ['anchor', 'mmwave', 'patient_tag', 'nurse_phone']

/** 이보다 낮으면 배터리를 경고 색으로 */
const LOW_BATTERY = 20

interface Props {
  devices: DeviceStatus[]
  now: number
  /** 펼침 아래에 덧붙일 내용(앵커 신호). 제목과 함께 넘긴다 */
  extra?: { title: string; content: ReactNode }
}

export function SensorStatus({ devices, now, extra }: Props) {
  const [open, setOpen] = useState(false)
  const offline = devices.filter((d) => !d.online).length
  const low = devices.filter((d) => d.online && d.battery !== null && d.battery < LOW_BATTERY)
  const sorted = [...devices].sort(
    (a, b) =>
      Number(a.online) - Number(b.online) ||
      KIND_ORDER.indexOf(a.kind) - KIND_ORDER.indexOf(b.kind),
  )

  return (
    <div
      className={styles.root}
      onKeyDown={(e) => {
        if (e.key === 'Escape') setOpen(false)
      }}
    >
      <button
        type="button"
        className={styles.summary}
        data-warn={offline > 0 || low.length > 0 || undefined}
        aria-expanded={open}
        onClick={() => setOpen(!open)}
      >
        센서 {devices.length - offline}/{devices.length}
        {offline > 0 && ` · 끊김 ${offline}`}
        {low.length > 0 && ` · 배터리 부족 ${low.length}`}
      </button>

      {open && (
        <div className={styles.list}>
          <ul className={styles.rows} aria-label="센서 연결 상태">
            {sorted.map((d) => (
              <li key={d.deviceId} className={styles.item} data-online={d.online}>
                <span className={styles.kind}>{KIND_LABEL[d.kind]}</span>
                <span className={styles.label}>{d.label}</span>
                <span className={styles.state}>{d.online ? '연결' : '끊김'}</span>
                <span
                  className={styles.battery}
                  data-low={(d.battery !== null && d.battery < LOW_BATTERY) || undefined}
                >
                  {d.battery === null ? '' : `${d.battery}%`}
                </span>
                <span className={styles.seen}>
                  {d.online || !d.lastSeenAt ? '' : `마지막 수신 ${formatAgo(d.lastSeenAt, now)}`}
                </span>
              </li>
            ))}
          </ul>
          {extra && (
            <section className={styles.extra} aria-label={extra.title}>
              <h3 className={styles.extraTitle}>{extra.title}</h3>
              {extra.content}
            </section>
          )}
        </div>
      )}
    </div>
  )
}
