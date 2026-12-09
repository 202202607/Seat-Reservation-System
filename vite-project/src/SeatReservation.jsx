import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { QRCodeSVG } from 'qrcode.react';
import './SeatReservation.css';
import CheckInQrScanner from './CheckInQrScanner';
import { apiFetch, getAuth } from './auth';
import { seoulDate } from './libraryDate';
import { createReservation, fetchSeatStatus, readJson, subscribeSeatChanges } from './seatApi';

const FLOORS = [1, 2, 3];

// 좌석 표시 상태 (US-04 AC2). 키는 서버의 display_status 값.
const SEAT_STATES = {
  AVAILABLE: { label: '예약 가능', className: 'is-available' },
  IN_USE: { label: '사용 중', className: 'is-in-use' },
  MINE: { label: '내 예약', className: 'is-mine' },
  RESERVED: { label: '예약됨', className: 'is-reserved' },
};

const toMinutes = (time) => {
  const [hour, minute] = time.split(':').map(Number);
  return hour * 60 + minute;
};

const toTime = (minutes) =>
  `${String(Math.floor(minutes / 60)).padStart(2, '0')}:${String(minutes % 60).padStart(2, '0')}`;

// 운영 시간·예약 단위는 서버 정책(policy)에서 받아 선택지를 만든다.
function buildTimeOptions(policy) {
  if (!policy) return null;
  const step = policy.slot_minutes;
  const first = Math.ceil(toMinutes(policy.open_time) / step);
  const last = Math.floor(toMinutes(policy.close_time) / step);
  return Array.from({ length: last - first + 1 }, (_, index) => toTime((first + index) * step));
}

function displayDate(value) {
  if (!value) return '날짜를 선택해 주세요';
  const [year, month, day] = value.split('-');
  return `${year}.${month}.${day}`;
}

const MAX_TIMEOUT_MS = 2_147_483_647;
const checkInTimeFormat = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
});

function makeCheckInUrl(reservation, token) {
  const url = new URL(window.location.href);
  url.search = '';
  url.searchParams.set('check_in', String(reservation.id));
  if (reservation.floor != null) url.searchParams.set('floor', String(reservation.floor));
  if (reservation.seat_number != null) url.searchParams.set('seat', String(reservation.seat_number));
  url.hash = new URLSearchParams({ token }).toString();
  return url.toString();
}

function removeCheckInLink() {
  const url = new URL(window.location.href);
  if (!url.searchParams.has('check_in')) return;
  for (const name of ['check_in', 'floor', 'seat']) url.searchParams.delete(name);
  const fragment = new URLSearchParams(url.hash.slice(1));
  if (fragment.has('token')) {
    fragment.delete('token');
    url.hash = fragment.toString();
  }
  window.history.replaceState(window.history.state, '', url);
}

