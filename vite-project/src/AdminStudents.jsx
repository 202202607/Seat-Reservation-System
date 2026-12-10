import { useEffect, useId, useState } from 'react';
import { apiFetch } from './auth';
import { readJson } from './seatApi';
import './AdminStudents.css';
import LockedAccounts from './LockedAccounts';

const STUDENTS_URL = '/api/admin/students';
const MANAGEMENT_TABS = [
  { id: 'students', label: '학생 관리', Panel: StudentList },
  { id: 'locked-accounts', label: '로그인 잠금 관리', Panel: LockedAccounts },
];
const dateFormatter = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul',
  dateStyle: 'medium',
  timeStyle: 'short',
});

export default function AdminStudents() {
  const [activeTab, setActiveTab] = useState(MANAGEMENT_TABS[0].id);
  const tabsId = useId();

  function handleTabKeyDown(event, index) {
    const lastIndex = MANAGEMENT_TABS.length - 1;
    let nextIndex;

    switch (event.key) {
      case 'ArrowLeft': nextIndex = (index + lastIndex) % MANAGEMENT_TABS.length; break;
      case 'ArrowRight': nextIndex = (index + 1) % MANAGEMENT_TABS.length; break;
      case 'Home': nextIndex = 0; break;
      case 'End': nextIndex = lastIndex; break;
      default: return;
    }

    event.preventDefault();
    setActiveTab(MANAGEMENT_TABS[nextIndex].id);
    event.currentTarget.parentElement.children[nextIndex].focus();
  }

  return (
    <section className="admin-students" aria-label="학생 및 계정 관리">
      <div className="admin-students__tabs" role="tablist" aria-label="관리 화면">
        {MANAGEMENT_TABS.map(({ id, label }, index) => (
          <button key={id} type="button" role="tab" className="admin-students__tab"
                  id={`${tabsId}-${id}-tab`} aria-controls={`${tabsId}-${id}-panel`}
                  aria-selected={activeTab === id} tabIndex={activeTab === id ? 0 : -1}
                  onClick={() => setActiveTab(id)} onKeyDown={(event) => handleTabKeyDown(event, index)}>
            {label}
          </button>
        ))}
      </div>
      {MANAGEMENT_TABS.map(({ id, Panel }) => (
        <div key={id} role="tabpanel" id={`${tabsId}-${id}-panel`}
             aria-labelledby={`${tabsId}-${id}-tab`} hidden={activeTab !== id}>
          {activeTab === id && <Panel />}
        </div>
      ))}
    </section>
  );
}

