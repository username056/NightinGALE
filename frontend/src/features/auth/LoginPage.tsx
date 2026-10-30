import { useMutation } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { useLocation, useNavigate } from 'react-router'
import { ApiError } from '../../api/client.ts'
import { api } from '../../api/endpoints.ts'
import { config } from '../../config.ts'
import styles from './LoginPage.module.css'
import { useAuth } from './session.ts'

export function LoginPage() {
  const { signIn, notice } = useAuth()
  const navigate = useNavigate()
  const from = (useLocation().state as { from?: string } | null)?.from
  const [loginId, setLoginId] = useState('')
  const [password, setPassword] = useState('')

  const login = useMutation({
    mutationFn: api.login,
    onSuccess: (response) => {
      signIn(response)
      // 다른 병동 주소였으면 RequireAuth 가 내 병동으로 다시 보낸다
      navigate(from ?? '/', { replace: true })
    },
  })

  function submit(e: FormEvent) {
    e.preventDefault()
    login.mutate({ loginId, password })
  }

  return (
    <main className={styles.page}>
      <form className={styles.card} onSubmit={submit}>
        <h1 className={styles.title}>NightinGALE 병동 대시보드</h1>
        <label className={styles.field}>
          아이디
          <input
            value={loginId}
            onChange={(e) => setLoginId(e.target.value)}
            autoComplete="username"
            autoFocus
            required
          />
        </label>
        <label className={styles.field}>
          비밀번호
          <input
            type="password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            autoComplete="current-password"
            required
          />
        </label>
        {notice && !login.error && <p className={styles.notice}>{notice}</p>}
        {login.error && (
          <p className={styles.error} role="alert">
            {login.error instanceof ApiError ? login.error.message : '로그인하지 못했습니다'}
          </p>
        )}
        <button type="submit" className={styles.submit} disabled={login.isPending}>
          {login.isPending ? '확인 중…' : '로그인'}
        </button>
        {config.useMock && <p className={styles.hint}>목 모드 시험 계정: nurse01 / demo1234</p>}
      </form>
    </main>
  )
}
