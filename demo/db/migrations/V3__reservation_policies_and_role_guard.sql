-- Oracle XE 21c. Check the migration history and run only if V3 is pending.
-- Run in a dedicated session after V1 and V2. A rerun validates existing tables
-- and inserts missing seed rows without updating existing rows.
DECLARE
    policy_table CONSTANT VARCHAR2(30) := 'RESERVATION_POLICIES';
    guard_table CONSTANT VARCHAR2(30) := 'ADMIN_ROLE_CHANGE_GUARD';
    code_rule CONSTANT VARCHAR2(100) := q'[policy_code IN ('NORMAL', 'EXAM')]';
    enabled_rule CONSTANT VARCHAR2(100) := 'enabled IN (0, 1)';
    advance_rule CONSTANT VARCHAR2(100) := 'max_advance_days BETWEEN 0 AND 365';
    hours_rule CONSTANT VARCHAR2(100) := 'max_reservation_hours BETWEEN 1 AND 23';
    dates_rule CONSTANT VARCHAR2(1000) := q'[
        (start_date IS NULL AND end_date IS NULL AND (enabled = 0 OR policy_code = 'NORMAL'))
        OR (policy_code = 'EXAM' AND start_date IS NOT NULL AND end_date IS NOT NULL
            AND start_date = TRUNC(start_date) AND end_date = TRUNC(end_date) AND start_date <= end_date)
    ]';
    guard_rule CONSTANT VARCHAR2(100) := 'id = 1';
    n NUMBER;
    has_policies BOOLEAN;
    has_guard BOOLEAN;

    PROCEDURE incompatible(table_name_in VARCHAR2, detail VARCHAR2) IS
    BEGIN
        RAISE_APPLICATION_ERROR(-20005, 'V3 incompatible ' || table_name_in || ': ' || detail);
    END;

    FUNCTION table_exists(table_name_in VARCHAR2) RETURN BOOLEAN IS
        matches NUMBER;
    BEGIN
        SELECT COUNT(*) INTO matches FROM user_objects
        WHERE object_name = table_name_in
          AND object_type IN ('VIEW', 'MATERIALIZED VIEW', 'SYNONYM', 'SEQUENCE', 'PROCEDURE', 'FUNCTION', 'PACKAGE', 'TYPE');
        IF matches > 0 THEN
            incompatible(table_name_in, 'name is already used by a non-table object');
        END IF;
        FOR t IN (
            SELECT temporary, read_only, external FROM user_tables WHERE table_name = table_name_in
        ) LOOP
            IF t.temporary <> 'N' OR t.read_only = 'YES' OR t.external = 'YES' THEN
                incompatible(table_name_in, 'expected a permanent writable table');
            END IF;
            RETURN TRUE;
        END LOOP;
        RETURN FALSE;
    END;

    PROCEDURE require_column(table_name_in VARCHAR2, column_name_in VARCHAR2, type_in VARCHAR2,
                             nullable_in VARCHAR2, min_size NUMBER DEFAULT 0) IS
        matches NUMBER;
    BEGIN
        SELECT COUNT(*) INTO matches FROM user_tab_cols
        WHERE table_name = table_name_in AND column_name = column_name_in
          AND data_type = type_in AND nullable = nullable_in
          AND hidden_column = 'NO' AND virtual_column = 'NO'
          AND identity_column = 'NO' AND default_on_null = 'NO'
          AND (type_in <> 'VARCHAR2' OR char_length >= min_size)
          AND (type_in <> 'NUMBER' OR (data_scale = 0 AND data_precision >= min_size));
        IF matches <> 1 THEN
            incompatible(table_name_in, column_name_in || ' has a missing or incompatible column definition (expected '
                || type_in || CASE WHEN min_size > 0 THEN '(' || min_size || ' or wider)' END
                || CASE WHEN nullable_in = 'N' THEN ' NOT NULL' ELSE ' nullable' END || ')');
        END IF;
    END;

    -- Ignore formatting and ordinary identifier quotes, but keep literal values exact.
    FUNCTION normalized(expression_in VARCHAR2) RETURN VARCHAR2 IS
        result_text VARCHAR2(4000);
        part VARCHAR2(4);
        in_literal BOOLEAN := FALSE;
    BEGIN
        IF expression_in IS NULL THEN RETURN NULL; END IF;
        FOR i IN 1 .. LENGTH(expression_in) LOOP
            part := SUBSTR(expression_in, i, 1);
            IF part = '''' THEN
                result_text := result_text || part;
                in_literal := NOT in_literal;
            ELSIF in_literal THEN
                result_text := result_text || part;
            ELSIF INSTR(' "' || CHR(9) || CHR(10) || CHR(12) || CHR(13), part) = 0 THEN
                result_text := result_text || UPPER(part);
            END IF;
        END LOOP;
        RETURN result_text;
    END;

    PROCEDURE require_constraints(table_name_in VARCHAR2, key_column VARCHAR2,
                                  domain_checks SYS.ODCIVARCHAR2LIST, not_null_checks SYS.ODCIVARCHAR2LIST) IS
        TYPE found_checks IS TABLE OF BOOLEAN INDEX BY PLS_INTEGER;
        found found_checks;
        key_index user_constraints.index_name%TYPE;
        expression_text VARCHAR2(4000);
        recognized BOOLEAN;
    BEGIN
        SELECT c.index_name INTO key_index
        FROM user_constraints c
        WHERE c.table_name = table_name_in AND c.constraint_type = 'P'
          AND c.status = 'ENABLED' AND c.validated = 'VALIDATED' AND c.deferrable = 'NOT DEFERRABLE'
          AND (SELECT COUNT(*) FROM user_cons_columns col
               WHERE col.table_name = c.table_name AND col.constraint_name = c.constraint_name) = 1
          AND EXISTS (SELECT 1 FROM user_cons_columns col WHERE col.table_name = c.table_name
                      AND col.constraint_name = c.constraint_name AND col.column_name = key_column);
        FOR c IN (
            SELECT constraint_name, constraint_type, validated, search_condition_vc
            FROM user_constraints
            WHERE table_name = table_name_in AND status = 'ENABLED' AND constraint_type IN ('C', 'U', 'R')
        ) LOOP
            recognized := FALSE;
            IF c.constraint_type = 'C' AND c.validated = 'VALIDATED' THEN
                expression_text := normalized(c.search_condition_vc);
                FOR i IN 1 .. domain_checks.COUNT LOOP
                    IF expression_text = normalized(domain_checks(i)) THEN
                        found(i) := TRUE;
                        recognized := TRUE;
                    END IF;
                END LOOP;
                FOR i IN 1 .. not_null_checks.COUNT LOOP
                    IF expression_text = normalized(not_null_checks(i)) THEN recognized := TRUE; END IF;
                END LOOP;
            END IF;
            IF NOT recognized THEN
                incompatible(table_name_in, 'unexpected or unvalidated constraint ' || c.constraint_name);
            END IF;
        END LOOP;
        FOR i IN 1 .. domain_checks.COUNT LOOP
            IF NOT found.EXISTS(i) THEN
                incompatible(table_name_in, 'required validated CHECK missing: ' || domain_checks(i));
            END IF;
        END LOOP;
        FOR idx IN (
            SELECT index_name FROM user_indexes
            WHERE table_name = table_name_in AND uniqueness = 'UNIQUE' AND index_name <> key_index
        ) LOOP
            incompatible(table_name_in, 'unexpected unique index ' || idx.index_name);
        END LOOP;
        FOR t IN (
            SELECT trigger_name FROM user_triggers WHERE table_name = table_name_in AND status = 'ENABLED'
        ) LOOP
            incompatible(table_name_in, 'unexpected enabled trigger ' || t.trigger_name);
        END LOOP;
    EXCEPTION
        WHEN NO_DATA_FOUND THEN
            incompatible(table_name_in, 'expected an enabled, validated primary key on ' || key_column);
    END;

    PROCEDURE require_column_count(table_name_in VARCHAR2, expected NUMBER) IS
        matches NUMBER;
    BEGIN
        SELECT COUNT(*) INTO matches FROM user_tab_cols
        WHERE table_name = table_name_in AND user_generated = 'YES';
        IF matches <> expected THEN
            incompatible(table_name_in, 'expected exactly ' || expected || ' declared columns');
        END IF;
    END;
BEGIN
    SELECT COUNT(*) INTO n FROM user_tab_columns
    WHERE table_name = 'RESERVATIONS' AND column_name = 'CANCEL_REASON'
      AND data_type IN ('VARCHAR2', 'NVARCHAR2') AND char_length >= 25;
    IF n <> 1 THEN
        RAISE_APPLICATION_ERROR(-20004, 'V2 CANCEL_REASON must be VARCHAR2/NVARCHAR2 of at least 25 characters');
    END IF;

    -- Preflight both tables before the first DDL, since Oracle DDL commits implicitly.
    has_policies := table_exists(policy_table);
    has_guard := table_exists(guard_table);
    IF has_policies THEN
        require_column(policy_table, 'POLICY_CODE', 'VARCHAR2', 'N', 8);
        require_column(policy_table, 'ENABLED', 'NUMBER', 'N', 1);
        require_column(policy_table, 'START_DATE', 'DATE', 'Y');
        require_column(policy_table, 'END_DATE', 'DATE', 'Y');
        require_column(policy_table, 'MAX_ADVANCE_DAYS', 'NUMBER', 'N', 3);
        require_column(policy_table, 'MAX_RESERVATION_HOURS', 'NUMBER', 'N', 2);
        require_column_count(policy_table, 6);
        require_constraints(policy_table, 'POLICY_CODE',
            SYS.ODCIVARCHAR2LIST(code_rule, enabled_rule, advance_rule, hours_rule, dates_rule),
            SYS.ODCIVARCHAR2LIST('policy_code IS NOT NULL', 'enabled IS NOT NULL',
                                'max_advance_days IS NOT NULL', 'max_reservation_hours IS NOT NULL'));
    END IF;
    IF has_guard THEN
        require_column(guard_table, 'ID', 'NUMBER', 'N', 1);
        require_column_count(guard_table, 1);
        require_constraints(guard_table, 'ID', SYS.ODCIVARCHAR2LIST(guard_rule), SYS.ODCIVARCHAR2LIST('id IS NOT NULL'));
    END IF;

    IF NOT has_policies THEN
        EXECUTE IMMEDIATE
            'CREATE TABLE reservation_policies ('
            || 'policy_code VARCHAR2(8) PRIMARY KEY CHECK (' || code_rule || '), '
            || 'enabled NUMBER(1) NOT NULL CHECK (' || enabled_rule || '), '
            || 'start_date DATE, end_date DATE, '
            || 'max_advance_days NUMBER(3) NOT NULL CHECK (' || advance_rule || '), '
            || 'max_reservation_hours NUMBER(2) NOT NULL CHECK (' || hours_rule || '), '
            || 'CONSTRAINT ck_res_policy_dates CHECK (' || dates_rule || '))';
    END IF;
    IF NOT has_guard THEN
        EXECUTE IMMEDIATE 'CREATE TABLE admin_role_change_guard (id NUMBER(1) PRIMARY KEY CHECK (' || guard_rule || '))';
    END IF;

    -- Keep seed writes in the same block so a preflight failure cannot fall through to them.
    SAVEPOINT v3_seed;
    BEGIN
        EXECUTE IMMEDIATE q'[
            MERGE INTO reservation_policies p
            USING (
                SELECT 'NORMAL' AS policy_code, 1 AS enabled, 7 AS advance_days, 4 AS max_hours FROM dual
                UNION ALL
                SELECT 'EXAM', 0, 1, 3 FROM dual
            ) seed
            ON (p.policy_code = seed.policy_code)
            WHEN NOT MATCHED THEN
                INSERT (policy_code, enabled, start_date, end_date, max_advance_days, max_reservation_hours)
                VALUES (seed.policy_code, seed.enabled, NULL, NULL, seed.advance_days, seed.max_hours)
        ]';
        EXECUTE IMMEDIATE q'[
            MERGE INTO admin_role_change_guard g
            USING (SELECT 1 AS id FROM dual) seed ON (g.id = seed.id)
            WHEN NOT MATCHED THEN INSERT (id) VALUES (seed.id)
        ]';
    EXCEPTION
        WHEN OTHERS THEN
            ROLLBACK TO v3_seed;
            RAISE;
    END;
    COMMIT;
END;
/
