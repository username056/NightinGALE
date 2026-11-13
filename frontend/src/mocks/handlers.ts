// 백엔드 REST 와 같은 경로·응답의 MSW 핸들러. 브라우저(setupWorker)와 테스트(setupServer)가 같이 쓴다.
// /api/dev/* 만 목 전용이다(실제 서버의 개발용 입구는 /api/internal/dev/* 이고 서비스 키 전용).
import { http, HttpResponse } from 'msw'
import type {
  ConfirmResult,
  DevDeviceRequest,
  DevEventRequest,
  DevMonitoringRequest,
  DevPatternRequest,
  DevPatientRequest,
  DevProximityRequest,
  DraftConfirm,
  DraftFieldsUpdate,
  LoginRequest,
} from '../api/types.ts'
import { createEmrHandlers, MockEmr } from './emr.ts'
import { isMockError, type MockError, type MockWard } from './ward.ts'

const TITLE: Record<number, string> = {
  400: 'Bad Request',
  401: 'Unauthorized',
  404: 'Not Found',
  409: 'Conflict',
}

/** 서버와 같은 ProblemDetail. code 는 서버 ErrorCode 이름 */
function problem(
  status: number,
  title: string,
  detail?: string,
  code?: string,
  details?: Record<string, unknown>,
) {
  return HttpResponse.json(
    { type: 'about:blank', title, status, detail, code, ...(details ? { details } : {}) },
    { status, headers: { 'Content-Type': 'application/problem+json' } },
  )
}

const fromError = ({ error }: MockError) =>
  problem(error.status, TITLE[error.status] ?? 'Error', error.detail, error.code, error.details)

/** 결과가 목 오류면 ProblemDetail, 아니면 200 JSON */
const reply = (result: object) =>
  isMockError(result) ? fromError(result) : HttpResponse.json(result)

const bearer = (request: Request) =>
  request.headers.get('Authorization')?.replace(/^Bearer /, '') ?? null

const notFound = () => problem(404, 'Not Found', '대상을 찾을 수 없습니다')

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

    // 환자 EMR 화면용 목 EMR(mocks/emr.ts). 초안 확정 핸들러보다 앞에 둔다
    ...createEmrHandlers(new MockEmr(ward)),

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
      return draft
        ? HttpResponse.json(draft)
        : problem(404, 'Not Found', '초안을 찾을 수 없습니다.', 'CHARTING_DRAFT_NOT_FOUND')
    }),

    http.patch('*/api/drafts/:id/fields', async ({ params, request }) =>
      reply(ward.updateDraftFields(String(params.id), (await request.json()) as DraftFieldsUpdate)),
    ),

    // 확정자·복사한 사람은 토큰의 간호사(서버와 같음). 토큰 없이 부르면 시드 첫 간호사로 본다
    http.post('*/api/drafts/:id/confirm', async ({ params, request }) =>
      reply(
        ward.confirmDraft(
          String(params.id),
          (await request.json()) as DraftConfirm,
          ward.staffIdOf(bearer(request)),
        ),
      ),
    ),

    http.post('*/api/drafts/:id/discard', async ({ params, request }) => {
      const { version } = (await request.json()) as { version: number }
      return reply(ward.discardDraft(String(params.id), version))
    }),

    // 경보 이력(최신순)
    http.get('*/api/alerts', ({ request }) => {
      const params = new URL(request.url).searchParams
      const size = Number(params.get('size') ?? 50)
      return HttpResponse.json(ward.alertPage(size, params.get('emrPatientId')))
    }),

    // 현장 확인. NOT_FALL 이면 서버처럼 그 경보의 후속 초안도 같이 폐기한다
    http.post('*/api/alerts/:id/confirm', async ({ params, request }) => {
      const { result } = (await request.json()) as { result: ConfirmResult }
      return reply(ward.confirmAlert(String(params.id), result, ward.staffIdOf(bearer(request))))
    }),

    http.post('*/api/drafts/:id/copied', ({ params, request }) =>
      reply(ward.markCopied(String(params.id), ward.staffIdOf(bearer(request)))),
    ),

    http.post('*/api/drafts/:id/resend', ({ params }) => {
      const error = ward.resendDraft(String(params.id))
      return error ? fromError(error) : HttpResponse.json({ draftId: params.id }, { status: 202 })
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

    // 실제 서버는 POST /api/internal/dev/patterns(서비스 키). 목은 브라우저에서 부르도록 /api/dev 에 둔다
    http.post('*/api/dev/patterns', async ({ request }) => {
      const ok = ward.addPattern((await request.json()) as DevPatternRequest)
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
