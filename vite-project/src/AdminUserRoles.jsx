import { useEffect, useRef, useState } from 'react';
import { apiFetch, getAuth } from './auth';
import { readJson } from './seatApi';

function loadUsers(signal) {
  return apiFetch('/api/admin/users', { signal, cache: 'no-store' }).then(readJson);
}

export default function AdminUserRoles() {
  const [users, setUsers] = useState(null);
  const [notice, setNotice] = useState('');
  const [error, setError] = useState('');
  const [pending, setPending] = useState(false);
  const [loading, setLoading] = useState(true);
  const [attempt, setAttempt] = useState(0);
  const requestPending = useRef(false);
  const actor = getAuth()?.user?.id;

  useEffect(() => {
    const controller = new AbortController();
    setError('');
    setLoading(true);
    loadUsers(controller.signal)
      .then(rows => { if (!controller.signal.aborted) setUsers(rows); })
      .catch(failure => { if (!controller.signal.aborted) setError(failure.message); })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [attempt]);

  async function change(user, grant) {
    if (requestPending.current || loading) return;
    const action = grant ? '부여' : '회수';
    if (!window.confirm(`${user.name} 계정의 관리자 권한을 ${action}할까요? 변경된 계정은 다시 로그인해야 합니다.`)) return;
    requestPending.current = true;
    setPending(true);
    setNotice('');
    setError('');
    try {
      const path = `/api/admin/users/${user.id}/roles`;
      const result = await readJson(await apiFetch(grant ? path : `${path}/admin`, grant
        ? { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ role: 'ROLE_ADMIN' }) }
        : { method: 'DELETE' }));
      setUsers(current => current.map(row => row.id === result.user.id ? result.user : row));
      setNotice(result.changed ? `관리자 권한을 ${action}했습니다.` : '이미 요청한 권한이 적용된 상태입니다.');
      setUsers(await loadUsers());
    } catch (failure) {
      setError(failure.message);
    } finally {
      requestPending.current = false;
      setPending(false);
    }
  }

  return ( 
    <>
    <div className="admin-dashboard__intro">
      <h1>관리자 권한 관리</h1>
    </div>
    <section className="admin-feature">
    <button type="button" className="admin-students__button" disabled={pending || loading}
      onClick={() => setAttempt(value => value + 1)}>사용자 다시 조회</button>
    {notice && <p role="status">{notice}</p>}
    {error && <p role="alert" className="admin-dashboard__notice--error">{error}</p>}
    {!users && !error && <p role="status">사용자를 조회하는 중입니다.</p>}
    {users?.length === 0 && <p>사용자 계정이 없습니다.</p>}
    {users?.length > 0 && <div className="admin-feature__table">
      <table aria-label="사용자 권한">
        <thead><tr><th scope="col">로그인 ID</th><th scope="col">이름</th><th scope="col">역할</th>
          <th scope="col">계정 상태</th><th scope="col">권한 변경</th></tr></thead>
        <tbody>{users.map(user => {
          const isAdmin = user.role === 'ROLE_ADMIN';
          const changeDisabled = loading || pending || (isAdmin ? user.id === actor : user.status !== 'ACTIVE' || user.login_locked);
          return <tr key={user.id}>
            <th scope="row">{user.studentid}</th><td>{user.name}</td><td>{isAdmin ? '관리자' : '학생'}</td>
            <td>{user.login_locked ? '로그인 잠김' : user.status === 'ACTIVE' ? '활성' : '비활성'}</td>
            <td><button type="button" className="admin-students__button" disabled={changeDisabled}
              onClick={() => change(user, !isAdmin)}>{isAdmin ? '관리자 회수' : '관리자 부여'}</button></td>
          </tr>;
        })}</tbody>
      </table>
    </div>}
  </section>
  </>
  );
}
