import { useEffect, useState } from 'react';
import { apiFetch } from './auth';
import { readJson } from './seatApi';
import './AdminStudents.css';

const STUDENTS_URL = '/api/admin/students';
const dateFormatter = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul',
  dateStyle: 'medium',
  timeStyle: 'short',
});

export default function AdminStudents() {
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

  return (
    <section aria-labelledby="admin-students-title">
      <div className="admin-dashboard__intro">
        <h1 id="admin-students-title">학생 관리</h1>
      </div>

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
            이용 제한을 변경하지 못했습니다. {actionError}
          </p>
        )}
        {selectedStudent && (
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
                        <td>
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
    </section>
  );
}
