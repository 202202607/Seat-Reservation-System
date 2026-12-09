-- Oracle XE 21c. V1 적용 후 앱을 중지하고 실행한다. 재실행 가능.
-- 기존 temp의 QR/관리자 SQL이 참조하지만 누락된 열도 함께 준비한다.
DECLARE
    PROCEDURE add_column_if_missing(table_name_in VARCHAR2, column_name_in VARCHAR2, ddl_in VARCHAR2) IS
        found_count NUMBER;
    BEGIN
        SELECT COUNT(*) INTO found_count FROM user_tab_columns
        WHERE table_name = table_name_in AND column_name = column_name_in;
        IF found_count = 0 THEN EXECUTE IMMEDIATE ddl_in; END IF;
    END;
BEGIN
    add_column_if_missing('APP_MEMBERS', 'LOGIN_FAILED_COUNT',
        'ALTER TABLE APP_MEMBERS ADD login_failed_count NUMBER(10) DEFAULT 0 NOT NULL');
    add_column_if_missing('APP_MEMBERS', 'LOGIN_LOCKED',
        'ALTER TABLE APP_MEMBERS ADD login_locked NUMBER(1) DEFAULT 0 NOT NULL');
    add_column_if_missing('APP_MEMBERS', 'NOSHOW_COUNT',
        'ALTER TABLE APP_MEMBERS ADD noshow_count NUMBER(10) DEFAULT 0 NOT NULL');
    add_column_if_missing('APP_MEMBERS', 'RESTRICTED_UNTIL',
        'ALTER TABLE APP_MEMBERS ADD restricted_until TIMESTAMP');
    add_column_if_missing('RESERVATIONS', 'CANCEL_REASON',
        'ALTER TABLE reservations ADD cancel_reason VARCHAR2(64)');
    add_column_if_missing('RESERVATIONS', 'CHECK_IN_TOKEN_HASH',
        'ALTER TABLE reservations ADD check_in_token_hash VARCHAR2(64)');
    add_column_if_missing('RESERVATIONS', 'CHECK_IN_TOKEN_EXPIRES_AT',
        'ALTER TABLE reservations ADD check_in_token_expires_at TIMESTAMP');
END;
/
UPDATE APP_MEMBERS SET login_failed_count = 0 WHERE login_failed_count IS NULL;
UPDATE APP_MEMBERS SET login_locked = 0 WHERE login_locked IS NULL;
UPDATE APP_MEMBERS SET noshow_count = 0 WHERE noshow_count IS NULL;
COMMIT;
