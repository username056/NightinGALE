// Mock EMR 화면 공통. API 를 불러 표를 그린다.
// 값은 textContent 로만 넣는다. 간호기록에는 사람이 말한 글이 들어 있어 HTML 로 해석되면 안 된다.
const MockEmr = (() => {
  // 화면·API 주소 앞부분. 로컬은 "/", 서버는 Nginx 가 붙인 "/mock-emr/".
  // 서버에서 "/api/..." 로 부르면 같은 도메인의 우리 백엔드로 가므로, 이 파일(app.js)이 놓인 위치를 기준으로 삼는다
  const BASE = new URL('.', document.currentScript.src).pathname;
  const STATUS = { ADMITTED: '입원', DISCHARGED: '퇴원' };
  const TEMPLATE = { ROUNDING: '라운딩', FALL_FOLLOWUP: '낙상 후 관찰' };

  // 실패하면 응답의 detail(한국어 이유)을 담은 Error 를 던진다
  async function api(method, url, body) {
    const response = await fetch(url, {
      method,
      headers: body ? { 'Content-Type': 'application/json' } : {},
      body: body ? JSON.stringify(body) : undefined,
    });
    const data = await response.json().catch(() => null);
    if (!response.ok) {
      throw new Error((data && data.detail) || `요청이 실패했습니다 (${response.status})`);
    }
    return data;
  }

  function time(iso) {
    return iso ? new Date(iso).toLocaleString('ko-KR', { timeZone: 'Asia/Seoul' }) : '-';
  }

  // attrs 의 text 는 textContent, 나머지는 요소 속성(className, value, checked 등)으로 넣는다
  function el(tag, attrs = {}, ...children) {
    const node = document.createElement(tag);
    for (const [key, value] of Object.entries(attrs)) {
      if (key === 'text') {
        node.textContent = value;
      } else {
        node[key] = value;
      }
    }
    node.append(...children);
    return node;
  }

  function say(target, text, ok) {
    target.textContent = text;
    target.className = `message ${ok ? 'ok' : 'error'}`;
  }

  // 병실·침상·낙상 고위험·입원 상태 입력칸. changes() 가 환자 수정(MEMR-04) 본문을 만든다.
  // 화면을 그릴 때의 값과 달라진 칸만 담는다. 네 칸을 다 보내면 다른 화면에서 먼저 저장한 값을
  // 이 화면이 들고 있던 옛 값으로 되돌리기 때문이다. 바뀐 칸이 없으면 빈 객체
  function editor(patient) {
    const room = el('input', { type: 'text', className: 'room', value: patient.roomName });
    const bed = el('input', { type: 'number', className: 'bed', min: 1, value: patient.bedNo });
    const risk = el('input', { type: 'checkbox', checked: patient.fallHighRisk });
    const status = el(
      'select',
      {},
      ...Object.entries(STATUS).map(([value, label]) => el('option', { value, text: label })),
    );
    status.value = patient.status;
    return {
      room,
      bed,
      risk,
      status,
      changes: () => {
        const changed = {};
        if (room.value !== patient.roomName) changed.roomName = room.value;
        if (Number(bed.value) !== patient.bedNo) changed.bedNo = Number(bed.value);
        if (risk.checked !== patient.fallHighRisk) changed.fallHighRisk = risk.checked;
        if (status.value !== patient.status) changed.status = status.value;
        return changed;
      },
    };
  }

  function update(emrPatientId, changes) {
    return api('PATCH', `${BASE}api/patients/${encodeURIComponent(emrPatientId)}`, changes);
  }

  // 입원 환자 명단(BASE). 줄마다 고쳐서 저장한다
  async function listPage() {
    const ward = document.getElementById('ward');
    const rows = document.getElementById('rows');
    const message = document.getElementById('message');
    ward.value = new URLSearchParams(location.search).get('wardId') || 'ward-3';

    function row(patient) {
      const edit = editor(patient);
      const save = el('button', { type: 'button', text: '저장' });
      save.addEventListener('click', async () => {
        const changes = edit.changes();
        if (Object.keys(changes).length === 0) {
          say(message, `${patient.emrPatientId} ${patient.name}: 바뀐 값이 없습니다.`, false);
          return;
        }
        try {
          const saved = await update(patient.emrPatientId, changes);
          say(
            message,
            `${saved.emrPatientId} ${saved.name}: ${saved.roomName} ${saved.bedNo}번, ${STATUS[saved.status]}으로 저장했습니다.`,
            true,
          );
          await load();
        } catch (e) {
          say(message, e.message, false);
        }
      });
      const link = el('a', {
        href: `${BASE}patients/${encodeURIComponent(patient.emrPatientId)}`,
        text: patient.emrPatientId,
      });
      return el(
        'tr',
        {},
        el('td', {}, link),
        el('td', { text: patient.name }),
        el('td', {}, edit.room),
        el('td', {}, edit.bed),
        el('td', {}, edit.risk),
        el('td', {}, edit.status),
        el('td', { text: time(patient.updatedAt) }),
        el('td', {}, save),
      );
    }

    async function load() {
      try {
        const patients = await api('GET', `${BASE}api/patients?wardId=${encodeURIComponent(ward.value)}`);
        rows.replaceChildren(...patients.map(row));
        if (patients.length === 0) {
          rows.append(el('tr', {}, el('td', { colSpan: 8, className: 'empty', text: '입원 환자가 없습니다.' })));
        }
      } catch (e) {
        say(message, e.message, false);
      }
    }

    // 받은 간호기록을 지우고 환자를 시드 값으로 되돌린다. 되돌릴 수 없어 한 번 더 묻는다
    document.getElementById('reset').addEventListener('click', async () => {
      if (!confirm('받은 간호기록을 모두 지우고 환자 정보와 시드 간호기록을 처음 값으로 되돌립니다. 계속할까요?')) {
        return;
      }
      try {
        await api('POST', `${BASE}admin/reset`);
        say(message, '처음 상태로 되돌렸습니다.', true);
        await load();
      } catch (e) {
        say(message, e.message, false);
      }
    });
    document.getElementById('reload').addEventListener('click', load);
    await load();
  }

  // 환자 화면(BASE + patients/{환자 ID}). 정보·수정·간호기록(받은 기록과 시드 기록, 출처로 구분)
  async function patientPage() {
    const emrPatientId = decodeURIComponent(location.pathname.split('/').pop());
    const info = document.getElementById('info');
    const form = document.getElementById('form');
    const message = document.getElementById('message');
    const records = document.getElementById('records');
    const count = document.getElementById('count');
    document.title = `Mock EMR · ${emrPatientId}`;

    async function loadPatient() {
      const p = await api('GET', `${BASE}api/patients/${encodeURIComponent(emrPatientId)}`);
      const items = [
        ['환자 ID', p.emrPatientId],
        ['이름', p.name],
        ['생년월일', p.birthDate],
        ['성별', { F: '여', M: '남' }[p.sex] || p.sex],
        ['진단', p.diagnosis],
        ['입원일', p.admittedAt],
        ['병실·침상', `${p.roomName} ${p.bedNo}번`],
        ['낙상 고위험', p.fallHighRisk ? '예' : '아니요'],
        ['상태', STATUS[p.status] || p.status],
        ['마지막 변경', time(p.updatedAt)],
      ];
      info.replaceChildren(...items.flatMap(([k, v]) => [el('dt', { text: k }), el('dd', { text: v })]));

      const edit = editor(p);
      const save = el('button', { type: 'button', text: '저장' });
      save.addEventListener('click', async () => {
        const changes = edit.changes();
        if (Object.keys(changes).length === 0) {
          say(message, '바뀐 값이 없습니다.', false);
          return;
        }
        try {
          await update(emrPatientId, changes);
          say(message, '저장했습니다.', true);
          await loadPatient();
        } catch (e) {
          say(message, e.message, false);
        }
      });
      form.replaceChildren(
        el('label', {}, '병실 ', edit.room),
        el('label', {}, '침상 ', edit.bed),
        el('label', {}, edit.risk, ' 낙상 고위험'),
        el('label', {}, '상태 ', edit.status),
        save,
      );
    }

    function record(r) {
      const fields = r.fields.map((f) => el('tr', {}, el('th', { text: f.key }), el('td', { text: f.value })));
      return el(
        'article',
        { className: 'record' },
        el('h3', {}, el('span', { className: 'badge', text: TEMPLATE[r.templateType] || r.templateType }), ` ${r.recordId}`),
        el('div', {
          className: 'meta',
          text: `간호 일시 ${time(r.recordedAt)} · 작성 ${r.authorStaffId} · 받은 시각 ${time(r.createdAt)} · 출처 ${r.source}`,
        }),
        el('table', {}, el('tbody', {}, ...fields)),
      );
    }

    async function loadRecords() {
      try {
        const list = await api('GET', `${BASE}emr/nursing-records?emrPatientId=${encodeURIComponent(emrPatientId)}`);
        count.textContent = `${list.length}건`;
        records.replaceChildren(
          ...(list.length ? list.map(record) : [el('p', { className: 'empty', text: '간호기록이 없습니다.' })]),
        );
      } catch (e) {
        records.replaceChildren(el('p', { className: 'message error', text: e.message }));
      }
    }

    try {
      await loadPatient();
    } catch (e) {
      say(message, e.message, false);
    }
    document.getElementById('refresh').addEventListener('click', loadRecords);
    await loadRecords();
    // 다른 곳에서 보낸 기록이 화면을 다시 열지 않아도 보이게 5초마다 다시 부른다
    setInterval(loadRecords, 5000);
  }

  return { listPage, patientPage };
})();
