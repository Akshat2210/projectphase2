-- Compatibility repair for databases which ran the earlier billnumber-based scripts.
-- Select the intended DEVELOPMENT database and close its app sessions first.
-- If the table still has chalanNumber (no chalanid), run the registry-upgrade script AFTER this repair.
-- If chalanid already exists, this repair is sufficient; do not rerun the one-time registry upgrade.
-- Fresh installations using the current create + upgrade scripts do not need this repair.
-- The repair is rerunnable. It never interprets a displayed bill number as an internal BillID.

DELIMITER $$
DROP PROCEDURE IF EXISTS migrate_chalan_billid_20261205$$
CREATE PROCEDURE migrate_chalan_billid_20261205()
BEGIN
    DECLARE has_number INT DEFAULT 0;
    DECLARE has_id INT DEFAULT 0;
    DECLARE has_type INT DEFAULT 0;
    DECLARE invalid_rows BIGINT DEFAULT 0;
    DECLARE drop_keys TEXT;

    IF DATABASE() IS NULL THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Select the development database before running this repair.';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.tables
                   WHERE table_schema=DATABASE() AND table_name='chalanBillConnectionTable') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Chalan table is absent; use the current create and registry-upgrade scripts instead.';
    END IF;
    SELECT COUNT(*) INTO has_number FROM information_schema.columns
      WHERE table_schema=DATABASE() AND table_name='chalanBillConnectionTable' AND column_name='billnumber';
    SELECT COUNT(*) INTO has_id FROM information_schema.columns
      WHERE table_schema=DATABASE() AND table_name='chalanBillConnectionTable' AND column_name='billid';
    SELECT COUNT(*) INTO has_type FROM information_schema.columns
      WHERE table_schema=DATABASE() AND table_name='chalanBillConnectionTable' AND column_name='billType';

    IF has_number=0 AND has_id=0 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Chalan table has neither billnumber nor billid; inspect its structure first.';
    END IF;
    IF has_type=1 THEN
        SELECT COUNT(*) INTO invalid_rows FROM chalanBillConnectionTable WHERE billType <> 'sale' OR billType IS NULL;
        IF invalid_rows>0 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Non-sale chalan links found; repair was stopped without converting them.';
        END IF;
    END IF;
    IF has_number=1 THEN
        -- Preflight first: every non-null displayed number must resolve to exactly one sale bill.
        SELECT COUNT(*) INTO invalid_rows FROM chalanBillConnectionTable c
          WHERE c.billnumber IS NOT NULL AND
            (SELECT COUNT(*) FROM bills b WHERE b.billType='sale' AND b.BillNumber=c.billnumber) <> 1;
        IF invalid_rows>0 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Some chalan bill numbers do not resolve to exactly one sale bill; nothing was converted.';
        END IF;
        IF has_id=1 THEN
            SELECT COUNT(*) INTO invalid_rows FROM chalanBillConnectionTable c
              JOIN bills b ON b.billType='sale' AND b.BillNumber=c.billnumber
              WHERE c.billid IS NOT NULL AND c.billid <> b.BillID;
            IF invalid_rows>0 THEN
                SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Existing billid conflicts with billnumber; inspect these links before retrying.';
            END IF;
        ELSE
            ALTER TABLE chalanBillConnectionTable ADD COLUMN billid INT NULL;
        END IF;
        UPDATE chalanBillConnectionTable c
          JOIN bills b ON b.billType='sale' AND b.BillNumber=c.billnumber
          SET c.billid=b.BillID WHERE c.billnumber IS NOT NULL;
    END IF;

    -- Remove only the legacy bill-number foreign key, including its billType component.
    SELECT GROUP_CONCAT(DISTINCT CONCAT('DROP FOREIGN KEY `', REPLACE(constraint_name,'`','``'), '`') SEPARATOR ', ')
      INTO drop_keys FROM information_schema.key_column_usage
      WHERE table_schema=DATABASE() AND table_name='chalanBillConnectionTable'
        AND referenced_table_name='bills' AND column_name IN ('billnumber','billType');
    IF drop_keys IS NOT NULL THEN
        SET @chalan_repair_sql=CONCAT('ALTER TABLE chalanBillConnectionTable ',drop_keys);
        PREPARE chalan_repair FROM @chalan_repair_sql;
        EXECUTE chalan_repair;
        DEALLOCATE PREPARE chalan_repair;
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE()
               AND table_name='chalanBillConnectionTable' AND index_name='idx_chalan_bill' AND column_name <> 'billid') THEN
        ALTER TABLE chalanBillConnectionTable DROP INDEX idx_chalan_bill;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE()
                   AND table_name='chalanBillConnectionTable' AND index_name='idx_chalan_bill') THEN
        ALTER TABLE chalanBillConnectionTable ADD KEY idx_chalan_bill (billid);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.key_column_usage WHERE table_schema=DATABASE()
                   AND table_name='chalanBillConnectionTable' AND column_name='billid'
                   AND referenced_table_name='bills' AND referenced_column_name='BillID') THEN
        ALTER TABLE chalanBillConnectionTable ADD CONSTRAINT fk_chalan_bill_id
          FOREIGN KEY (billid) REFERENCES bills (BillID) ON DELETE CASCADE ON UPDATE CASCADE;
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.table_constraints WHERE constraint_schema=DATABASE()
               AND table_name='chalanBillConnectionTable' AND constraint_name='chk_chalan_sale_bill' AND constraint_type='CHECK') THEN
        ALTER TABLE chalanBillConnectionTable DROP CHECK chk_chalan_sale_bill;
    END IF;
    IF has_number=1 THEN
        ALTER TABLE chalanBillConnectionTable DROP COLUMN billnumber;
    END IF;
    IF has_type=1 THEN
        ALTER TABLE chalanBillConnectionTable DROP COLUMN billType;
    END IF;
END$$
CALL migrate_chalan_billid_20261205()$$
DROP PROCEDURE migrate_chalan_billid_20261205$$
DELIMITER ;

SHOW CREATE TABLE chalanBillConnectionTable;
