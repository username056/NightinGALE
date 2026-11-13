// 첫 화면: 병원 건물 사진. 층마다 병동이 있고, 내 병동 층을 누르면 그 층으로 확대한 뒤 병동 대시보드로 들어간다.
// 다른 병동은 토큰 권한이 없어 들어가지 않는다.
import { useCallback, useEffect, useState } from 'react'
import { useNavigate, useSearchParams } from 'react-router'
import { useNow } from '../../hooks/useNow.ts'
import { usePlatform } from '../../platform/index.ts'
import { useAuth } from '../auth/session.ts'
import { FLOORS, floorLabel, HOME_FLOOR, HOSPITAL_NAME, type Floor } from './building.ts'
import styles from './BuildingPage.module.css'
import { BuildingPhoto } from './BuildingPhoto.tsx'
import { parseSkyPhase, skyPhase } from './sky.ts'

/** 권한 없는 층을 눌렀을 때 안내를 보이는 시간(ms) */
const NOTICE_MS = 2600
/** 층으로 확대하는 시간(ms). BuildingPhoto.module.css 의 transition 과 같게 */
const ENTER_MS = 850

export function BuildingPage() {
  const { session, nurse, signOut } = useAuth()
  const navigate = useNavigate()
  const { sound } = usePlatform()
  const now = useNow()
  // 하늘은 서울 시각을 따른다. ?sky=dawn|day|dusk|night 로 고정해 볼 수 있다
  const [params] = useSearchParams()
  const sky = parseSkyPhase(params.get('sky')) ?? skyPhase(now)

  const [hovered, setHovered] = useState<number | null>(null)
  const [entering, setEntering] = useState<Floor | null>(null)
  const [notice, setNotice] = useState<string | null>(null)

  /** 내 병동은 실제 병동 화면, 시연 병동(3·4병동)은 목 환자 화면으로 */
  const enter = useCallback(
    (floor: Floor) => {
      if (floor.demo) navigate(`/demo-wards/${encodeURIComponent(floor.demo)}`)
      else if (session) navigate(`/wards/${encodeURIComponent(session.wardId)}`)
    },
    [navigate, session],
  )

  const pick = useCallback(
    (floor: Floor) => {
      if (floor.home || floor.demo) {
        // 들어가는 클릭으로 경보음도 켠다(브라우저는 사용자 클릭 전 소리를 막는다)
        if (!sound.isUnlocked()) void sound.unlock()
        // 그 층으로 확대한 뒤 들어간다
        setEntering(floor)
        return
      }
      setNotice(
        floor.kind === 'ward'
          ? `${floor.name}은 권한이 없습니다. 내 병동은 ${HOME_FLOOR.name}입니다.`
          : `${floor.name}은 병동이 아닙니다.`,
      )
    },
    [sound],
  )

  useEffect(() => {
    if (!entering) return
    const t = setTimeout(() => enter(entering), ENTER_MS)
    return () => clearTimeout(t)
  }, [entering, enter])

  useEffect(() => {
    if (!notice) return
    const t = setTimeout(() => setNotice(null), NOTICE_MS)
    return () => clearTimeout(t)
  }, [notice])

  return (
    <div className={styles.page} data-entering={entering ? '' : undefined} data-sky={sky}>
      <div className={styles.scene}>
        <BuildingPhoto
          sky={sky}
          hovered={hovered}
          onHover={setHovered}
          onPick={pick}
          entering={entering}
        />
      </div>

      <header className={styles.top}>
        <h1 className={styles.title}>{HOSPITAL_NAME}</h1>
        <span className={styles.subtitle}>들어갈 병동을 고르세요</span>
        <span className={styles.spacer} />
        <span>{nurse?.name}</span>
        <button
          type="button"
          className={styles.link}
          onClick={() => {
            signOut()
            navigate('/login')
          }}
        >
          로그아웃
        </button>
      </header>

      <nav className={styles.floors} aria-label="층 안내">
        <h2 className={styles.cardTitle}>층 안내</h2>
        <ol className={styles.list}>
          {[...FLOORS].reverse().map((floor) => (
            <li key={floor.level}>
              <button
                type="button"
                className={styles.floor}
                data-home={floor.home || undefined}
                data-kind={floor.kind}
                data-hover={hovered === floor.level || undefined}
                onMouseEnter={() => setHovered(floor.level)}
                onMouseLeave={() => setHovered(null)}
                onClick={() => pick(floor)}
                aria-label={
                  floor.home || floor.demo
                    ? `${floorLabel(floor)} ${floor.name} 들어가기`
                    : undefined
                }
              >
                <span className={styles.level}>{floorLabel(floor)}</span>
                <span className={styles.body}>
                  <span className={styles.name}>{floor.name}</span>
                  <span className={styles.note}>{floor.note}</span>
                </span>
                {floor.home || floor.demo ? (
                  <span className={styles.go}>들어가기 →</span>
                ) : floor.kind === 'ward' ? (
                  <span className={styles.locked}>권한 없음</span>
                ) : null}
              </button>
            </li>
          ))}
        </ol>
      </nav>
      {notice && (
        <p className={styles.notice} role="status">
          {notice}
        </p>
      )}
    </div>
  )
}
