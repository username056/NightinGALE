// 로그인 화면. 뒤에는 다음 화면(병원 건물)과 같은 사진·시간대 하늘을 흐리게 깔고, 가운데 유리 카드에 로고와 입력 칸을 둔다.
// 로그인하면 카드가 빠지고 사진의 흐림이 걷힌 뒤 건물 화면으로 넘어가, 같은 사진이 그대로 이어져 보인다.
import { useMutation } from '@tanstack/react-query'
import { useEffect, useState, type FormEvent, type KeyboardEvent } from 'react'
import { useLocation, useNavigate, useSearchParams } from 'react-router'
import { ApiError } from '../../api/client.ts'
import { api } from '../../api/endpoints.ts'
import { Logo } from '../../app/Logo.tsx'
import { config } from '../../config.ts'
import { useNow } from '../../hooks/useNow.ts'
import { BuildingPhoto } from '../building/BuildingPhoto.tsx'
import { HOSPITAL_NAME } from '../building/building.ts'
import { parseSkyPhase, skyPhase } from '../building/sky.ts'
import styles from './LoginPage.module.css'
import { useAuth } from './session.ts'
import type { LoginResponse } from '../../api/types.ts'

/** 로그인 뒤 카드가 빠지고 흐림이 걷히는 시간(ms). LoginPage.module.css 의 leaving 전환과 같게 */
const LEAVE_MS = 450

export function LoginPage() {
  const { signIn, notice } = useAuth()
  const navigate = useNavigate()
  const from = (useLocation().state as { from?: string } | null)?.from
  const [params] = useSearchParams()
  const now = useNow()
  // 건물 화면과 같은 하늘(?sky= 로 고정해 볼 수 있다)
  const sky = parseSkyPhase(params.get('sky')) ?? skyPhase(now)
  const [loginId, setLoginId] = useState('')
  const [password, setPassword] = useState('')
  const [reveal, setReveal] = useState(false)
  const [capsLock, setCapsLock] = useState(false)
  // 로그인에 성공해 넘어가는 중(받은 세션)
  const [done, setDone] = useState<LoginResponse | null>(null)

  const login = useMutation({ mutationFn: api.login, onSuccess: setDone })

  // 카드가 빠지고 흐림이 걷힌 뒤 세션을 저장하고 넘어간다(저장하면 바로 다음 화면이 그려지므로 마지막에)
  useEffect(() => {
    if (!done) return
    const timer = setTimeout(() => {
      signIn(done)
      // 다른 병동 주소였으면 RequireAuth 가 내 병동으로 다시 보낸다
      navigate(from ?? '/', { replace: true })
    }, LEAVE_MS)
    return () => clearTimeout(timer)
  }, [done, signIn, navigate, from])

  function submit(e: FormEvent) {
    e.preventDefault()
    if (login.isPending || done) return
    login.mutate({ loginId, password })
  }

  const checkCaps = (e: KeyboardEvent<HTMLInputElement>) =>
    setCapsLock(e.getModifierState('CapsLock'))
  const busy = login.isPending || done !== null
  const message = login.error ? (
    <p className={styles.error} role="alert">
      {login.error instanceof ApiError ? login.error.message : '로그인하지 못했습니다'}
    </p>
  ) : notice ? (
    <p className={styles.notice}>{notice}</p>
  ) : capsLock ? (
    <p className={styles.caps}>Caps Lock 이 켜져 있습니다</p>
  ) : null

  return (
    <main className={styles.page} data-leaving={done ? '' : undefined}>
      <div className={styles.backdrop} aria-hidden>
        <BuildingPhoto sky={sky} bare />
      </div>

      <form className={styles.card} onSubmit={submit}>
        <header className={styles.brand}>
          <Logo draw className={styles.logo} />
          <h1 className={styles.title}>병동 대시보드</h1>
          <p className={styles.hospital}>{HOSPITAL_NAME}</p>
        </header>

        <label className={styles.field}>
          <span className={styles.label}>아이디</span>
          <span className={styles.input}>
            <svg viewBox="0 0 24 24" aria-hidden>
              <circle cx="12" cy="8.5" r="3.6" />
              <path d="M4.8 20c.9-3.6 3.7-5.6 7.2-5.6s6.3 2 7.2 5.6" />
            </svg>
            <input
              value={loginId}
              onChange={(e) => setLoginId(e.target.value)}
              onKeyUp={checkCaps}
              autoComplete="username"
              autoFocus
              required
            />
          </span>
        </label>
        <label className={styles.field}>
          <span className={styles.label}>비밀번호</span>
          <span className={styles.input}>
            <svg viewBox="0 0 24 24" aria-hidden>
              <rect x="5" y="10.5" width="14" height="9.5" rx="2.2" />
              <path d="M8.3 10.5V8a3.7 3.7 0 0 1 7.4 0v2.5" />
            </svg>
            <input
              type={reveal ? 'text' : 'password'}
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              onKeyUp={checkCaps}
              autoComplete="current-password"
              required
            />
            <button
              type="button"
              className={styles.reveal}
              aria-label={reveal ? '비밀번호 숨기기' : '비밀번호 보기'}
              aria-pressed={reveal}
              onClick={() => setReveal((v) => !v)}
            >
              {reveal ? '숨기기' : '보기'}
            </button>
          </span>
        </label>

        {/* 안내 자리는 미리 비워 둬서 문구가 나와도 카드가 들썩이지 않는다 */}
        <div className={styles.message}>{message}</div>

        <button type="submit" className={styles.submit} disabled={busy} aria-busy={busy}>
          {busy && <span className={styles.spinner} aria-hidden />}
          로그인
        </button>
        {config.useMock && (
          <p className={styles.hint}>
            목 모드 시험 계정 <code>nurse01</code> / <code>demo1234</code>
          </p>
        )}
      </form>
    </main>
  )
}
