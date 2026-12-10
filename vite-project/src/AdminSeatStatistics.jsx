import { useState } from 'react';
import { apiFetch } from './auth';
import { seoulDate } from './libraryDate';
import { readJson } from './seatApi';

const minutes = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 1 });
const rate = value => value == null ? '—' : `${minutes.format(value)}%`;

function MeasureCells({ measure }) {
  return <>
    <td>{minutes.format(measure.capacity_seat_minutes)}</td>
    <td>{minutes.format(measure.reserved_seat_minutes)}</td>
    <td>{rate(measure.reservation_rate_percent)}</td>
    <td>{minutes.format(measure.checked_in_seat_minutes)}</td>
    <td>{rate(measure.check_in_based_rate_percent)}</td>
  </>;
}

function MeasureTable({ label, children }) {
  return <div className="admin-feature__table">
    <table aria-label={label}>
      <thead><tr>
        <th scope="col">구간</th><th scope="col">총 용량 (좌석·분)</th>
        <th scope="col">예약 (좌석·분)</th><th scope="col">예약률</th>
        <th scope="col">체크인 예약 예정시간 (좌석·분)</th><th scope="col">체크인 예약 예정시간 비율</th>
      </tr></thead>
      <tbody>{children}</tbody>
    </table>
  </div>;
}

export default function AdminSeatStatistics() {
  const [from, setFrom] = useState(seoulDate);
  const [to, setTo] = useState(seoulDate);
  const [report, setReport] = useState(null);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState('');

  async function search(event) {
    event.preventDefault();
    if (pending) return;
    setPending(true);
    setReport(null);
    setError('');
    try {
      const params = new URLSearchParams({ from, to });
      setReport(await readJson(await apiFetch(`/api/admin/statistics/seats?${params}`)));
    } catch (failure) {
      setError(failure.message);
    } finally {
      setPending(false);
    }
  }

  return (
    <>
    <div className="admin-dashboard__intro">
      <h1>좌석 사용 통계</h1>
    </div>
    <section className="admin-feature">
    <form className="admin-feature__fields" onSubmit={search}>
      <label>조회 시작일<input type="date" value={from} onChange={e => setFrom(e.target.value)} required /></label>
      <label>조회 종료일<input type="date" min={from} value={to} onChange={e => setTo(e.target.value)} required /></label>
      <button className="admin-students__button" disabled={pending}>{pending ? '조회 중…' : '조회'}</button>
    </form>
    <p>서울 기준으로 종료일을 포함해 최대 31일을 조회합니다.</p>
    <p>두 비율의 분모는 현재 활성 좌석 수 × 해당 구간 운영 시간입니다. 예약률은 현재 예약·체크인 상태인 예약의 예정시간을 집계합니다. 체크인 예약 예정시간 비율은 체크인된 예약의 예정 시작부터 예정 종료와 조회 시각 중 이른 시각까지를 집계합니다.</p>
    <p>실제 이용시간은 측정하지 않습니다. 실제 체크인 시각 이력이 없어 예정 시작부터 실제 체크인까지의 대기 시간도 포함됩니다. 과거 착석률과 당시 활성 좌석 수는 복원할 수 없습니다. 취소·자동 취소 및 현재 비활성 좌석은 제외됩니다.</p>
    {error && <p role="alert" className="admin-dashboard__notice--error">{error}</p>}
    {report && <>
      <p>{report.from} ~ {report.to} · 현재 활성 {report.active_seats}석 · 운영시간 {report.open_time} ~ {report.close_time}
        {' · 조회 시각 '}{report.as_of.slice(0, 16).replace('T', ' ')} (서울)</p>
      {!report.active_seats
        ? <p role="status">활성 좌석이 없어 비율을 계산할 수 없습니다.</p>
        : !report.days.some(day => day.measure.reserved_seat_minutes > 0) &&
          <p role="status">조회 기간에 집계할 예약이 없습니다.</p>}
      <MeasureTable label="날짜별 좌석 통계">
        {report.days.map(day => <tr key={day.date}><th scope="row">{day.date}</th><MeasureCells measure={day.measure} /></tr>)}
      </MeasureTable>
      {report.days.map(day => <details key={day.date}>
        <summary>{day.date} 시간대별 통계</summary>
        <MeasureTable label={`${day.date} 시간대별 좌석 통계`}>
          {day.hours.map(hour => <tr key={hour.start_time}>
            <th scope="row">{hour.start_time} ~ {hour.end_time}</th><MeasureCells measure={hour.measure} />
          </tr>)}
        </MeasureTable>
      </details>)}
    </>}
  </section></>);
}
