import { useEffect, useState } from 'react';
import { apiFetch } from './auth';
import { readJson } from './seatApi';

const path = '/api/admin/policies/exam-period';

export default function AdminExamPolicy() {
  const [policy, setPolicy] = useState(null);
  const [notice, setNotice] = useState('');
  const [error, setError] = useState('');
  const [pending, setPending] = useState(false);
  const [loading, setLoading] = useState(true);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    setNotice('');
    setError('');
    setLoading(true);
    apiFetch(path, { signal: controller.signal, cache: 'no-store' }).then(readJson)
      .then(data => { if (!controller.signal.aborted) setPolicy(data); })
      .catch(failure => { if (!controller.signal.aborted) setError(failure.message); })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [attempt]);

  function setField(name, value) {
    setPolicy(current => ({ ...current, [name]: value }));
  }

  async function save(event) {
    event.preventDefault();
    if (pending || loading) return;
    setPending(true);
    setError('');
    setNotice('');
    try {
      const saved = await readJson(await apiFetch(path, {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          ...policy,
          start_date: policy.start_date || null,
          end_date: policy.end_date || null,
          max_advance_days: Number(policy.max_advance_days),
          max_reservation_hours: Number(policy.max_reservation_hours),
        }),
      }));
      setPolicy(saved);
      setNotice('시험 기간 예약 정책을 저장했습니다.');
    } catch (failure) {
      setError(failure.message);
    } finally {
      setPending(false);
    }
  }

  return (
  <>
    <div className="admin-dashboard__intro">
      <h1>시험 기간 예약 정책</h1>
    </div>

    <section className="admin-feature exam-policy">
      {error && (
        <p className="admin-dashboard__notice admin-dashboard__notice--error" role="alert">
          {error}
        </p>
      )}
      {notice && (
        <p className="admin-dashboard__notice" role="status">{notice}</p>
      )}
      {!policy && !error && <p role="status">정책을 조회하는 중입니다.</p>}

      <form onSubmit={save}>
        {policy && (
          <fieldset
            className="admin-feature__fields admin-feature__fieldset exam-policy__fields"
            disabled={pending || loading}
          >
            <label className="admin-feature__checkbox exam-policy__toggle">
              <input
                type="checkbox"
                checked={policy.enabled}
                onChange={e => setField('enabled', e.target.checked)}
              />
              시험 기간 정책 적용
            </label>

            <label>
              시작일
              <input
                type="date"
                required={policy.enabled || !!policy.end_date}
                value={policy.start_date ?? ''}
                onChange={e => setField('start_date', e.target.value)}
              />
            </label>

            <label>
              종료일
              <input
                type="date"
                min={policy.start_date ?? undefined}
                required={policy.enabled || !!policy.start_date}
                value={policy.end_date ?? ''}
                onChange={e => setField('end_date', e.target.value)}
              />
            </label>

            <label>
              예약 가능 일수 (오늘 +)
              <input
                type="number"
                min="0"
                step="1"
                required
                value={policy.max_advance_days}
                onChange={e => setField('max_advance_days', e.target.value)}
              />
            </label>

            <label>
              최대 이용시간 (시간)
              <input
                type="number"
                min="1"
                step="1"
                required
                value={policy.max_reservation_hours}
                onChange={e => setField('max_reservation_hours', e.target.value)}
              />
            </label>
          </fieldset>
        )}

        <div className="exam-policy__actions">
          <button
            type="button"
            className="admin-students__button"
            disabled={pending || loading}
            onClick={() => setAttempt(value => value + 1)}
          >
            저장된 정책 다시 조회
          </button>

          {policy && (
            <button
              type="submit"
              className="admin-students__button exam-policy__save"
              disabled={pending || loading}
            >
              {pending ? '저장 중…' : '정책 저장'}
            </button>
          )}
        </div>
      </form>

      <p className="exam-policy__help">
        시험 기간에는 시작일과 종료일이 모두 포함됩니다.
        예약 가능 일수는 서울 기준으로 0일이면 당일만, 1일이면 당일과 다음 날까지입니다.
      </p>
    </section>
  </>
);
}
