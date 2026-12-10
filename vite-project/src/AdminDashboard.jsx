import { useEffect, useRef, useState } from 'react';
import './AdminDashboard.css';
import AdminStudents from './AdminStudents';
import AdminSeatStatistics from './AdminSeatStatistics';
import AdminUserRoles from './AdminUserRoles';
import AdminExamPolicy from './AdminExamPolicy';
import AdminReservationDialog from './AdminReservationDialog';
import { fetchCurrentSeatStatus, subscribeSeatChanges } from './seatApi';

const REFRESH_INTERVAL_MS = 15_000;

const SEAT_STATES = {
  AVAILABLE: { label: '빈 좌석', className: 'is-available' },
  IN_USE: { label: '사용 중', className: 'is-in-use' },
  RESERVED: { label: '체크인 대기', className: 'is-reserved' },
};

const PAGES = [
  { id: 'overview', label: '좌석 현황', Component: SeatOverview },
  { id: 'students', label: '학생 관리', Component: AdminStudents },
  { id: 'stats', label: '좌석 사용 통계', Component: AdminSeatStatistics },
  { id: 'roles', label: '권한 관리', Component: AdminUserRoles },
  { id: 'exam', label: '시험 기간 정책', Component: AdminExamPolicy },
];

export default function AdminDashboard({ headerActions }) {
  const [page, setPage] = useState(PAGES[0]);
  const ActivePage = page.Component;

  return (
    <div className="admin-dashboard">
      <header className="admin-dashboard__header">
        <div className="library-brand">
          <div className="library-brand-mark" aria-hidden="true">▦</div>
          <div>
            <div className="library-brand-title">도서관 좌석 예약</div>
            <div className="library-brand-caption">LIBRARY SEAT RESERVATION</div>
          </div>
        </div>
        <div className="admin-dashboard__actions">
          <nav className="admin-dashboard__actions" aria-label="관리자 메뉴">
            {PAGES.map(entry => <button key={entry.id} type="button" className="admin-students__button"
              aria-pressed={entry.id === page.id} onClick={() => setPage(entry)}>{entry.label}</button>)}
          </nav>
          {headerActions}
        </div>
      </header>

      <main className="admin-dashboard__main">
        <ActivePage />
      </main>
    </div>
  );
}

