import { useEffect, useRef, useState } from 'react';
import { apiFetch } from './auth';
import { readJson } from './seatApi';

const REASONS = [
  ['FACILITY_EMERGENCY_CHECK', '시설 긴급 점검'],
  ['RULE_VIOLATION', '이용 규정 위반'],
  ['SYSTEM_ERROR_CORRECTION', '시스템 오류 보정'],
  ['OTHER', '기타'],
];

const dateTime = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul',
  dateStyle: 'medium',
  timeStyle: 'short',
});

export default function AdminReservationDialog({ seat, onClose, onCancelled }) {
  const dialog = useRef(null);
  const [reservation, setReservation] = useState(null);
  const [reason, setReason] = useState('');
  const [applyPenalty, setApplyPenalty] = useState(false);
  const [loadError, setLoadError] = useState('');
  const [submitError, setSubmitError] = useState('');
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    const modal = dialog.current;
    if (!modal.open) modal.showModal();

    const controller = new AbortController();
    const { signal } = controller;
    apiFetch(`/api/admin/seats/${seat.seat_id}/current-reservation`, { signal, cache: 'no-store' })
      .then(readJson)
      .then((data) => {
        if (!signal.aborted) setReservation(data);
      })
      .catch((error) => {
        if (!signal.aborted) setLoadError(error.message);
      });

    return () => controller.abort();
  }, [seat.seat_id]);

  async function forceCancel(event) {
    event.preventDefault();
    if (saving || !reason || !reservation) return;
    setSaving(true);
    setSubmitError('');

    try {
      const response = await apiFetch(`/api/admin/reservations/${reservation.reservation_id}/force-cancel`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ reason, apply_no_show_penalty: applyPenalty }),
      });
      if (!response.ok) await readJson(response);

      dialog.current?.close();
      onCancelled();
    } catch (error) {
      setSubmitError(error.message);
    } finally {
      setSaving(false);
    }
  }

  return (
    <dialog ref={dialog} className="admin-reservation-dialog" aria-labelledby="admin-reservation-title"
            onClose={onClose} onCancel={(event) => { if (saving) event.preventDefault(); }}>
      <div className="admin-reservation-dialog__heading">
        <h2 id="admin-reservation-title">{seat.floor}층 {seat.seat_number}번 좌석 예약</h2>
        <button type="button" className="admin-students__button" disabled={saving}
                onClick={() => dialog.current.close()}>닫기</button>
      </div>

      {!reservation && !loadError && <p role="status">예약 정보를 불러오는 중입니다.</p>}
      {loadError && <p className="admin-dashboard__notice admin-dashboard__notice--error" role="alert">{loadError}</p>}

      {reservation && (
        <>
          <dl className="admin-reservation-dialog__details">
            <dt>예약자</dt><dd>{reservation.name}</dd>
            <dt>학번</dt><dd>{reservation.studentid}</dd>
            <dt>시작</dt><dd>{dateTime.format(new Date(reservation.start_at))}</dd>
            <dt>종료</dt><dd>{dateTime.format(new Date(reservation.end_at))}</dd>
          </dl>

          <form className="admin-reservation-dialog__form" onSubmit={forceCancel}>
            <label className="admin-reservation-dialog__reason">
              취소 사유
              <select value={reason} required disabled={saving} onChange={(event) => setReason(event.target.value)}>
                <option value="">사유를 선택해 주세요</option>
                {REASONS.map(([value, label]) => <option key={value} value={value}>{label}</option>)}
              </select>
            </label>

            <label className="admin-reservation-dialog__penalty">
              <input type="checkbox" checked={applyPenalty} disabled={saving}
                     onChange={(event) => setApplyPenalty(event.target.checked)} />
              노쇼 패널티 부여
            </label>

            {submitError && (
              <p className="admin-dashboard__notice admin-dashboard__notice--error" role="alert">{submitError}</p>
            )}
            <button type="submit" className="admin-reservation-dialog__confirm" disabled={!reason || saving}>
              {saving ? '취소 처리 중…' : '예약 강제 취소'}
            </button>
          </form>
        </>
      )}
    </dialog>
  );
}
