// 시연 패널(?demo=1). 시나리오를 한 단계씩 보내고, 경보 생성·근접 주입·판정 넣기·센서 끊기를 따로 넣고, 리셋한다(계획서 3절 W5).
// 개발용 API 만 부른다. 화면 상태는 다른 영역처럼 WebSocket 으로 돌아온다.
// 판정 넣기만 목 전용이다. 실제 서버 입구(POST /api/internal/dev/patterns)는 서비스 키라 스크립트·Swagger 로 넣는다.
import { useState, type FormEvent } from 'react'
import { api } from '../../api/endpoints.ts'
import type {
  DevPatternRequest,
  PatternItem,
  PatternLevel,
  SafetyEventKind,
} from '../../api/types.ts'
import { seoulDate } from '../../lib/time.ts'
import type { WardState } from '../../realtime/index.ts'
import { EVENT_KIND_LABEL } from '../alerts/labels.ts'
import { PATTERN_LEVEL_LABEL } from '../patients/labels.ts'
import styles from './DemoPanel.module.css'
import { SCENARIO } from './scenario.ts'

const PATTERN_ITEM_LABEL: Record<PatternItem, string> = {
  gait_speed: '보행 속도',
  activity_range: '활동 반경',
}

/** 시연용 값. 3일째 평소보다 느려짐·줄어듦. 회복이면 평소 값으로 돌아온다 */
const PATTERN_SAMPLE: Record<PatternItem, { baseline: number; current: number; unit: string }> = {
  gait_speed: { baseline: 0.92, current: 0.71, unit: 'm/s' },
  activity_range: { baseline: 420, current: 260, unit: 'm' },
}

function samplePattern(
  emrPatientId: string,
  item: PatternItem,
  level: PatternLevel,
  insufficient: boolean,
): DevPatternRequest {
  const { baseline, current, unit } = PATTERN_SAMPLE[item]
  const days = level === 'recovered' ? 1 : 3
  const startedOn = seoulDate(new Date(Date.now() - (days - 1) * 86_400_000).toISOString())
  return {
    emrPatientId,
    item,
    level,
    baseline,
    current: level === 'recovered' ? baseline : current,
    unit,
    startedOn,
    days,
    quality: insufficient ? 'insufficient' : 'ok',
  }
}

interface Props {
  ward: WardState
  /** 리셋하면 열린 패널·고른 환자를 닫는다. 서버의 초안·경보가 없어지기 때문이다 */
  onReset(): void
}

