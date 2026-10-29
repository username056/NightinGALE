import { expect, test } from 'vitest'
import { toEmrText, unsureKeys } from './format.ts'

const fields = {
  focus: '체위변경',
  data: '  305호 2번 침상. ',
  action: '우측위로 체위변경함.',
  response: '(확인 필요)',
}

test('EMR 붙여 넣기 글은 칸마다 한 줄이고 앞뒤 공백을 지운다', () => {
  expect(toEmrText(fields)).toBe(
    'Focus: 체위변경\nD: 305호 2번 침상.\nA: 우측위로 체위변경함.\nR: (확인 필요)',
  )
})

test('(확인 필요)가 남은 칸을 찾는다', () => {
  expect(unsureKeys(fields)).toEqual(['response'])
  expect(unsureKeys({ ...fields, response: '편안해 보임' })).toEqual([])
})
