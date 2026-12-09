import { useEffect, useMemo, useRef, useState } from 'react';
import { apiFetch } from './auth';
import './ReservationHistory.css';

const STATUS_LABELS = {
  RESERVED: '예약 예정', CHECKIN_WAIT: '체크인 대기', ONGOING: '이용 시간 중 · 체크인 미확인',
  PAST: '지난 예약 · 체크인 미확인', CHECKED_IN: '체크인 완료',
  CANCELLED: '취소', AUTO_CANCELLED: '자동 취소',
};
const STATUS_CLASS = {
  RESERVED: 'reserved', CHECKIN_WAIT: 'reserved', ONGOING: 'in-use', PAST: 'completed', CHECKED_IN: 'completed',
  CANCELLED: 'cancelled', AUTO_CANCELLED: 'cancelled',
};

async function readJson(response) {
  const body = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(body.detail || body.message || `API 오류 (${response.status})`);
  return body;
}

export default function ReservationHistory({ headerActions }) {
  const [items, setItems] = useState([]);
  const [status, setStatus] = useState('ALL');
  const [sort, setSort] = useState('latest');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [actionError, setActionError] = useState('');
  const [cancellingId, setCancellingId] = useState(null);
  const pendingCancellation = useRef(false);
  const [reasons, setReasons] = useState([]);
  const [reasonError, setReasonError] = useState('');
  const [selectedReasons, setSelectedReasons] = useState({});
  const [reasonAttempt, setReasonAttempt] = useState(0);
  const [refreshKey, setRefreshKey] = useState(0);
  const [now, setNow] = useState(Date.now);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true); setError('');
    apiFetch('/api/reservations/my', { signal: controller.signal })
      .then(readJson)
      .then(data => {
        if (!Array.isArray(data)) throw new Error('예약 이력 응답 형식이 올바르지 않습니다.');
        if (!controller.signal.aborted) { setItems(data); setNow(Date.now()); }
      })
      .catch(e => { if (!controller.signal.aborted) setError(e.message); })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [refreshKey]);

  useEffect(() => {
    const controller = new AbortController();
    setReasonError('');
    apiFetch('/api/cancellation-reasons', { signal: controller.signal })
      .then(readJson)
      .then(data => {
        if (!controller.signal.aborted) setReasons(data);
      })
      .catch(error => {
        if (!controller.signal.aborted) setReasonError(error.message);
      });
    return () => controller.abort();
  }, [reasonAttempt]);

  // 화면을 열어 둔 동안에도 시작/종료 경계에 따라 상태와 취소 버튼을 갱신합니다.
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, []);

  const reservations = useMemo(() => items.map(item => {
    const start = Date.parse(item.starts_at), end = Date.parse(item.ends_at);
    // 시작 후 체크인 제한 시간(서버가 cancel_until 로 알려 줌)까지는 '체크인 대기'이고 취소할 수 있다 (US-09 AC1).
    const cancelUntil = item.cancel_until ? Date.parse(item.cancel_until) : start;
    const displayStatus = item.status === 'RESERVED'
      ? end <= now ? 'PAST' : start > now ? 'RESERVED' : cancelUntil > now ? 'CHECKIN_WAIT' : 'ONGOING'
      : item.status;
    return { ...item, displayStatus, can_cancel: item.can_cancel && cancelUntil > now };
  }), [items, now]);

  const filtered = useMemo(() => reservations
    .filter(item => status === 'ALL' || item.displayStatus === status)
    .sort((a, b) => {
      const order = Date.parse(b.starts_at) - Date.parse(a.starts_at) || b.id - a.id;
      return sort === 'latest' ? order : -order;
    }), [reservations, status, sort]);

  async function cancelReservation(item) {
    const reason = selectedReasons[item.id];
    if (pendingCancellation.current || !item.can_cancel || !reason) return;
    if (!window.confirm(`${item.date} ${item.start_time} 예약을 취소할까요?`)) return;
    pendingCancellation.current = true;
    setCancellingId(item.id); setActionError(''); setNotice('');
    try {
      const result = await readJson(await apiFetch(`/api/reservations/${item.id}/cancel`, {
        method: 'PATCH',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ cancel_reason: reason }),
      }));
      setItems(current => current.map(value => value.id === item.id ? { ...value, status: 'CANCELLED', can_cancel: false } : value));
      setNotice(result.message || '예약이 취소되었습니다.');
    } catch (e) { setActionError(e.message); }
    finally {
      pendingCancellation.current = false;
      setCancellingId(null);
      setRefreshKey(value => value + 1);
    }
  }

  return (
    <div className="rh-page">
      <header className="rh-header">
        <div><p className="rh-eyebrow">도서관 좌석 예약</p><h1>내 예약 이력</h1></div>
        {headerActions}
      </header>
      <main className="rh-main">
        <section className="rh-panel" aria-labelledby="history-title">
          <div className="rh-heading"><div><h2 id="history-title">전체 예약 내역</h2>
            <p>지난 예약과 취소 내역까지 한곳에서 확인하세요.</p></div>
            <button className="rh-refresh" type="button" disabled={loading || cancellingId !== null}
              onClick={() => setRefreshKey(value => value + 1)}>새로고침</button>
          </div>
          <div className="rh-summary">
            <div><span>전체</span><strong>{reservations.length}</strong></div>
            {Object.entries(STATUS_LABELS).map(([value, label]) => (
              <div key={value}><span>{label}</span><strong>{reservations.filter(item => item.displayStatus === value).length}</strong></div>
            ))}
          </div>
          <div className="rh-controls">
            <label>예약 상태<select value={status} onChange={e => setStatus(e.target.value)}>
              <option value="ALL">전체 상태</option>
              {Object.entries(STATUS_LABELS).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
            </select></label>
            <label>정렬<select value={sort} onChange={e => setSort(e.target.value)}>
              <option value="latest">이용일 최신순</option><option value="oldest">이용일 오래된순</option>
            </select></label>
            <span className="rh-count">{filtered.length}건</span>
          </div>
          {notice && <p className="rh-success" role="status">{notice}</p>}
          {reasonError && <div className="rh-error" role="alert">
            취소 사유를 불러오지 못했습니다. {reasonError}
            <button type="button" onClick={() => setReasonAttempt(value => value + 1)}>사유 다시 조회</button>
          </div>}
          {actionError && <p className="rh-error" role="alert">{actionError}</p>}
          {error && <div className="rh-error" role="alert">{error}
            <button type="button" disabled={loading || cancellingId !== null} onClick={() => setRefreshKey(value => value + 1)}>다시 조회</button>
          </div>}
          {loading ? <p className="rh-empty" role="status">예약 이력을 불러오는 중…</p> : error ? null : filtered.length === 0 ? (
            <p className="rh-empty">{items.length === 0 ? '아직 예약 이력이 없습니다.' : '선택한 상태의 예약이 없습니다.'}</p>
          ) : <div className="rh-list" aria-label="예약 목록">
            {filtered.map(item => <article key={item.id} className="rh-reservation">
              <div className="rh-card-top"><span className={`rh-badge rh-${STATUS_CLASS[item.displayStatus] || 'unknown'}`}>
                {STATUS_LABELS[item.displayStatus] || item.displayStatus || '알 수 없음'}
              </span><span className="rh-id">예약 #{item.id}</span></div>
              <div className="rh-card-body">
                <div><h3>{item.floor == null ? '좌석 정보 없음' : `${item.floor}층 ${item.seat_number}번 좌석`}</h3>
                  {item.room_name && <p className="rh-room">{item.room_name}</p>}
                  <p className="rh-date">{item.date.replaceAll('-', '.')}<span>{item.start_time}–{item.end_time}</span></p>
                </div>
                <div className="rh-cancel-controls">
                  {item.can_cancel && <label>
                    취소 사유
                    <select value={selectedReasons[item.id] ?? ''}
                      disabled={cancellingId !== null || !reasons.length}
                      onChange={event => {
                        const reason = event.target.value;
                        setSelectedReasons(previous => ({ ...previous, [item.id]: reason }));
                      }}>
                      <option value="">{reasons.length ? '사유를 선택해 주세요' : '사유 조회 대기'}</option>
                      {reasons.map(reason => <option key={reason.code} value={reason.code}>{reason.label}</option>)}
                    </select>
                  </label>}
                  <button type="button" className="rh-cancel"
                    disabled={!item.can_cancel || !selectedReasons[item.id] || cancellingId !== null}
                    onClick={() => cancelReservation(item)} aria-label={`예약 ${item.id} 취소`}>
                    {cancellingId === item.id ? '취소 중…' : item.status === 'CANCELLED' ? '취소됨' : item.can_cancel ? '예약 취소' : '취소 불가'}
                  </button>
                </div>
              </div>
            </article>)}
          </div>}
          <p className="rh-policy">예약 취소는 체크인 전, 이용 시작 후 체크인 제한 시간까지 가능합니다. 정렬은 예약한 이용 날짜와 시간을 기준으로 합니다.</p>
        </section>
      </main>
    </div>
  );
}