export function DemoPanel({ ward, onReset }: Props) {
  const [step, setStep] = useState(0)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const firstPatient = ward.patients[0]?.emrPatientId ?? ''
  const [kind, setKind] = useState<SafetyEventKind>('fall_suspected')
  const [eventPatient, setEventPatient] = useState(firstPatient)
  const [nurse, setNurse] = useState(ward.nurses[0]?.id ?? '')
  const [visitPatient, setVisitPatient] = useState(firstPatient)
  const [patternPatient, setPatternPatient] = useState(firstPatient)
  const [patternItem, setPatternItem] = useState<PatternItem>('gait_speed')
  const [patternLevel, setPatternLevel] = useState<PatternLevel>('watch')
  const [insufficient, setInsufficient] = useState(false)
  const devices = Object.values(ward.devices)
  const [deviceId, setDeviceId] = useState(devices[0]?.deviceId ?? '')
  const device = ward.devices[deviceId]

  async function send(task: () => Promise<void>, after?: () => void) {
    setBusy(true)
    setError(null)
    try {
      await task()
      after?.()
    } catch (e) {
      setError(e instanceof Error ? e.message : '보내지 못했습니다')
    } finally {
      setBusy(false)
    }
  }

  const next = SCENARIO[step]
  const submit = (task: () => Promise<void>) => (e: FormEvent) => {
    e.preventDefault()
    void send(task)
  }

  return (
    <details className={styles.panel} open>
      <summary className={styles.title}>시연</summary>

      <section aria-label="시나리오">
        <ol className={styles.steps}>
          {SCENARIO.map((s, i) => (
            <li key={s.label} data-done={i < step || undefined}>
              {s.label}
              {i === step - 1 && <span className={styles.expect}>{s.expect}</span>}
            </li>
          ))}
        </ol>
        <div className={styles.row}>
          <button
            type="button"
            className={styles.primary}
            disabled={busy || !next}
            onClick={() =>
              void send(
                () => next!.run(),
                () => setStep(step + 1),
              )
            }
          >
            {next ? `다음: ${next.label}` : '시나리오 끝'}
          </button>
          <button
            type="button"
            className={styles.secondary}
            disabled={busy}
            onClick={() =>
              void send(api.devReset, () => {
                setStep(0)
                onReset()
              })
            }
          >
            리셋
          </button>
        </div>
      </section>

      <form
        className={styles.row}
        aria-label="경보 생성"
        onSubmit={submit(() => api.devEvent({ kind, emrPatientId: eventPatient }))}
      >
        <select
          aria-label="경보 종류"
          value={kind}
          onChange={(e) => setKind(e.target.value as SafetyEventKind)}
        >
          {Object.entries(EVENT_KIND_LABEL).map(([value, label]) => (
            <option key={value} value={value}>
              {label}
            </option>
          ))}
        </select>
        <PatientSelect
          label="경보 환자"
          ward={ward}
          value={eventPatient}
          onChange={setEventPatient}
        />
        <button type="submit" className={styles.secondary} disabled={busy}>
          경보
        </button>
      </form>

      <form
        className={styles.row}
        aria-label="근접 주입"
        onSubmit={submit(() => api.devProximity({ nurseId: nurse, emrPatientId: visitPatient }))}
      >
        <select aria-label="간호사" value={nurse} onChange={(e) => setNurse(e.target.value)}>
          {ward.nurses.map((n) => (
            <option key={n.id} value={n.id}>
              {n.name}
            </option>
          ))}
        </select>
        <PatientSelect
          label="방문 환자"
          ward={ward}
          value={visitPatient}
          onChange={setVisitPatient}
        />
        <button type="submit" className={styles.secondary} disabled={busy}>
          도착
        </button>
      </form>

      {/* 이상행동 판정(BHV-03) 시연. 경보는 만들지 않는다(서버 개발용 입구와 같다) */}
      <form
        className={styles.row}
        aria-label="판정 넣기"
        onSubmit={submit(() =>
          api.devPattern(samplePattern(patternPatient, patternItem, patternLevel, insufficient)),
        )}
      >
        <PatientSelect
          label="판정 환자"
          ward={ward}
          value={patternPatient}
          onChange={setPatternPatient}
        />
        <select
          aria-label="판정 항목"
          value={patternItem}
          onChange={(e) => setPatternItem(e.target.value as PatternItem)}
        >
          {Object.entries(PATTERN_ITEM_LABEL).map(([value, label]) => (
            <option key={value} value={value}>
              {label}
            </option>
          ))}
        </select>
        <select
          aria-label="판정 단계"
          value={patternLevel}
          onChange={(e) => setPatternLevel(e.target.value as PatternLevel)}
        >
          {Object.entries(PATTERN_LEVEL_LABEL).map(([value, label]) => (
            <option key={value} value={value}>
              {label}
            </option>
          ))}
        </select>
        <label className={styles.check}>
          <input
            type="checkbox"
            checked={insufficient}
            onChange={(e) => setInsufficient(e.target.checked)}
          />
          데이터 부족
        </label>
        <button type="submit" className={styles.secondary} disabled={busy}>
          판정
        </button>
      </form>

      {/* 센서 연결 상태(FE-12) 시연. 누르면 연결 ↔ 끊김을 바꾼다 */}
      <form
        className={styles.row}
        aria-label="센서 연결"
        onSubmit={submit(() =>
          api.devDevice({ deviceId: device?.deviceId ?? '', online: !device?.online }),
        )}
      >
        <select aria-label="센서" value={deviceId} onChange={(e) => setDeviceId(e.target.value)}>
          {devices.map((d) => (
            <option key={d.deviceId} value={d.deviceId}>
              {d.label}
            </option>
          ))}
        </select>
        <button type="submit" className={styles.secondary} disabled={busy || !device}>
          {device?.online === false ? '연결' : '끊기'}
        </button>
      </form>

      {error && (
        <p role="alert" className={styles.error}>
          {error}
        </p>
      )}
    </details>
  )
}

function PatientSelect({
  label,
  ward,
  value,
  onChange,
}: {
  label: string
  ward: WardState
  value: string
  onChange(id: string): void
}) {
  return (
    <select aria-label={label} value={value} onChange={(e) => onChange(e.target.value)}>
      {ward.patients.map((p) => (
        <option key={p.emrPatientId} value={p.emrPatientId}>
          {p.name}
        </option>
      ))}
    </select>
  )
}
