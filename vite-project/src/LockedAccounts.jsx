import { useEffect, useState } from 'react';
import { apiFetch } from './auth';
import { readJson } from './seatApi';

export default function LockedAccounts() {
  const [accounts, setAccounts] = useState([]);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [selected, setSelected] = useState(null);
  const [saving, setSaving] = useState(false);
  const [revision, setRevision] = useState(0);
  useEffect(() => {
    const controller = new AbortController();
    let timer;
    async function load() {
      try {
        const data = await apiFetch('/api/admin/accounts/locked', { signal: controller.signal, cache: 'no-store' }).then(readJson);
        if (!controller.signal.aborted) { setAccounts(data); setError(''); }
      } catch (e) { if (!controller.signal.aborted) setError(e.message); }
      finally { if (!controller.signal.aborted) timer = setTimeout(load, 15000); }
    }
    load();
    return () => { controller.abort(); clearTimeout(timer); };
  }, [revision]);
  async function unlock() {
    setSaving(true); setError(''); setNotice('');
    try {
      const response = await apiFetch(`/api/admin/accounts/${selected.id}/unlock`, { method: 'PATCH' });
      if (!response.ok) await readJson(response);
      setNotice(`${selected.login_id} 계정 잠금을 해제했습니다.`);
      setSelected(null); setRevision((r) => r + 1);
    } catch (e) { setError(e.message); }
    finally { setSaving(false); }
  }
  return <section className="admin-students__panel" aria-label="로그인 잠금 관리">
    <h2>로그인 잠금 관리</h2>
    <p>학생·관리자 계정의 로그인 잠금은 관리자가 해제합니다.</p>
    {error && <p role="alert">{error}</p>}
    {notice && <p role="status">{notice}</p>}
    <button type="button" disabled={saving} onClick={() => setRevision((r) => r + 1)}>다시 조회</button>
    {accounts.length === 0 ? <p>잠긴 계정이 없습니다.</p> : <ul>{accounts.map((a) => <li key={a.id}>
      {a.login_id} {a.name} ({a.role === 'ROLE_ADMIN' ? '관리자' : '학생'}) · 실패 {a.failed_count}회{' '}
      <button type="button" disabled={saving} onClick={() => setSelected(a)}>잠금 해제</button>
    </li>)}</ul>}
    {selected && <div role="alertdialog" aria-label="로그인 잠금 해제 확인">
      <p>{selected.login_id} 계정의 잠금과 로그인 실패 횟수를 초기화할까요?</p>
      <button type="button" disabled={saving} onClick={unlock}>해제</button>
      <button type="button" disabled={saving} onClick={() => setSelected(null)}>취소</button>
    </div>}
  </section>;
}
