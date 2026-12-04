-- Creates the many-to-many inventory category mapping.
-- Each design can have multiple categories; duplicate design/category pairs are rejected.
CREATE TABLE `inventory_category` (
  `design_id` varchar(50) NOT NULL,
  `category_name` varchar(100) NOT NULL,
  PRIMARY KEY (`design_id`,`category_name`),
  KEY `idx_inventory_category_name` (`category_name`,`design_id`),
  CONSTRAINT `fk_inventory_category_design` FOREIGN KEY (`design_id`) REFERENCES `inventory` (`DESIGNID`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
