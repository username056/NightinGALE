import { afterEach, describe, expect, test, vi } from 'vitest'
import { ApiError, apiUrl, request } from './client.ts'

function stubFetch(impl: (url: string, init: RequestInit) => Promise<Response>) {
  const fn = vi.fn(impl)
  vi.stubGlobal('fetch', fn)
  return fn
}

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('apiUrl', () => {
  test('기준 주소가 비면 현재 출처를 쓴다', () => {
    expect(apiUrl('/api/x', '')).toBe(`${location.origin}/api/x`)
  })

  test('기준 주소가 있으면 그쪽으로 보낸다', () => {
    expect(apiUrl('/api/x', 'http://server:8080')).toBe('http://server:8080/api/x')
  })
})

describe('request', () => {
  test('JSON 본문을 보내고 응답을 파싱한다', async () => {
    const fetchFn = stubFetch(async () => Response.json({ ok: true }))

    const result = await request<{ ok: boolean }>('/api/x', { method: 'POST', body: { a: 1 } })

    expect(result).toEqual({ ok: true })
    const [, init] = fetchFn.mock.calls[0]
    expect(init.method).toBe('POST')
    expect(init.body).toBe('{"a":1}')
    expect((init.headers as Record<string, string>)['Content-Type']).toBe('application/json')
  })

  test('204 는 undefined 를 돌려준다', async () => {
    stubFetch(async () => new Response(null, { status: 204 }))
    await expect(request('/api/x')).resolves.toBeUndefined()
  })

  test('ProblemDetail 오류를 ApiError 로 바꾼다', async () => {
    stubFetch(async () =>
      Response.json(
        { type: 'about:blank', title: 'Conflict', status: 409, detail: '다른 곳에서 고쳤습니다' },
        { status: 409, headers: { 'Content-Type': 'application/problem+json' } },
      ),
    )

    const error = await request('/api/drafts/1').catch((e: unknown) => e)

    expect(error).toBeInstanceOf(ApiError)
    expect((error as ApiError).isConflict).toBe(true)
    expect((error as ApiError).message).toBe('다른 곳에서 고쳤습니다')
  })

  test('JSON 이 아닌 오류도 상태 코드를 남긴다', async () => {
    stubFetch(async () => new Response('Bad Gateway', { status: 502, statusText: 'Bad Gateway' }))

    const error = (await request('/api/x').catch((e: unknown) => e)) as ApiError

    expect(error.status).toBe(502)
    expect(error.message).toBe('Bad Gateway')
  })

  test('연결 실패는 status 0 으로 알린다', async () => {
    stubFetch(async () => {
      throw new TypeError('fetch failed')
    })

    const error = (await request('/api/x').catch((e: unknown) => e)) as ApiError

    expect(error.isNetwork).toBe(true)
  })
})
