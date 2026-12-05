-- Run after 2026-12-02_549eac0_create_chalan_bill_links.sql.
-- If an earlier billnumber-based revision was already applied, first run
-- 2026-12-05_chalan_billid_compatibility.sql. Do not rerun this upgrade if chalanid already exists.
-- Upgrades existing submitted chalan-to-bill links into the chalan registry.
-- Existing rows become legacy submitted chalans; their original creation time is unavailable.

ALTER TABLE `chalanBillConnectionTable`
  ADD COLUMN `chalanid` bigint NOT NULL AUTO_INCREMENT FIRST,
  ADD UNIQUE KEY `uq_chalanid_temporary` (`chalanid`),
  ADD COLUMN `draftid` char(36) DEFAULT NULL AFTER `chalanid`,
  ADD COLUMN `machineid` varchar(100) NOT NULL DEFAULT 'legacy' AFTER `draftid`,
  ADD COLUMN `localchalannumber` bigint DEFAULT NULL AFTER `machineid`,
  ADD COLUMN `status` enum('PENDING_BILL','SUBMITTED','VERIFICATION_REQUIRED') NOT NULL DEFAULT 'PENDING_BILL' AFTER `billid`,
  ADD COLUMN `createdat` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP AFTER `status`,
  ADD COLUMN `updatedat` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP AFTER `createdat`;

UPDATE `chalanBillConnectionTable`
SET `draftid` = UUID(),
    `localchalannumber` = `chalanNumber`,
    `status` = 'SUBMITTED';

ALTER TABLE `chalanBillConnectionTable`
  MODIFY COLUMN `draftid` char(36) NOT NULL,
  MODIFY COLUMN `localchalannumber` bigint NOT NULL,
  MODIFY COLUMN `billid` int DEFAULT NULL,
  DROP PRIMARY KEY,
  DROP INDEX `uq_chalanid_temporary`,
  DROP COLUMN `chalanNumber`,
  ADD PRIMARY KEY (`chalanid`),
  ADD UNIQUE KEY `uq_chalan_draftid` (`draftid`),
  ADD UNIQUE KEY `uq_chalan_machine_number` (`machineid`,`localchalannumber`);