function CheckInDialog({ reminder, onDismiss, onOpenScanner }) {
  const dialogRef = useRef(null);
  const issueRequest = useRef(null);
  const [qr, setQr] = useState(null);
  const [qrError, setQrError] = useState('');
  const [issuing, setIssuing] = useState(false);

  useEffect(() => {
    const dialog = dialogRef.current;
    if (!dialog.open) dialog.showModal();
    return () => issueRequest.current?.abort();
  }, []);

  useEffect(() => {
    if (!qr) return undefined;
    const timeout = setTimeout(() => {
      setQr(null);
      setQrError('QR 코드가 만료됐어요. 새 QR을 발급해 주세요.');
    }, Math.max(0, Date.parse(qr.expires_at) - Date.now()));
    return () => clearTimeout(timeout);
  }, [qr]);

  const { reservation, deadline } = reminder;
  const seat = [
    reservation.floor == null ? reservation.room_name : `${reservation.floor}층`,
    reservation.seat_number == null ? null : `${reservation.seat_number}번 좌석`,
  ].filter(Boolean).join(' ');

  async function toggleQr() {
    if (qr) {
      setQr(null);
      return;
    }
    if (issuing) return;

    const controller = new AbortController();
    const { signal } = controller;
    issueRequest.current = controller;
    setIssuing(true);
    setQrError('');
    try {
      const data = await apiFetch(
        `/api/reservations/${reservation.id}/check-in-token`,
        { method: 'POST', signal },
      ).then(readJson);
      if (!signal.aborted) setQr(data);
    } catch (error) {
      if (!signal.aborted) setQrError(`QR 발급에 실패했습니다. ${error.message}`);
    } finally {
      if (!signal.aborted) setIssuing(false);
    }
  }

  return (
    <dialog
      ref={dialogRef}
      className="library-card library-booking-panel"
      aria-labelledby="library-check-in-title"
      onClose={onDismiss}
      style={{ width: 'min(420px, calc(100% - 32px))' }}
    >
      <h2 id="library-check-in-title">체크인해 주세요</h2>
      <p>{seat || '예약 좌석'}의 이용 시간이 시작됐어요.</p>
      <p>체크인 마감 {checkInTimeFormat.format(deadline)}</p>
      {qrError && <p className="library-field-error" role="alert">{qrError}</p>}
      <div id="library-check-in-qr" hidden={!qr}>
        {qr && (
          <QRCodeSVG
            value={makeCheckInUrl(reservation, qr.token)}
            title="체크인용 좌석 예약 QR 코드"
            size={208}
            marginSize={4}
            style={{ display: 'block', width: '100%', maxWidth: 208, height: 'auto', margin: '0 auto 12px' }}
          />
        )}
      </div>
      <form method="dialog" className="library-time-fields">
        <button
          type="button"
          className="library-primary-button"
          aria-expanded={!!qr}
          aria-controls="library-check-in-qr"
          disabled={issuing}
          onClick={toggleQr}
        >
          {issuing ? 'QR 발급 중…' : qr ? 'QR 코드 숨기기' : 'QR 코드 보기'}
        </button>
        <button type="button" className="library-floor-tab" onClick={onOpenScanner}>QR 스캔</button>
        <button type="submit" className="library-floor-tab">닫기</button>
      </form>
    </dialog>
  );
}

function CheckInReminder({ reservationVersion, onOpenScanner }) {
  const [reminder, setReminder] = useState(null);
  const dismissed = useRef(new Set());

  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    let loading = false;
    let startTimer;
    let closeTimer;

    async function refresh() {
      if (signal.aborted || loading) return;
      loading = true;
      clearTimeout(startTimer);

      try {
        const reservations = await apiFetch('/api/reservations/my', { signal, cache: 'no-store' })
          .then(readJson);
        if (signal.aborted) return;

        const now = Date.now();
        const pending = reservations
          .filter((item) => item.status === 'RESERVED' && !dismissed.current.has(item.id))
          .map((reservation) => ({
            reservation,
            start: Date.parse(reservation.starts_at),
            deadline: Math.min(Date.parse(reservation.cancel_until), Date.parse(reservation.ends_at)),
          }))
          .filter(({ start, deadline }) => Number.isFinite(start) && start < deadline && now < deadline)
          .sort((first, second) => first.start - second.start);

        const current = pending.find(({ start }) => start <= now);
        const next = pending.find(({ start }) => start > now);
        setReminder(current ?? null);

        clearTimeout(closeTimer);
        if (current) {
          closeTimer = setTimeout(() => setReminder(null), current.deadline - now);
        }
        if (next) {
          startTimer = setTimeout(refresh, Math.min(next.start - now, MAX_TIMEOUT_MS));
        }
      } catch (error) {
        if (!signal.aborted) {
          setReminder(null);
          console.warn('체크인 안내용 예약 조회 실패', error);
        }
      } finally {
        loading = false;
      }
    }

    function onVisible() {
      if (document.visibilityState === 'visible') refresh();
    }

    refresh();
    document.addEventListener('visibilitychange', onVisible);
    return () => {
      controller.abort();
      clearTimeout(startTimer);
      clearTimeout(closeTimer);
      document.removeEventListener('visibilitychange', onVisible);
    };
  }, [reservationVersion]);

  if (!reminder) return null;

  const id = reminder.reservation.id;
  return (
    <CheckInDialog
      key={id}
      reminder={reminder}
      onOpenScanner={onOpenScanner}
      onDismiss={() => {
        dismissed.current.add(id);
        setReminder((current) => current?.reservation.id === id ? null : current);
      }}
    />
  );
}

