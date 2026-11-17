import { expect, test } from 'vitest'
import { zoneUse } from './zoneUse.ts'

test('병실로 온 구역은 이름으로 병실·업무·출입 금지·휴게를 나누고, 나머지는 서버 종류를 그대로 쓴다', () => {
  expect(zoneUse({ kind: 'room', label: '222호' })).toBe('ward')
  expect(zoneUse({ kind: 'room', label: '간호사실' })).toBe('staff')
  expect(zoneUse({ kind: 'room', label: '처치실' })).toBe('staff')
  expect(zoneUse({ kind: 'room', label: '관계자 외 출입 금지' })).toBe('restricted')
  expect(zoneUse({ kind: 'room', label: '휴게실' })).toBe('lounge')
  expect(zoneUse({ kind: 'corridor', label: '복도' })).toBe('corridor')
  expect(zoneUse({ kind: 'toilet', label: '화장실' })).toBe('toilet')
  expect(zoneUse({ kind: 'exit', label: '비상계단' })).toBe('exit')
})
