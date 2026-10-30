// 계획서 6절 REST 초안의 MSW 핸들러. 브라우저(setupWorker)와 테스트(setupServer)가 같이 쓴다.
import { http, HttpResponse } from 'msw'
import type {
  DevDeviceRequest,
  DevEventRequest,
  DevMonitoringRequest,
  DevPatientRequest,
  DevProximityRequest,
  DraftConfirm,
  DraftUpdate,
  LoginRequest,
} from '../api/types.ts'
import type { MockWard } from './ward.ts'

/** 서버와 같은 ProblemDetail. code 는 서버 ErrorCode 이름 */
function problem(status: number, title: string, detail?: string, code?: string) {
  return HttpResponse.json(
    { type: 'about:blank', title, status, detail, code },
    { status, headers: { 'Content-Type': 'application/problem+json' } },
  )
}

const bearer = (request: Request) =>
  request.headers.get('Authorization')?.replace(/^Bearer /, '') ?? null

const notFound = () => problem(404, 'Not Found', '대상을 찾을 수 없습니다')
const conflict = () =>
  problem(409, 'Conflict', '다른 곳에서 먼저 고쳤습니다. 최신본을 다시 불러옵니다')

export function createHandlers(ward: MockWard) {
  return [
    http.post('*/api/auth/login', async ({ request }) => {
      const result = ward.login((await request.json()) as LoginRequest)
      return result
        ? HttpResponse.json(result)
        : problem(401, 'Unauthorized', '아이디 또는 비밀번호가 틀렸습니다.', 'NURSE_LOGIN_FAILED')
    }),

    // 서버 local(permit-all)처럼 토큰이 없으면 통과, 틀리거나 만료됐으면 401. 통과하면 아래 핸들러로 넘긴다
    http.all('*/api/*', ({ request }) => {
      if (ward.checkToken(bearer(request)) !== 'invalid') return undefined
      return problem(
        401,
        'Unauthorized',
        '로그인이 필요합니다. 토큰이 없거나 만료되었습니다.',
        'COMMON_UNAUTHORIZED',
      )
    }),

    // permit-all 이라도 토큰 없이 부르면 401(서버 AuthController 와 같음)
    http.get('*/api/auth/me', ({ request }) => {
      const me = ward.me(bearer(request))
      return me
        ? HttpResponse.json(me)
        : problem(
            401,
            'Unauthorized',
            '로그인이 필요합니다. 토큰이 없거나 만료되었습니다.',
            'COMMON_UNAUTHORIZED',
          )
    }),

    http.get('*/api/wards/:wardId/snapshot', ({ params }) =>
      params.wardId === ward.wardId ? HttpResponse.json(ward.snapshot()) : notFound(),
    ),

    http.get('*/api/wards/:wardId/patients', ({ params }) =>
      params.wardId === ward.wardId ? HttpResponse.json(ward.patients()) : notFound(),
    ),

    http.get('*/api/wards/:wardId/pending', ({ params }) =>
      params.wardId === ward.wardId ? HttpResponse.json(ward.pending()) : notFound(),
    ),

    http.get('*/api/drafts/:id', ({ params }) => {
      const draft = ward.draft(String(params.id))
      return draft ? HttpResponse.json(draft) : notFound()
    }),

    http.put('*/api/drafts/:id', async ({ params, request }) => {
      const result = ward.updateDraft(String(params.id), (await request.json()) as DraftUpdate)
      if (!result) return notFound()
      return 'conflict' in result ? conflict() : HttpResponse.json(result)
    }),

    http.post('*/api/drafts/:id/confirm', async ({ params, request }) => {
      const result = ward.confirmDraft(String(params.id), (await request.json()) as DraftConfirm)
      if (!result) return notFound()
      return 'conflict' in result ? conflict() : HttpResponse.json(result)
    }),

    http.post('*/api/drafts/:id/copied', ({ params }) => {
      const result = ward.markCopied(String(params.id))
      return result ? HttpResponse.json(result) : notFound()
    }),

    http.post('*/api/dictations/:id/resolve', async ({ params, request }) => {
      const { emrPatientId } = (await request.json()) as { emrPatientId: string }
      // 초안은 나중에 charting.draft.ready 로 온다. 받아들였다는 뜻으로 202 만 돌려준다
      const ok = ward.resolveDictation(String(params.id), emrPatientId)
      return ok ? new HttpResponse(null, { status: 202 }) : notFound()
    }),

    http.post('*/api/dev/events', async ({ request }) => {
      const result = ward.createEvent((await request.json()) as DevEventRequest)
      return result ? new HttpResponse(null, { status: 204 }) : notFound()
    }),

    http.post('*/api/dev/proximity', async ({ request }) => {
      const ok = ward.proximity((await request.json()) as DevProximityRequest)
      return ok ? new HttpResponse(null, { status: 204 }) : notFound()
    }),

    http.post('*/api/dev/monitoring', async ({ request }) => {
      const ok = ward.setMonitoring((await request.json()) as DevMonitoringRequest)
      return ok ? new HttpResponse(null, { status: 204 }) : notFound()
    }),

    http.post('*/api/dev/device', async ({ request }) => {
      const ok = ward.setDevice((await request.json()) as DevDeviceRequest)
      return ok ? new HttpResponse(null, { status: 204 }) : notFound()
    }),

    http.post('*/api/dev/reset', () => {
      ward.reset()
      return new HttpResponse(null, { status: 204 })
    }),

    http.post('*/api/dev/patient', async ({ request }) => {
      const ok = ward.changePatient((await request.json()) as DevPatientRequest)
      return ok ? new HttpResponse(null, { status: 204 }) : notFound()
    }),
  ]
}
