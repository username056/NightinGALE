// 병동 화면 하나에 모든 것을 둔다. 왼쪽은 "어디에 누가 있나", 오른쪽은 "무엇을 처리해야 하나"(계획서 3절).
import { useNavigate, useParams } from 'react-router'
import { useNow } from '../../hooks/useNow.ts'
import { useWardStore, useWardSync } from '../../realtime/index.ts'
import { AlertBanner } from '../alerts/AlertBanner.tsx'
import { useAuth } from '../auth/session.ts'
import { WardMap } from '../map/WardMap.tsx'
import { PatientList } from '../patients/PatientList.tsx'
import { PendingList } from '../pending/PendingList.tsx'
import { TopBar } from './TopBar.tsx'
import styles from './WardPage.module.css'

export function WardPage() {
  const { wardId = '' } = useParams()
  useWardSync(wardId)
  const ward = useWardStore((s) => s.ward)
  const status = useWardStore((s) => s.status)
  const now = useNow()
  const { signOut } = useAuth()
  const navigate = useNavigate()

  return (
    <div className={styles.page}>
      <div className={styles.top}>
        <TopBar
          ward={ward}
          status={status}
          now={now}
          onSignOut={() => {
            signOut()
            navigate('/login')
          }}
        />
      </div>
      {ward ? (
        <>
          <section className={styles.banner} aria-label="경보">
            <AlertBanner ward={ward} />
          </section>
          <main className={styles.map}>
            <WardMap layout={ward.layout} />
          </main>
          <aside className={styles.side}>
            <section className={styles.panel} aria-labelledby="patients-title">
              <h2 id="patients-title" className={styles.panelTitle}>
                환자
              </h2>
              <div className={styles.panelBody}>
                <PatientList ward={ward} now={now} />
              </div>
            </section>
            <section className={styles.panel} aria-labelledby="pending-title">
              <h2 id="pending-title" className={styles.panelTitle}>
                미처리
              </h2>
              <div className={styles.panelBody}>
                <PendingList ward={ward} status={status} />
              </div>
            </section>
          </aside>
        </>
      ) : (
        <p className={styles.loading}>병동 상태를 불러오는 중…</p>
      )}
    </div>
  )
}
