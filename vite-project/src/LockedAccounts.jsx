import { useEffect, useRef, useState } from 'react';
import { apiFetch } from './auth';
import { readJson } from './seatApi';

export default function LockedAccounts() {
  const [accounts, setAccounts] = useState(null);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [selected, setSelected] = useState(null);
  const [saving, setSaving] = useState(false);
  const [revision, setRevision] = useState(0);
  const unlockDialogRef = useRef(null);

  useEffect(() => {
    const dialog = unlockDialogRef.current;

    if (selected && !dialog.open) {
      dialog.showModal();
    } else if (!selected && dialog.open) {
      dialog.close();
    }
  }, [selected]);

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

  return (
    <div className="admin-students__panel">
      <div className="admin-students__fields">
        <button type="button" className="admin-students__button" disabled={saving}
          onClick={() => setRevision((r) => r + 1)}>다시 조회</button>
      </div>
      {error && <p className="admin-dashboard__notice--error" role="alert">{error}</p>}
      {notice && <p className="admin-dashboard__notice" role="status">{notice}</p>}
      {!accounts && !error && <p role="status">잠긴 계정을 불러오는 중입니다.</p>}
      {accounts?.length === 0 && <p>잠긴 계정이 없습니다.</p>}
      {accounts?.length > 0 && (
        <ul className="admin-students__accounts">
          {accounts.map((account) => (
            <li key={account.id}>
              <span>{account.login_id} {account.name} ({account.role === 'ROLE_ADMIN' ? '관리자' : '학생'}) · 실패 {account.failed_count}회</span>
              <button type="button" className="admin-students__button" disabled={saving}
                onClick={() => setSelected(account)}>잠금 해제</button>
            </li>
          ))}
        </ul>
      )}
      <dialog
        ref={unlockDialogRef}
        className="admin-students__unlock-dialog"
        role="alertdialog"
        aria-label="로그인 잠금 해제 확인"
        aria-describedby="unlock-dialog-message"
        onCancel={(event) => {
          event.preventDefault();
          if (!saving) setSelected(null);
        }}
      >
        <p id="unlock-dialog-message">
          {selected?.login_id} 계정의 잠금과 로그인 실패 횟수를 초기화할까요?
        </p>

        <div className="admin-students__unlock-actions">
          <button
            type="button"
            className="admin-students__button"
            disabled={saving}
            onClick={() => setSelected(null)}
          >
            취소
          </button>
          <button
            type="button"
            className="admin-students__button"
            disabled={saving}
            onClick={unlock}
          >
            {saving ? '해제 중…' : '해제'}
          </button>
        </div>
      </dialog>
    </div>
  );
}
