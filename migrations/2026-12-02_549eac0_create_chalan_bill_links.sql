-- Run against the selected development database before using sale-draft submission.
-- BillNumber is unique within billType, so the foreign key includes the sale type.
CREATE TABLE IF NOT EXISTS `chalanBillConnectionTable` (
  `chalanNumber` bigint NOT NULL,
  `billnumber` int NOT NULL,
  `billType` enum('purchase','sale') NOT NULL DEFAULT 'sale',
  PRIMARY KEY (`chalanNumber`),
  KEY `idx_chalan_bill` (`billType`,`billnumber`),
  CONSTRAINT `chk_chalan_sale_bill` CHECK (`billType` = 'sale'),
  CONSTRAINT `fk_chalan_bill_number` FOREIGN KEY (`billType`,`billnumber`) REFERENCES `bills` (`billType`,`BillNumber`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