function StudentList() {
  const [students, setStudents] = useState(null);
  const [studentNumber, setStudentNumber] = useState('');
  const [seatNumber, setSeatNumber] = useState('');
  const [selectedStudent, setSelectedStudent] = useState(null);
  const [restrictedUntil, setRestrictedUntil] = useState('');
  const [saving, setSaving] = useState(false);
  const [loadError, setLoadError] = useState('');
  const [actionError, setActionError] = useState('');
  const [notice, setNotice] = useState('');
  const [refreshKey, setRefreshKey] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    let timer;

    async function loadStudents() {
      try {
        const result = await apiFetch(STUDENTS_URL, { signal, cache: 'no-store' }).then(readJson);
        if (!signal.aborted) {
          setStudents(result);
          setLoadError('');
        }
      } catch (error) {
        if (!signal.aborted) setLoadError(error.message);
      } finally {
        if (!signal.aborted) timer = setTimeout(loadStudents, 15_000);
      }
    }

    loadStudents();
    return () => {
      controller.abort();
      clearTimeout(timer);
    };
  }, [refreshKey]);

  const studentQuery = studentNumber.trim();
  const seatQuery = seatNumber.trim();
  const visibleStudents = students?.filter((student) =>
    (!studentQuery || student.studentid?.includes(studentQuery)) &&
    (!seatQuery || (/^\d+$/.test(seatQuery) && student.seat_number === Number(seatQuery)))
  ) ?? [];

  function openRestrictionForm(student) {
    setSelectedStudent(student);
    setRestrictedUntil('');
    setActionError('');
    setNotice('');
  }

  async function changeRestriction(student, release) {
    setSaving(true);
    setActionError('');
    setNotice('');

    try {
      const url = `${STUDENTS_URL}/${student.student_id}/restriction`;
      const response = await apiFetch(url, release ? { method: 'DELETE' } : {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ restricted_until: `${restrictedUntil}+09:00` }),
      });
      if (!response.ok) await readJson(response);

      setSelectedStudent(null);
      setRefreshKey((key) => key + 1);
      setNotice(`${student.studentid} 학생의 이용 제한을 ${release ? '해제했습니다.' : '설정했습니다.'}`);
    } catch (error) {
      setActionError(error.message);
    } finally {
      setSaving(false);
    }
  }

  async function resetNoShows(student) {
    setSaving(true); setActionError(''); setNotice('');
    try {
      const response = await apiFetch(`${STUDENTS_URL}/${student.student_id}/no-shows`, { method: 'DELETE' });
      if (!response.ok) await readJson(response);
      setRefreshKey((key) => key + 1);
      setNotice(`${student.studentid} 학생의 노쇼 횟수를 0으로 초기화했습니다. 이용 제한은 별도로 해제해 주세요.`);
    } catch (error) { setActionError(error.message); }
    finally { setSaving(false); }
  }

  return (
    <div className="admin-students__panel">
      <div className="admin-students__fields">
        <label>
          학번 검색
          <input type="search" inputMode="numeric" value={studentNumber}
                 onChange={(event) => setStudentNumber(event.target.value)} />
        </label>
        <label>
          현재 사용 중인 좌석 번호
          <input type="search" inputMode="numeric" value={seatNumber}
                 onChange={(event) => setSeatNumber(event.target.value)} />
        </label>
      </div>

      {notice && <p className="admin-dashboard__notice" role="status">{notice}</p>}
      {loadError && (
        <p className="admin-dashboard__notice admin-dashboard__notice--error" role="status">
          학생 목록을 불러오지 못했습니다. {students && '마지막 조회 결과를 표시합니다. '}{loadError}{' '}
          <button type="button" className="admin-students__button"
                  onClick={() => setRefreshKey((key) => key + 1)}>다시 조회</button>
        </p>
      )}
      {actionError && (
        <p className="admin-dashboard__notice admin-dashboard__notice--error" role="alert">
          작업을 완료하지 못했습니다. {actionError}
        </p>
      )}
      {selectedStudent && !selectedStudent.resetNoShows && (
        <form className="admin-students__fields admin-students__restriction"
              onSubmit={(event) => {
                event.preventDefault();
                if (!saving) changeRestriction(selectedStudent, false);
              }}>
          <label>
            {selectedStudent.studentid} 학생의 제한 종료 시각 (한국 시간)
            <input type="datetime-local" required value={restrictedUntil} disabled={saving}
                   onChange={(event) => setRestrictedUntil(event.target.value)} />
          </label>
          <button type="submit" className="admin-students__button" disabled={saving}>
            {saving ? '저장 중…' : '제한 저장'}
          </button>
          <button type="button" className="admin-students__button" disabled={saving}
                  onClick={() => setSelectedStudent(null)}>취소</button>
        </form>
      )}

      {selectedStudent?.resetNoShows && (
        <div role="alertdialog" aria-label="노쇼 횟수 초기화 확인" className="admin-students__restriction">
          <p>{selectedStudent.studentid} 학생의 노쇼 횟수를 0으로 초기화할까요? 예약 기록과 이용 제한은 유지됩니다.</p>
          <button type="button" className="admin-students__button" disabled={saving} onClick={() => {
            const student = selectedStudent; setSelectedStudent(null); resetNoShows(student);
          }}>초기화</button>
          <button type="button" className="admin-students__button" disabled={saving} onClick={() => setSelectedStudent(null)}>취소</button>
        </div>
      )}
      {!students && !loadError && <p role="status">학생 목록을 불러오는 중입니다.</p>}
      {students && (
        <>
          <p className="admin-students__count">전체 {students.length}명 · 표시 {visibleStudents.length}명</p>
          {visibleStudents.length === 0 ? <p>표시할 학생이 없습니다.</p> : (
            <div className="admin-students__table-wrap" tabIndex={0} role="region" aria-label="학생 목록">
              <table className="admin-students__table" aria-label="학생 목록">
                <thead>
                  <tr>
                    <th scope="col">학번</th>
                    <th scope="col">이름</th>
                    <th scope="col">사용 중인 좌석</th>
                    <th scope="col">이용 제한</th>
                    <th scope="col">노쇼 횟수</th>
                    <th scope="col">관리</th>
                  </tr>
                </thead>
                <tbody>
                  {visibleStudents.map((student) => (
                    <tr key={student.student_id}>
                      <th scope="row">{student.studentid}</th>
                      <td>{student.name}</td>
                      <td>{student.seat_number == null ? '미이용' : `${student.floor}층 ${student.seat_number}번`}</td>
                      <td>{student.restricted
                        ? `${dateFormatter.format(new Date(student.restricted_until))}까지`
                        : '이용 가능'}</td>
                      <td>{student.noshow_count ?? 0}회</td>
                      <td>
                        <button type="button" className="admin-students__button" disabled={saving || !student.noshow_count}
                                onClick={() => setSelectedStudent({ ...student, resetNoShows: true })}>노쇼 초기화</button>
                        {student.restricted ? (
                          <button type="button" className="admin-students__button" disabled={saving}
                                  aria-label={`${student.studentid} 학생 제한 해제`}
                                  onClick={() => changeRestriction(student, true)}>해제</button>
                        ) : (
                          <button type="button" className="admin-students__button" disabled={saving}
                                  aria-label={`${student.studentid} 학생 이용 제한 설정`}
                                  onClick={() => openRestrictionForm(student)}>제한 설정</button>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </>
      )}
    </div>
  );
}