export default function SeatReservation({ headerActions }) {
  const auth = getAuth();
  const loggedIn = !!auth;
  const [floor, setFloor] = useState(1);
  const [date, setDate] = useState(() => seoulDate());
  const [startTime, setStartTime] = useState('10:00');
  const [endTime, setEndTime] = useState('12:00');
  const [selectedSeatId, setSelectedSeatId] = useState(null);
  const [seatsWithStatus, setSeatsWithStatus] = useState([]);
  const [seatResponse, setSeatResponse] = useState(null);
  const policy = seatResponse?.date === date ? seatResponse.policy : null;
  const bookableDates = seatResponse?.policy.bookable_dates ?? [];
  const [refreshKey, setRefreshKey] = useState(0);
  const [reservationVersion, setReservationVersion] = useState(0);
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [notice, setNotice] = useState('');
  const [scanning, setScanning] = useState(false);
  const [checkInLink, setCheckInLink] = useState(() => ({
    id: new URLSearchParams(window.location.search).get('check_in'),
    token: new URLSearchParams(window.location.hash.slice(1)).get('token'),
  }));
  const { id: checkInId, token: checkInToken } = checkInLink;
  const validCheckInLink = /^[1-9][0-9]{0,18}$/.test(checkInId ?? '')
    && /^[A-Za-z0-9_-]{43}$/.test(checkInToken ?? '');
  const [checkInError, setCheckInError] = useState('');
  const [checkInNotice, setCheckInNotice] = useState('');
  const [checkInAttempt, setCheckInAttempt] = useState(0);
  const userId = auth?.user?.id;

  const openScanner = () => setScanning(true);
  const acceptScannedCheckIn = useCallback((link) => {
    setScanning(false);
    setCheckInNotice('');
    setCheckInLink(link);
    setCheckInAttempt((attempt) => attempt + 1);
  }, []);

  useEffect(() => {
    if (!loggedIn || !checkInId) return undefined;

    if (!validCheckInLink) {
      setCheckInError('유효한 체크인 토큰이 없습니다. 새 QR을 발급해 주세요.');
      return undefined;
    }

    const controller = new AbortController();
    const { signal } = controller;
    setCheckInError('');
    apiFetch(`/api/reservations/${checkInId}/check-in`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ token: checkInToken }),
      signal,
    })
      .then(async (response) => {
        if (!response.ok) await readJson(response);
        if (signal.aborted) return;

        removeCheckInLink();
        setCheckInLink({ id: null, token: null });
        setCheckInNotice('체크인이 완료되었습니다.');
        setReservationVersion((version) => version + 1);
        setRefreshKey((key) => key + 1);
      })
      .catch((error) => {
        if (!signal.aborted) setCheckInError(error.message);
      });

    return () => controller.abort();
  }, [loggedIn, userId, checkInId, checkInToken, validCheckInLink, checkInAttempt]);

  const duration = toMinutes(endTime) - toMinutes(startTime);
  const maxHours = policy?.max_reservation_hours;
  const timeError =
    duration <= 0
      ? '종료 시간은 시작 시간보다 늦어야 합니다.'
      : maxHours && duration > maxHours * 60
        ? `한 번에 최대 ${maxHours}시간까지 예약할 수 있습니다.`
        : '';
  const rangeError = policy && !bookableDates.includes(date)
    ? '선택한 날짜는 현재 예약할 수 없습니다. 예약 가능한 날짜를 선택해 주세요.'
    : '';
  const isInPast = !date || new Date(`${date}T${startTime}:00+09:00`).getTime() <= Date.now();

  // 조회 조건과 무관한 실시간 구독에서 최신 조건을 읽기 위한 ref
  const viewRef = useRef({ floor, date });
  viewRef.current = { floor, date };

  useEffect(() => {
    if (!loggedIn || !date || duration <= 0) {
      setLoading(false);
      return undefined;
    }
    const controller = new AbortController();
    setLoading(true);
    fetchSeatStatus({ floor, date, start: startTime, end: endTime }, controller.signal)
      .then((data) => {
        if (controller.signal.aborted) return;
        setSeatResponse({ ...data, floor, refreshKey });
        setSeatsWithStatus(data.seats);
        setSelectedSeatId((prev) => {
          if (prev == null) return null;
          const seat = data.seats.find((s) => s.seat_id === prev);
          return seat?.display_status === 'AVAILABLE' ? prev : null;
        });
      })
      .catch((error) => {
        if (!controller.signal.aborted) {
          setSeatsWithStatus([]);
          setNotice(`좌석 조회 실패: ${error.message}`);
        }
      })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [loggedIn, floor, date, startTime, endTime, duration, refreshKey]);

  // 다른 학생의 예약 등으로 좌석 상태가 바뀌면 보고 있는 층·날짜일 때만 다시 조회한다.
  useEffect(() => {
    if (!loggedIn) return undefined;
    const refresh = () => setRefreshKey((n) => n + 1);
    const unsubscribe = subscribeSeatChanges((change) => {
      const view = viewRef.current;
      if (change.floor === view.floor && change.date === view.date) refresh();
    }, { onReconnect: refresh });
    const refreshPolicy = () => { if (document.visibilityState === 'visible') refresh(); };
    const timer = setInterval(refreshPolicy, 60_000);
    document.addEventListener('visibilitychange', refreshPolicy);
    return () => {
      unsubscribe();
      clearInterval(timer);
      document.removeEventListener('visibilitychange', refreshPolicy);
    };
  }, [loggedIn]);

  const counts = Object.fromEntries(
    Object.keys(SEAT_STATES).map((state) => [state, seatsWithStatus.filter((seat) => seat.display_status === state).length])
  );

  const timeOptions = useMemo(() => buildTimeOptions(policy), [policy]);
  const startOptions = useMemo(() => timeOptions ? timeOptions.slice(0, -1) : [startTime], [timeOptions, startTime]);
  const endOptions = useMemo(() => timeOptions
    ? timeOptions.filter(time => toMinutes(time) > toMinutes(startTime)
        && toMinutes(time) - toMinutes(startTime) <= policy.max_reservation_hours * 60)
    : [endTime], [timeOptions, policy, startTime, endTime]);

  useEffect(() => {
    if (!policy) return;
    if (startOptions.length && !startOptions.includes(startTime)) setStartTime(startOptions[0]);
    else if (endOptions.length && !endOptions.includes(endTime)) setEndTime(endOptions[0]);
  }, [policy, startTime, endTime, startOptions, endOptions]);

  const selectedSeat = seatsWithStatus.find((seat) => seat.seat_id === selectedSeatId);
  const currentSeatResponse = seatResponse?.date === date && seatResponse.start === startTime
    && seatResponse.end === endTime && seatResponse.floor === floor && seatResponse.refreshKey === refreshKey;
  const canReserve = loggedIn && !loading && !saving && !!selectedSeat && currentSeatResponse
    && !timeError && !rangeError && !isInPast && startOptions.includes(startTime) && endOptions.includes(endTime)
    && selectedSeat.display_status === 'AVAILABLE';

  const updateFilter = (setter, value, resetSeat = false) => {
    setter(value);
    if (resetSeat) setSelectedSeatId(null);
    setNotice('');
  };

  async function reserveSeat() {
    if (!canReserve) return;
    setSaving(true);
    try {
      await createReservation({ seatId: selectedSeatId, date, start: startTime, end: endTime });
      setReservationVersion((version) => version + 1);
      setSelectedSeatId(null);
      setNotice(`${floor}층 ${selectedSeat.seat_number}번 좌석 예약이 완료되었습니다.`);
    } catch (error) {
      setNotice(`예약 실패: ${error.message}`);
    } finally {
      setSaving(false);
      setRefreshKey((n) => n + 1);
    }
  }

  return (
    <div className="library-page">
      <header className="library-header">
        <div className="library-brand">
          <div className="library-brand-mark" aria-hidden="true">▦</div>
          <div>
            <div className="library-brand-title">도서관 좌석 예약</div>
            <div className="library-brand-caption">
              LIBRARY SEAT RESERVATION
            </div>
          </div>
        </div>

        <div className="library-header-actions">
          <span className="library-demo-chip">프론트엔드 데모</span>
          {loggedIn && (
            <button type="button" className="library-floor-tab" aria-haspopup="dialog" onClick={openScanner}>
              QR 스캔
            </button>
          )}
          {headerActions}
        </div>
      </header>

      <main className="library-main">
        {checkInId && (
          <p className="library-notice" role="status">
            {!loggedIn ? '로그인하면 체크인을 진행합니다.' : checkInError || '체크인 중입니다…'}
            {loggedIn && checkInError && (
              <>
                {' '}
                {validCheckInLink && (
                  <button
                    type="button"
                    className="library-floor-tab"
                    onClick={() => setCheckInAttempt((attempt) => attempt + 1)}
                  >
                    다시 시도
                  </button>
                )}
                <button
                  type="button"
                  className="library-floor-tab"
                  onClick={() => {
                    removeCheckInLink();
                    setCheckInLink({ id: null, token: null });
                    setCheckInError('');
                  }}
                >
                  안내 닫기
                </button>
              </>
            )}
          </p>
        )}
        {checkInNotice && <p className="library-notice" role="status">{checkInNotice}</p>}
        <div className="library-layout">
          <section className="library-card library-seat-panel" aria-labelledby="seats-title">
            <div className="library-card-heading">
              <div>
                <span className="library-section-label">SEAT MAP</span>
                <h2 id="seats-title">좌석 배치도</h2>
              </div>
              <span className="library-floor-pill">{floor}층 · 제{floor}열람실</span>
            </div>

            <div className="library-floor-tabs" aria-label="층 선택">
              {FLOORS.map((level) => (
                <button
                  key={level}
                  type="button"
                  className={`library-floor-tab ${level === floor ? 'is-current' : ''}`}
                  aria-pressed={level === floor}
                  onClick={() => updateFilter(setFloor, level, true)}
                >
                  {level}층
                </button>
              ))}
            </div>

            <div className="library-legend" aria-label="좌석 상태 범례">
              {Object.entries(SEAT_STATES).map(([state, { label, className }]) => (
                <span key={state}><i className={`library-dot ${className}`} />{label}</span>
              ))}
            </div>

            {!loggedIn && (
              <p className="library-small-note" role="status">로그인한 학생만 좌석 현황을 조회할 수 있습니다. 먼저 로그인해 주세요.</p>
            )}
            {loading && <p className="library-small-note">좌석 정보를 조회하는 중...</p>}

            <div className="library-room">
              <div className="library-seat-grid">
                {seatsWithStatus.map((seat) => {
                  const isSelected = selectedSeatId === seat.seat_id;
                  const state = SEAT_STATES[seat.display_status] ?? SEAT_STATES.RESERVED;
                  const occupiedByOther = seat.display_status === 'RESERVED' || seat.display_status === 'IN_USE';
                  return (
                    <button
                      type="button"
                      key={seat.seat_id}
                      className={`library-seat ${state.className} ${isSelected ? 'is-selected' : ''}`}
                      aria-label={`${floor}층 ${seat.seat_number}번 좌석, ${state.label}`}
                      aria-pressed={isSelected}
                      disabled={occupiedByOther}
                      onClick={() => {
                        if (seat.display_status === 'MINE') {
                          setNotice('내 예약 좌석입니다. 내 예약 목록에서 취소할 수 있습니다.');
                          setSelectedSeatId(null);
                        } else {
                          setSelectedSeatId(isSelected ? null : seat.seat_id);
                          setNotice('');
                        }
                      }}
                    >
                      <span className="library-seat-desk" aria-hidden="true" />
                      <strong>{String(seat.seat_number).padStart(2, '0')}</strong>
                      <small>{isSelected ? '선택됨' : state.label}</small>
                    </button>
                  );
                })}
              </div>
            </div>

            <div className="library-seat-stats">
              {Object.entries(SEAT_STATES).map(([state, { label }]) => (
                <span key={state}><b>{counts[state]}</b> {label}</span>
              ))}
            </div>
          </section>

          <aside className="library-sidebar">
            <section className="library-card library-booking-panel" aria-labelledby="booking-title">
              <div className="library-card-heading">
                <div className="library-booking-header">
                  <h2 id="booking-title">예약 정보</h2>
                  {policy && (
                    <div className="library-policy">
                      ⏱ <span>1회 최대 <strong>{policy.max_reservation_hours}시간</strong> 예약</span>
                    </div>
                  )}
                </div>
              </div>

              <div className="library-form-field">
                <label htmlFor="library-date">이용 날짜</label>
                <select id="library-date" value={date} disabled={!loggedIn || !bookableDates.length}
                  onChange={(event) => updateFilter(setDate, event.target.value, true)}>
                  {!bookableDates.includes(date) &&
                    <option value={date} disabled>{displayDate(date)}{policy ? ' · 예약 불가' : ''}</option>}
                  {bookableDates.map(day => <option key={day} value={day}>{displayDate(day)}</option>)}
                </select>
              </div>

              <div className="library-time-fields">
                <div className="library-form-field">
                  <label htmlFor="library-start">시작 시간</label>
                  <select id="library-start" value={startTime} onChange={(event) => {
                    const value = event.target.value;
                    if (policy && (endTime <= value || toMinutes(endTime) - toMinutes(value) > policy.max_reservation_hours * 60)) {
                      const nextEnd = timeOptions.find(time => time > value);
                      if (nextEnd) setEndTime(nextEnd);
                    }
                    updateFilter(setStartTime, value);
                  }}>
                    {startOptions.map((time) => <option key={time} value={time}>{time}</option>)}
                  </select>
                </div>
                <div className="library-form-field">
                  <label htmlFor="library-end">종료 시간</label>
                  <select id="library-end" value={endTime} onChange={(event) => updateFilter(setEndTime, event.target.value)}>
                    {endOptions.map((time) => <option key={time} value={time}>{time}</option>)}
                  </select>
                </div>
              </div>

              <div className={`library-duration ${timeError ? 'has-error' : ''}`}>
                <span>선택한 이용 시간</span>
                <strong>{duration > 0 ? `${duration / 60}시간` : '확인 필요'}</strong>
              </div>
              {timeError ? <p className="library-field-error" role="alert">{timeError}</p> : null}
              {!timeError && rangeError ? <p className="library-field-error" role="alert">{rangeError}</p> : null}
              {!timeError && !rangeError && isInPast ? <p className="library-field-error">이미 지난 시간은 예약할 수 없습니다.</p> : null}

              <div className="library-selection-summary">
                <span>선택한 좌석</span>
                <strong>{selectedSeat ? `${floor}층 · ${selectedSeat.seat_number}번 좌석` : '좌석을 선택해 주세요'}</strong>
                <small>{displayDate(date)} · {startTime} ~ {endTime}</small>
              </div>

              <button type="button" className="library-primary-button" onClick={reserveSeat} disabled={!canReserve}>
                {!loggedIn ? '로그인 후 예약할 수 있습니다' : selectedSeat ? '이 좌석 예약하기' : '좌석을 선택해 주세요'}
              </button>
              {notice && <p className="library-notice" role="status">{notice}</p>}
              {policy && (
                <p className="library-help">
                  운영 시간 {policy.open_time}~{policy.close_time} · {policy.slot_minutes}분 단위 · 선택한 이용일의 예약 한도 오늘부터 +{policy.max_advance_days}일
                </p>
              )}
            </section>
          </aside>
        </div>
      </main>
      {loggedIn && !checkInId && !scanning && (
        <CheckInReminder key={userId} reservationVersion={reservationVersion} onOpenScanner={openScanner} />
      )}
      {loggedIn && scanning && (
        <CheckInQrScanner onScan={acceptScannedCheckIn} onClose={() => setScanning(false)} />
      )}
    </div>
  );
}
