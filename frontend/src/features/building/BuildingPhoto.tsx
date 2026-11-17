// 병원 건물 사진(public/building/hospital.jpg) 위에 층마다 누르는 영역을 정확히 얹은 화면.
// 사진(16:9)은 화면을 꽉 채운다(비율이 다르면 가장자리가 조금 잘린다).
// 사진 그대로라 실사다. 시간대는 사진 위에 색을 곱하고(새벽·노을·밤), 하늘 부분(sky_mask)만 시간대 하늘로 바꾸며,
// 밤에는 유리창(glow_mask)에 불을 켠다. 층 좌표는 사진 픽셀(1536×1024)로 잰 값이다.
import type { CSSProperties } from 'react'
import { FLOORS, floorLabel, type Floor } from './building.ts'
import { floorPolygons, IMG_H, IMG_W, VIEW } from './photoFloors.ts'
import type { SkyPhase } from './sky.ts'
import styles from './BuildingPhoto.module.css'

const PHOTO = '/building/hospital.jpg'
const SKY_MASK = '/building/sky_mask.png'
const GLOW_MASK = '/building/glow_mask.png'

interface Grade {
  /** 사진에 곱할 색. 없으면 사진 그대로 */
  tint: string | null
  tintOpacity: number
  /** 하늘을 시간대 하늘로 바꾸는 정도 */
  sky: number
  glow: number
}

const GRADES: Record<SkyPhase, Grade> = {
  day: { tint: null, tintOpacity: 0, sky: 0, glow: 0 },
  dawn: { tint: '#c9a6c8', tintOpacity: 0.45, sky: 0.9, glow: 0.35 },
  dusk: { tint: '#d98a62', tintOpacity: 0.5, sky: 0.95, glow: 0.7 },
  night: { tint: '#1c2a55', tintOpacity: 0.78, sky: 1, glow: 1 },
}

// 별 자리(고정 수열). 하늘 마스크 밖은 가려진다
const STARS = Array.from({ length: 90 }, (_, i) => ({
  x: (i * 173.3) % IMG_W,
  y: (i * 61.7) % 470,
  r: 0.8 + ((i * 7) % 3) * 0.5,
  delay: (i % 9) * 0.4,
}))

export interface BuildingPhotoProps {
  sky: SkyPhase
  hovered?: number | null
  onHover?(level: number | null): void
  onPick?(floor: Floor): void
  /** 들어가는 중인 층. 그 층으로 확대한다 */
  entering?: Floor | null
  /** 사진·하늘만 그린다(층 영역·이름표 없이). 로그인 화면 배경 */
  bare?: boolean
}

