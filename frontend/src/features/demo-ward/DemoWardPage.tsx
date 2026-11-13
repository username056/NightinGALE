// 시연용 병동 화면(3·4병동). 실제 병동과 같은 지도(내 병동 도면, 병실 이름만 그 층 번호)에 목 환자 4명을 세워 보인다.
// 서버에 없는 병동이라 실시간 연결·경보·미처리는 없고, 위치도 움직이지 않는다.
import { useQuery } from '@tanstack/react-query'
import { useMemo, useState } from 'react'
import { useNavigate, useParams } from 'react-router'
import { api } from '../../api/endpoints.ts'
import { useNow } from '../../hooks/useNow.ts'
import { isoView } from '../../lib/geometry.ts'
import { formatTimeWithSeconds } from '../../lib/time.ts'
import { EMPTY_LAYOUT } from '../../realtime/reducer.ts'
import { useAuth } from '../auth/session.ts'
import { WardSwitch } from '../building/WardSwitch.tsx'
import { extendLayout } from '../map/extension.ts'
import { MapLegend } from '../map/MapLegend.tsx'
import { WardMap } from '../map/WardMap.tsx'
import topBar from '../ward/TopBar.module.css'
import ward from '../ward/WardPage.module.css'
import { WardTools, type ToolKey } from '../ward/WardTools.tsx'
import styles from './DemoWardPage.module.css'
import { DEMO_WARDS, demoPeople, relabelForFloor } from './demoWards.ts'

const FLAT = isoView(0, 90)

export function DemoWardPage() {
  const { demoId = '' } = useParams()
  const demo = DEMO_WARDS[demoId]
  const { session, nurse, signOut } = useAuth()
  const navigate = useNavigate()
  const now = useNow()
  // 도면은 내 병동 것을 빌려 쓴다(같은 건물의 같은 구조)
  const snapshot = useQuery({
    queryKey: ['demo-layout', session?.wardId],
    queryFn: ({ signal }) => api.snapshot(session!.wardId, signal),
    enabled: !!session && !!demo,
    staleTime: 5 * 60_000,
  })
  const layout = useMemo(
    () => relabelForFloor(extendLayout(snapshot.data?.layout ?? EMPTY_LAYOUT), demo?.level ?? 0),
    [snapshot.data, demo],
  )
  // 목 위치는 들어올 때 한 번 만든다(움직이지 않음)
  const [enteredAt] = useState(now)
  const people = useMemo(
    () => (demo ? demoPeople(demo, layout, enteredAt) : { patients: [], positions: [] }),
    [demo, layout, enteredAt],
  )
  const [selected, setSelected] = useState<string | null>(null)
  const [open, setOpen] = useState<ToolKey | null>(null)

  if (!demo) {
    return <p className={ward.loading}>없는 병동입니다.</p>
  }

  return (
    <div className={ward.page}>
      <div className={ward.top}>
        <header className={topBar.bar}>
          <button
            type="button"
            className={topBar.back}
            onClick={() => navigate('/')}
            title="병원 건물(홈)으로"
          >
            <svg
              aria-hidden
              viewBox="0 0 24 24"
              width="15"
              height="15"
              fill="none"
              stroke="currentColor"
              strokeWidth="2"
            >
              <path d="M4 11.5 12 5l8 6.5" strokeLinecap="round" strokeLinejoin="round" />
              <path d="M6.5 10v9h11v-9" strokeLinejoin="round" />
            </svg>
            홈
          </button>
          <WardSwitch current={demo.level} name={demo.name} titleClassName={topBar.ward} />
          <time className={topBar.clock}>{formatTimeWithSeconds(new Date(now).toISOString())}</time>
          <span className={topBar.spacer} />
          <span>{nurse?.name}</span>
          <button
            type="button"
            className={topBar.link}
            onClick={() => {
              signOut()
              navigate('/login')
            }}
          >
            로그아웃
          </button>
        </header>
      </div>

      <main className={ward.map}>
        {snapshot.isPending ? (
          <p className={ward.loading}>지도를 불러오는 중…</p>
        ) : (
          <WardMap
            layout={layout}
            patients={people.patients}
            positions={people.positions}
            now={now}
            selectedId={selected}
            onSelect={(id) => {
              setSelected((cur) => (cur === id ? null : id))
              setOpen('patients')
            }}
            view={FLAT}
            onBackground={() => {
              setSelected(null)
              setOpen(null)
            }}
          />
        )}
      </main>

      <div className={`${ward.card} ${ward.legend}`}>
        <MapLegend />
      </div>

      <WardTools
        open={open}
        onOpen={setOpen}
        items={[
          {
            key: 'patients',
            label: '환자',
            count: people.patients.length,
            content: (
              <ul className={styles.list}>
                {people.patients.map((p) => (
                  <li key={p.emrPatientId}>
                    <button
                      type="button"
                      className={styles.row}
                      aria-pressed={selected === p.emrPatientId}
                      onClick={() =>
                        setSelected((cur) => (cur === p.emrPatientId ? null : p.emrPatientId))
                      }
                    >
                      <span className={styles.name}>{p.name}</span>
                      {p.fallHighRisk && <span className={styles.risk}>낙상 고위험</span>}
                      <span className={styles.where}>
                        {[p.roomLabel, p.bedLabel].filter(Boolean).join(' ')}
                        {' · '}
                        {layout.zones.find((z) => z.id === p.zoneId)?.label}
                      </span>
                    </button>
                  </li>
                ))}
              </ul>
            ),
          },
        ]}
      />
    </div>
  )
}
