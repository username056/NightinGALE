import { config } from '../config.ts'
import { authToken } from './auth.ts'

/** 토큰이 없거나 만료됨(401). 다시 로그인해야 한다 */
const UNAUTHORIZED = 'COMMON_UNAUTHORIZED'

/** RFC 9457 ProblemDetail. 백엔드는 오류를 이 형식으로 보낸다(application.yaml problemdetails). */
export interface ProblemDetail {
  type?: string
  title?: string
  status: number
  detail?: string
  instance?: string
  /** 서버 오류 코드. 상수 이름이 그대로 온다 */
  code?: string
  [extra: string]: unknown
}

export class ApiError extends Error {
  readonly status: number
  readonly problem: ProblemDetail

  constructor(problem: ProblemDetail) {
    super(problem.detail || problem.title || `HTTP ${problem.status}`)
    this.name = 'ApiError'
    this.status = problem.status
    this.problem = problem
  }

  /** 서버 오류 코드(`<영역>_<내용>`). 예) NURSE_LOGIN_FAILED, EMR_UNAVAILABLE */
  get code(): string | undefined {
    return typeof this.problem.code === 'string' ? this.problem.code : undefined
  }

  /** 초안 version 충돌. 최신본을 다시 불러와야 한다 */
  get isConflict() {
    return this.status === 409
  }

  /** 서버에 닿지 못함(오프라인, 프록시 대상 꺼짐) */
  get isNetwork() {
    return this.status === 0
  }
}

export interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE'
  body?: unknown
  signal?: AbortSignal
}

export function apiUrl(path: string, base = config.apiBase): string {
  // 상대 경로도 절대 URL 로 만든다. jsdom·Node fetch 는 상대 URL 을 받지 않는다.
  return new URL(path, base || globalThis.location?.origin || 'http://localhost').toString()
}

export async function request<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const { method = 'GET', body, signal } = options
  const headers: Record<string, string> = { Accept: 'application/json' }
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  const token = authToken.get()
  if (token) headers.Authorization = `Bearer ${token}`

  let res: Response
  try {
    res = await fetch(apiUrl(path), {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
      signal,
    })
  } catch (e) {
    if (e instanceof DOMException && e.name === 'AbortError') throw e
    throw new ApiError({ status: 0, title: '서버에 연결할 수 없습니다' })
  }

  if (!res.ok) {
    const error = new ApiError(await readProblem(res))
    // 토큰이 없거나 만료됨. 로그인 실패(NURSE_LOGIN_FAILED)는 같은 401 이라도 다시 로그인할 일이 아니다
    if (error.code === UNAUTHORIZED) authToken.expired()
    throw error
  }
  if (res.status === 204) return undefined as T
  const text = await res.text()
  return (text ? JSON.parse(text) : undefined) as T
}

async function readProblem(res: Response): Promise<ProblemDetail> {
  const fallback: ProblemDetail = { status: res.status, title: res.statusText || undefined }
  const type = res.headers.get('Content-Type') ?? ''
  if (!type.includes('json')) return fallback
  try {
    const body = (await res.json()) as Partial<ProblemDetail>
    return { ...fallback, ...body, status: res.status }
  } catch {
    return fallback
  }
}
