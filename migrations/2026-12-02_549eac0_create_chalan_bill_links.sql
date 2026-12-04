-- Run against the selected development database before using sale-draft submission.
-- The registry is sale-only by application flow and links directly to the unique internal BillID.
CREATE TABLE IF NOT EXISTS `chalanBillConnectionTable` (
  `chalanNumber` bigint NOT NULL,
  `billid` int NOT NULL,
  PRIMARY KEY (`chalanNumber`),
  KEY `idx_chalan_bill` (`billid`),
  CONSTRAINT `fk_chalan_bill_id` FOREIGN KEY (`billid`) REFERENCES `bills` (`BillID`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