export function BuildingPhoto({
  sky,
  hovered = null,
  onHover = () => {},
  onPick = () => {},
  entering = null,
  bare = false,
}: BuildingPhotoProps) {
  const grade = GRADES[sky]
  const focus = entering ? floorPolygons(entering.level).focus : null
  const focusFloor = hovered !== null ? floorPolygons(hovered) : null
  return (
    <div
      className={styles.photo}
      data-entering={entering ? '' : undefined}
      style={
        focus
          ? ({ transformOrigin: `${focus[0] * 100}% ${focus[1] * 100}%` } as CSSProperties)
          : undefined
      }
    >
      <svg
        className={styles.svg}
        viewBox={`${VIEW.x} ${VIEW.y} ${VIEW.w} ${VIEW.h}`}
        preserveAspectRatio="xMidYMid slice"
        onMouseLeave={() => onHover(null)}
      >
        <defs>
          <mask id="bp-sky" maskUnits="userSpaceOnUse" x="0" y="0" width={IMG_W} height={IMG_H}>
            <image href={SKY_MASK} width={IMG_W} height={IMG_H} preserveAspectRatio="none" />
          </mask>
          <mask id="bp-glow" maskUnits="userSpaceOnUse" x="0" y="0" width={IMG_W} height={IMG_H}>
            <image href={GLOW_MASK} width={IMG_W} height={IMG_H} preserveAspectRatio="none" />
          </mask>
          <linearGradient id="bp-sky-dawn" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0" stopColor="#4d5fa8" />
            <stop offset="0.45" stopColor="#a594c8" />
            <stop offset="0.75" stopColor="#f1b7a9" />
            <stop offset="1" stopColor="#ffe2c4" />
          </linearGradient>
          <linearGradient id="bp-sky-dusk" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0" stopColor="#24306b" />
            <stop offset="0.4" stopColor="#6a4f93" />
            <stop offset="0.7" stopColor="#e07f6c" />
            <stop offset="1" stopColor="#ffc28b" />
          </linearGradient>
          <linearGradient id="bp-sky-night" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0" stopColor="#040918" />
            <stop offset="0.5" stopColor="#0c1636" />
            <stop offset="1" stopColor="#1d2b55" />
          </linearGradient>
          {/* 가리킨 층만 뚫린 가림막: 나머지를 살짝 어둡게 해 그 층이 또렷하게 떠 보이게 */}
          <mask id="bp-focus" maskUnits="userSpaceOnUse" x="0" y="0" width={IMG_W} height={IMG_H}>
            <rect width={IMG_W} height={IMG_H} fill="#fff" />
            {focusFloor && (
              <>
                <polygon points={focusFloor.front} fill="#000" />
                <polygon points={focusFloor.side} fill="#000" />
              </>
            )}
          </mask>
        </defs>

        {/* 사진 */}
        <image href={PHOTO} width={IMG_W} height={IMG_H} />

        {/* 시간대 색 */}
        {grade.tint && (
          <rect
            className={styles.layer}
            width={IMG_W}
            height={IMG_H}
            fill={grade.tint}
            opacity={grade.tintOpacity}
            style={{ mixBlendMode: 'multiply' }}
          />
        )}

        {/* 하늘만 시간대 하늘로 */}
        {sky !== 'day' && (
          <g mask="url(#bp-sky)" opacity={grade.sky} className={styles.layer}>
            <rect width={IMG_W} height={IMG_H} fill={`url(#bp-sky-${sky})`} />
            {(sky === 'night' || sky === 'dawn') &&
              STARS.map((s, i) => (
                <circle
                  key={i}
                  className={styles.star}
                  cx={s.x}
                  cy={s.y}
                  r={s.r}
                  style={{ animationDelay: `${s.delay}s` }}
                />
              ))}
            {sky === 'night' && (
              <g transform="translate(1480 150)">
                <circle r="34" fill="#f4f1e3" />
                <circle r="34" cx="-12" cy="6" fill="#0c1636" />
              </g>
            )}
          </g>
        )}

        {/* 밤 창 불빛 */}
        {grade.glow > 0 && (
          <rect
            className={styles.layer}
            width={IMG_W}
            height={IMG_H}
            fill="#ffcf8a"
            mask="url(#bp-glow)"
            opacity={grade.glow}
            style={{ mixBlendMode: 'screen' }}
          />
        )}

        {/* 가리킨 층 말고는 어둡게 */}
        <rect
          className={styles.dim}
          data-on={hovered !== null && !entering ? '' : undefined}
          width={IMG_W}
          height={IMG_H}
          mask="url(#bp-focus)"
        />

        {/* 층: 누르는 영역 + 가리킨 층 강조 */}
        {!bare &&
          FLOORS.map((floor) => {
            const p = floorPolygons(floor.level)
            const on = hovered === floor.level
            return (
              <g
                key={floor.level}
                className={styles.floor}
                data-hover={on || undefined}
                onMouseEnter={() => onHover(floor.level)}
                onClick={() => onPick(floor)}
              >
                <polygon points={p.front} />
                <polygon points={p.side} />
                <foreignObject
                  x={p.label[0]}
                  y={p.label[1] - 20}
                  width="220"
                  height="40"
                  className={styles.labelBox}
                >
                  <div className={styles.tag} data-hover={on || undefined}>
                    <span className={styles.level}>{floorLabel(floor)}</span>
                    <span className={styles.name}>{floor.name}</span>
                    {floor.home && <span className={styles.mine}>내 병동</span>}
                  </div>
                </foreignObject>
              </g>
            )
          })}
      </svg>
    </div>
  )
}
