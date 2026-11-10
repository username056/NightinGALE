import type { DeviceStatus, Patient } from '../../api/types.ts'

/**
 * 센서 연결 상태에 보일 장치. 환자 태그는 지금 환자에 연결된 것만 보인다.
 * 서버는 병동에 등록된 장치를 모두 싣는데(시드의 patient-tag-02·03 처럼 쓰지 않는 여분 태그 포함),
 * 아무 환자에게도 달리지 않은 태그는 끊겨 있어도 간호사가 할 일이 없다. 환자에 연결하면 다시 보인다
 */
export function inUseDevices(devices: DeviceStatus[], patients: Patient[]): DeviceStatus[] {
  const linked = new Set(patients.flatMap((p) => (p.tagId ? [p.tagId] : [])))
  return devices.filter((d) => d.kind !== 'patient_tag' || linked.has(d.deviceId))
}