function SeatOverview() {
  const [seats, setSeats] = useState(null);
  const [error, setError] = useState('');
  const [selectedSeat, setSelectedSeat] = useState(null);
  const [notice, setNotice] = useState('');
  const refreshSeats = useRef(null);

  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    let refreshing = false;
    let refreshQueued = false;

    async function refresh() {
      if (signal.aborted) return;
      if (refreshing) {
        refreshQueued = true;
        return;
      }

      refreshing = true;
      try {
        const data = await fetchCurrentSeatStatus(signal);
        if (!signal.aborted) {
          setSeats(data.seats);
          setError('');
        }
      } catch (error) {
        if (!signal.aborted) {
          setError(error.message);
        }
      } finally {
        refreshing = false;
        if (refreshQueued && !signal.aborted) {
          refreshQueued = false;
          refresh();
        }
      }
    }

    refreshSeats.current = refresh;
    refresh();
    const unsubscribe = subscribeSeatChanges(refresh, { onReconnect: refresh });
    // 예약 시작·종료는 좌석 변경 이벤트 없이도 상태를 바꾼다.
    const interval = setInterval(refresh, REFRESH_INTERVAL_MS);
    return () => {
      refreshSeats.current = null;
      clearInterval(interval);
      unsubscribe();
      controller.abort();
    };
  }, []);

  const floors = new Map();
  let inUseCount = 0;
  let availableCount = 0;
  for (const seat of seats ?? []) {
    if (!floors.has(seat.floor)) floors.set(seat.floor, []);
    floors.get(seat.floor).push(seat);
    if (seat.display_status === 'IN_USE') inUseCount++;
    if (seat.display_status === 'AVAILABLE') availableCount++;
  }
  const occupancyRate = seats?.length ? ((inUseCount / seats.length) * 100).toFixed(1) : '0.0';

  return (
    <>
    <div className="admin-dashboard__intro">
      <h1>관리자 대시보드</h1>
    </div>

    {notice && <p className="admin-dashboard__notice" role="status">{notice}</p>}
    {!seats && !error && (
      <p className="admin-dashboard__notice" role="status">좌석 현황을 불러오는 중입니다.</p>
    )}
    {error && (
      <p className="admin-dashboard__notice admin-dashboard__notice--error" role="status">
        {seats ? '마지막으로 조회한 좌석 현황입니다. ' : ''}
        좌석 현황을 불러오지 못했습니다. {error}
      </p>
    )}
    {seats && (
      <>
        <dl className="admin-dashboard__metrics" aria-label="전체 좌석 이용 현황">
          <div className="admin-dashboard__metric">
            <dt>도서관 이용 인원</dt>
            <dd>
              <div className="admin-dashboard__value">{inUseCount}<span>명</span></div>
              <p>사용 중인 좌석 기준</p>
            </dd>
          </div>
          <div className="admin-dashboard__metric">
            <dt>잔여 좌석 수</dt>
            <dd>
              <div className="admin-dashboard__value">{availableCount}<span>석</span></div>
              <p>현재 빈 좌석</p>
            </dd>
          </div>
          <div className="admin-dashboard__metric">
            <dt>가동률</dt>
            <dd>
              <div className="admin-dashboard__value">{occupancyRate}<span>%</span></div>
              <p>사용 중 {inUseCount}석 / 전체 {seats.length}석</p>
            </dd>
          </div>
        </dl>

        <section className="admin-dashboard__map" aria-labelledby="admin-seat-map-title">
          <div className="admin-dashboard__map-heading">
            <h2 id="admin-seat-map-title">전체 좌석 현황</h2>
            <ul className="admin-dashboard__legend" aria-label="좌석 상태 범례">
              {Object.values(SEAT_STATES).map(({ label, className }) => (
                <li key={className}>
                  <span className={`admin-dashboard__dot ${className}`} aria-hidden="true" />
                  {label}
                </li>
              ))}
            </ul>
          </div>

          {floors.size === 0 && (
            <p className="admin-dashboard__notice">등록된 활성 좌석이 없습니다.</p>
          )}
          <div className="admin-dashboard__floors">
            {Array.from(floors, ([floor, seats]) => {
              const available = seats.filter((seat) => seat.display_status === 'AVAILABLE').length;

              return (
                <section
                  key={floor}
                  className="admin-dashboard__floor"
                  aria-labelledby={`admin-floor-${floor}`}
                >
                  <div className="admin-dashboard__floor-heading">
                    <h3 id={`admin-floor-${floor}`}>{floor}층</h3>
                    <p>잔여 {available} / {seats.length}석</p>
                  </div>
                  <ul className="admin-dashboard__seat-grid">
                    {seats.map((seat) => {
                      const { label, className } = SEAT_STATES[seat.display_status];
                      const number = String(seat.seat_number).padStart(2, '0');
                      const seatLabel = (
                        <>
                          <strong>
                            <span className="admin-dashboard__sr-only">좌석 </span>
                            {number}
                          </strong>
                          <span>{label}</span>
                        </>
                      );
                      const tileClass = `admin-dashboard__seat ${className}`;
                      const hasReservation = seat.display_status === 'RESERVED' || seat.display_status === 'IN_USE';

                      return (
                        <li key={seat.seat_id}>
                          {hasReservation ? (
                            <button type="button" className={`${tileClass} admin-dashboard__seat--action`}
                                    aria-haspopup="dialog" aria-label={`${floor}층 ${number}번 좌석, ${label}, 예약 상세`}
                                    onClick={() => {
                                      setNotice('');
                                      setSelectedSeat(seat);
                                    }}>
                              {seatLabel}
                            </button>
                          ) : <div className={tileClass}>{seatLabel}</div>}
                        </li>
                      );
                    })}
                  </ul>
                </section>
              );
            })}
          </div>
        </section>
      </>
    )}
    {selectedSeat && (
      <AdminReservationDialog seat={selectedSeat}
                              onClose={() => setSelectedSeat(null)}
                              onCancelled={() => {
                                setNotice('예약을 강제 취소했습니다.');
                                refreshSeats.current?.();
                              }} />
    )}
    </>
  );
}
