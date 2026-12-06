"""Generate a deterministic MySQL 8 sample database by replaying application events.

Run: python samplegenerator.py
No dependencies, database connection, credentials, or changes to the Java app.
The SQL creates a dedicated sample schema and refuses to seed populated tables.
"""

from __future__ import annotations

import argparse
from collections import Counter, defaultdict
from contextlib import closing
from datetime import date, datetime, time, timedelta
from decimal import Decimal, ROUND_HALF_UP
import hashlib
import json
from pathlib import Path
import random
import re
import sqlite3
import uuid


ROOT = Path(__file__).resolve().parent
# Keep this in foreign-key creation order.  The generator reads every one of
# these definitions from src/resources/structure.sql, so its output always
# creates and protects the complete current application schema.
TABLES = ("ordertype", "order_slip_number_counters", "customers", "inventory", "inventory_category", "godowns", "godownstock", "users",
          "quickremarks", "order_slips_main", "order_slips", "bills", "billdetails",
          "chalanBillConnectionTable",
          "transactions", "journalentry", "otherdetail", "send_lots", "send_packets",
          "send_items", "receive_actions", "receive_items")
TYPES = ("कच्चे का बाकी", "कच्चे मे जमा", "रेपयरिंग")
NAMES = ("Aarav Jewellers", "Bhavya Ornaments", "Chirag Jewellery", "Diya Creations",
         "Esha Jewels", "Gopal Ornaments", "Hari Jewellery", "Ishaan Creations",
         "Jaya Jewels", "Kiran Ornaments")
ITEMS = ("Rani Har", "Ring", "Jhumki", "Patli Chain", "Mini Pandal")
CATEGORY_SETS = (("Necklace", "Traditional"), ("Ring", "Daily Wear"),
                 ("Earrings", "Traditional"), ("Chain", "Daily Wear"),
                 ("Pendant", "Traditional"))
ZERO = Decimal("0.00")


def money(value):
    return Decimal(str(value)).quantize(Decimal("0.01"), rounding=ROUND_HALF_UP)


def require(condition, message):
    if not condition:
        raise ValueError(message)


class Sample:
    def __init__(self, seed, start):
        self.seed = seed
        self.rng = random.Random(seed)
        self.start = start
        self.rows = {table: [] for table in TABLES}
        self.ids = Counter()
        self.bill_numbers = Counter()
        self.slip_numbers = Counter()
        self.customers = {}
        self.stock = {}
        self.slips = {}
        self.groups = []
        self.events = []
        self.coverage = Counter()
        self.plan = {}
        self.chalan_machine_id = str(uuid.uuid5(uuid.NAMESPACE_URL, f"AccountingSoftwarePro/sample-machine/{seed}"))
        self.local_chalan_number = 0

    def next_id(self, table):
        self.ids[table] += 1
        return self.ids[table]

    def next_chalan_number(self):
        self.local_chalan_number += 1
        return self.local_chalan_number

    def chalan_draft_id(self, local_number):
        return str(uuid.uuid5(uuid.NAMESPACE_URL,
                              f"AccountingSoftwarePro/sample-chalan/{self.seed}/{local_number}"))

    def add(self, table, **row):
        self.rows[table].append(row)
        return row

    def pair(self, kind, day, debit_account, credit_account, amount,
             bill=None, transaction=None, remark=None):
        require(amount > 0 and debit_account != credit_account, "Invalid journal pair")
        # Match the application's journal model: the two sides of one event
        # share one UUID-shaped group ID.
        group_id = f"00000000-0000-0000-0000-{len(self.groups) + 1:012d}"
        pair = []
        for account, debit, credit in ((debit_account, amount, ZERO), (credit_account, ZERO, amount)):
            pair.append(self.add("journalentry", id=self.next_id("journalentry"),
                transaction_type=kind, date=day, accountname=account, remark=remark,
                billid=bill, transaction_id=transaction, journal_group_id=group_id,
                credit=credit, debit=debit))
        self.groups.append(pair)

    def balance(self, account, amount):
        if account in self.customers:
            self.customers[account]["balance"] += amount

    def design(self, customer, index):
        return f"SG{customer + 1:02d}-{index % 5 + 1:02d}"

    def generate(self):
        for index, name in enumerate(TYPES, 1):
            self.add("ordertype", type_id=index, type_name=name)
        for c, name in enumerate(NAMES):
            opening = money((c + 1) * 500 * (1 if c % 2 == 0 else -1))
            self.customers[name] = self.add("customers", customer_id=c + 1,
                customer_name=name, openingaccount=opening, balance=opening)
            self.pair("opening_balance", self.start, name if opening > 0 else "Opening Balance Equity",
                      "Opening Balance Equity" if opening > 0 else name, abs(opening))
            for k in range(5):
                design = self.design(c, k)
                self.stock[design] = self.add("inventory", DESIGNID=design, TotalQuantity=0,
                    itemname=ITEMS[k], price=300 + 50 * k, openingstock=0,
                    sellPrice=round((300 + 50 * k) * 1.15), SupplierName=None)
                for category in CATEGORY_SETS[k]:
                    self.add("inventory_category", design_id=design, category_name=category)
            # Each event is an actual application submission, sorted by date and time.
            counts = dict(sales=self.rng.randint(26, 40), purchases=self.rng.randint(6, 10),
                          transactions=self.rng.randint(81, 120), direct=self.rng.randint(41, 65))
            counts["orders"] = counts["sales"] + self.rng.randint(2, 10)
            self.plan[name] = counts
            for n in range(counts["purchases"]):
                self.events.append((self.start + timedelta(days=n * 160 // (counts["purchases"] - 1)), 8, c, "purchase", n))
            for n in range(counts["sales"]):
                sale_day = 5 + n * 192 // (counts["sales"] - 1)
                self.events.append((self.start + timedelta(days=sale_day - 2), 9, c, "order", n))
                self.events.append((self.start + timedelta(days=sale_day), 15, c, "sale", n))
            for n in range(counts["sales"], counts["orders"]):
                self.events.append((self.start + timedelta(days=200 + n - counts["sales"]), 9, c, "order", n))
            for n in range(counts["transactions"]):
                self.events.append((self.start + timedelta(days=2 + n * 237 // (counts["transactions"] - 1)), 11, c, "cash", n))
            for n in range(counts["direct"]):
                self.events.append((self.start + timedelta(days=1 + n * 234 // (counts["direct"] - 1)), 10, c, "direct", n))
        for day, hour, customer, kind, number in sorted(self.events):
            getattr(self, kind)(customer, number, day, hour)
        # These are already-uploaded chalans which have not become bills yet.
        # LOCAL_ONLY chalans deliberately stay out of MySQL because their full data is local JSON only.
        for _ in range(12):
            local_number = self.next_chalan_number()
            self.add("chalanBillConnectionTable", chalanid=self.next_id("chalanBillConnectionTable"),
                     draftid=self.chalan_draft_id(local_number), machineid=self.chalan_machine_id,
                     localchalannumber=local_number, billid=None, status="PENDING_BILL")
        for slip_type in TYPES:
            self.add("order_slip_number_counters", slip_type=slip_type,
                     next_number=self.slip_numbers[slip_type] + 1)
        return self

    def bill(self, c, day, hour, kind):
        bid = self.next_id("bills")
        self.bill_numbers[kind] += 1
        return self.add("bills", BillID=bid, BillNumber=self.bill_numbers[kind],
                        date=datetime.combine(day, time(hour)), customer_name=NAMES[c],
                        billType=kind, drafts=0)

    def detail(self, bid, sno, design, item, quantity, raw, ordertype="", slip=0, **costs):
        row = dict(BillID=bid, SNo=sno, ItemName=item, DesignID=design, ordertype=ordertype,
                   LabourCost=ZERO, DullChillaiCost=ZERO, MeenaColorMeenaCost=ZERO,
                   RhodiumCost=ZERO, NagSettingCost=ZERO, OtherBaseCosts=ZERO,
                   OtherBaseCostNotes="", TotalBaseCosting=ZERO, GoldRate=ZERO,
                   GoldPlatingWeight=ZERO, TotalGoldCost=ZERO, TotalFinalCost=ZERO,
                   OrderSlipNumber=slip, itemid_bill=self.next_id("billdetails"),
                   RawCost=money(raw), quantity=quantity)
        row.update(costs)
        return self.add("billdetails", **row)

    def purchase(self, c, n, day, hour):
        header = self.bill(c, day, hour, "purchase")
        total = ZERO
        for k in range(self.rng.randint(5, 9)):
            design = self.design(c, k)
            raw = money(300 + 50 * (k % 5) + n * 10)
            quantity = 150 + n * 10
            amount = raw * quantity
            self.detail(header["BillID"], k + 1, design, ITEMS[k % 5], -quantity, raw,
                        ordertype="purchase", slip=None, TotalFinalCost=-amount)
            self.stock[design].update(price=int(raw), sellPrice=int((raw * Decimal("1.15"))
                                      .quantize(Decimal("1"), rounding=ROUND_HALF_UP)))
            self.stock[design]["TotalQuantity"] += quantity
            total += amount
        self.balance(NAMES[c], -total)
        self.pair("purchase", day, "Inventory", NAMES[c], total, bill=header["BillID"])

    def order(self, c, n, day, hour):
        sid = self.next_id("order_slips_main")
        stamp = datetime.combine(day, time(hour))
        slip_type = TYPES[n % len(TYPES)]
        self.slip_numbers[slip_type] += 1
        self.add("order_slips_main", slip_id=sid, slip_type=slip_type,
                 slip_number=self.slip_numbers[slip_type], created_at=stamp,
                 customer_name=NAMES[c], STATUS=1002)
        lines = []
        for k in range(self.rng.randint(3, 5)):
            # An order can contain stock items and work on a customer's own material.
            design = self.design(c, k + 2) if k != 1 else ""
            item = self.stock[design]["itemname"] if design else "Customer Repair Jhumki"
            quantity = 8 + (n + k) % 5
            raw = money(self.stock[design]["price"] if design else 80)
            row = self.add("order_slips", slip_type=slip_type, customer_name=NAMES[c],
                raw_material_price=raw, item_name=item, quantity=quantity,
                plating_grams=money("0.10"), created_at=stamp, other_details="Meena and chilai",
                design_id=design, slip_id=sid, item_id=self.next_id("order_slips"),
                sno=k + 1, billed_quantity=0)
            lines.append(row)
            if design:
                self.stock[design]["TotalQuantity"] -= quantity
        self.slips[c, n] = lines

    def sale(self, c, n, day, hour):
        header = self.bill(c, day, hour, "sale")
        bid = header["BillID"]
        # Submitted sale chalans are linked to their final sale bill in the central registry.
        if n % 3 == 0:
            local_number = self.next_chalan_number()
            self.add("chalanBillConnectionTable",
                     chalanid=self.next_id("chalanBillConnectionTable"),
                     draftid=self.chalan_draft_id(local_number), machineid=self.chalan_machine_id,
                     localchalannumber=local_number, billid=header["BillID"], status="SUBMITTED")
        total = ZERO
        # Every sale includes neither link, design only, order only, and both links.
        for k in range(self.rng.randint(5, 9)):
            source = None
            if k == 2:
                source = self.slips[c, n][1]  # No design ID, but a real order item ID.
            elif k == 3:
                source = self.slips[c, n][0]
            elif k == 4 and n % 2 == 0:
                source = self.slips[c, n][2]
            if source:
                design, item, raw = source["design_id"], source["item_name"], source["raw_material_price"]
                quantity = source["quantity"] if n % 3 == 0 else 3
                source["billed_quantity"] += quantity
                slip, slip_type = source["item_id"], source["slip_type"]
                # No second inventory deduction when an order is billed.
            else:
                design = self.design(c, k) if k in (1, 4) or k > 4 and k % 2 else ""
                item = self.stock[design]["itemname"] if design else "Custom Meena Pendant"
                raw = money(self.stock[design]["sellPrice"] if design else 125)
                quantity = 2 + n % 4
                slip, slip_type = 0, TYPES[n % 3]
                if design:
                    self.stock[design]["TotalQuantity"] -= quantity
            labour = money(25 + n % 5 * 5)
            dull, meena, rhodium, nag, other = map(money, (10, 15, 5, 8, 2))
            base = (raw + labour + dull + meena + rhodium + nag + other) * quantity
            gold_rate, gold_weight = money(120), money("0.10")
            gold = money(gold_rate * gold_weight)
            amount = money(base + gold)
            self.detail(bid, k + 1, design, item, quantity, raw, slip_type, slip,
                LabourCost=labour, DullChillaiCost=dull, MeenaColorMeenaCost=meena,
                RhodiumCost=rhodium, NagSettingCost=nag, OtherBaseCosts=other,
                TotalBaseCosting=base, GoldRate=gold_rate, GoldPlatingWeight=gold_weight,
                TotalGoldCost=gold, TotalFinalCost=amount, OtherBaseCostNotes="Meena / chilai finishing")
            total += amount
            self.coverage[bool(design), bool(slip)] += 1
        self.balance(NAMES[c], total)
        self.pair("sale", day, NAMES[c], "Sales", total, bill=bid)
        # Match NewBill: previously unlinked cash rows attach to the next sale.
        # Their payments journal rows keep billid NULL.
        for row in self.rows["transactions"]:
            if row["customer_name"] == NAMES[c] and row["billid"] is None:
                row["billid"] = bid
        # Only the party side of eligible earlier direct entries is linked by NewBill.
        for row in self.rows["journalentry"]:
            if (row["transaction_type"] == "direct" and row["accountname"] == NAMES[c]
                    and row["billid"] is None and row["transaction_id"] is None and row["date"] <= day):
                row["billid"] = bid

    def cash(self, c, n, day, hour):
        # Cash out settles purchases; cash in collects sales/advances.
        if n % 4 == 0:
            # Bulk purchase settlements; alternate customers retain receivable/payable balances.
            magnitude = money(self.rng.randrange(80 if c % 2 == 0 else 30,
                                                 101 if c % 2 == 0 else 51) * 1000)
            if c % 2 == 0:
                magnitude = max(magnitude, money(50000) - self.customers[NAMES[c]]["balance"])
        else:
            magnitude = money(self.rng.randrange(10, 51) * 100)
        amount = -magnitude if n % 4 == 0 else magnitude
        tid = self.next_id("transactions")
        self.add("transactions", transaction_id=tid, billid=None, amount=amount, date=day,
                 customer_name=NAMES[c], remark="Purchase settlement" if amount < 0 else "Sale receipt / advance")
        self.balance(NAMES[c], -amount)
        self.pair("payments", day, "Cash" if amount > 0 else NAMES[c],
                  NAMES[c] if amount > 0 else "Cash", magnitude, transaction=tid)

    def direct(self, c, n, day, hour):
        amount = money(self.rng.randrange(1, 21) * 25)
        other = ("Bank", "Expense", "Income", "Cash", "Sales", "Purchase")[n % 6]
        debit, credit = (NAMES[c], other) if n % 2 == 0 else (other, NAMES[c])
        self.pair("direct", day, debit, credit, amount,
                  remark=f"SAMPLE-DIRECT-{c + 1:02d}-{n + 1:02d}: account adjustment")
        self.balance(debit, amount)
        self.balance(credit, -amount)

    def validate(self):
        bills = {r["BillID"]: r for r in self.rows["bills"]}
        orders = {r["item_id"]: r for r in self.rows["order_slips"]}
        txns = {r["transaction_id"]: r for r in self.rows["transactions"]}
        details = defaultdict(list)
        billed_qty = Counter()
        stock_change = Counter()
        direct_change = defaultdict(lambda: ZERO)
        for row in self.rows["billdetails"]:
            details[row["BillID"]].append(row)
            header = bills[row["BillID"]]
            design, slip = row["DesignID"], row["OrderSlipNumber"]
            if header["billType"] == "sale":
                require(row["quantity"] > 0, "Non-positive sale quantity")
                unit = sum(row[k] for k in ("RawCost", "LabourCost", "DullChillaiCost",
                    "MeenaColorMeenaCost", "RhodiumCost", "NagSettingCost", "OtherBaseCosts"))
                require(row["TotalBaseCosting"] == unit * row["quantity"], "Sale base mismatch")
                require(row["TotalGoldCost"] == money(row["GoldRate"] * row["GoldPlatingWeight"]), "Gold mismatch")
                require(row["TotalFinalCost"] == row["TotalBaseCosting"] + row["TotalGoldCost"], "Sale total mismatch")
            else:
                require(row["quantity"] < 0 and row["TotalFinalCost"] == row["RawCost"] * row["quantity"],
                        "Purchase sign or total mismatch")
            if slip:
                source = orders[slip]
                require(header["customer_name"] == source["customer_name"], "Order customer mismatch")
                require(design == source["design_id"], "Order design mismatch")
                require(source["created_at"] <= header["date"], "Order billed before creation")
                billed_qty[slip] += row["quantity"]
            elif design:
                stock_change[design] -= row["quantity"]
        for row in orders.values():
            require(billed_qty[row["item_id"]] == row["billed_quantity"] <= row["quantity"], "Order billing mismatch")
            if row["design_id"]:
                stock_change[row["design_id"]] -= row["quantity"]
        for design, stock in self.stock.items():
            require(stock["TotalQuantity"] == stock_change[design], "Inventory does not reconcile")
            require(stock["TotalQuantity"] >= 0, "Unexpected negative sample inventory")
        for pair in self.groups:
            require(sum(r["debit"] - r["credit"] for r in pair) == 0, "Unbalanced journal event")
            require(len(pair) == 2 and len({r["journal_group_id"] for r in pair}) == 1,
                    "Journal pair must share one group ID")
        for row in self.rows["journalentry"]:
            require(not (row["credit"] and row["debit"]), "Journal row has both debit and credit")
            if row["transaction_type"] == "direct":
                direct_change[row["accountname"]] += row["debit"] - row["credit"]
            if row["billid"] is not None:
                require(row["billid"] in bills, "Missing journal bill")
            if row["transaction_id"] is not None:
                require(row["transaction_id"] in txns, "Missing journal transaction")
        for bid, header in bills.items():
            require(len(details[bid]) >= 5, "Each bill must contain at least five items")
            total = abs(sum(r["TotalFinalCost"] for r in details[bid]))
            linked = [r for r in self.rows["journalentry"] if r["billid"] == bid
                      and r["transaction_type"] == header["billType"]]
            require(len(linked) == 2 and sum(r["debit"] for r in linked) == total
                    and sum(r["credit"] for r in linked) == total, "Bill journal mismatch")
        for bill_type in ("sale", "purchase"):
            numbers = sorted(r["BillNumber"] for r in bills.values() if r["billType"] == bill_type)
            require(numbers == list(range(1, len(numbers) + 1)), "Bill numbers must be sequential per type")
        chalan_ids = set()
        chalan_draft_ids = set()
        chalan_local_numbers = set()
        sale_bill_ids = {r["BillID"] for r in bills.values() if r["billType"] == "sale"}
        require(self.rows["chalanBillConnectionTable"], "Missing submitted sale chalan coverage")
        pending_chalans = 0
        submitted_chalans = 0
        for row in self.rows["chalanBillConnectionTable"]:
            require(row["chalanid"] not in chalan_ids, "Duplicate chalan ID")
            require(row["draftid"] not in chalan_draft_ids, "Duplicate chalan draft ID")
            require((row["machineid"], row["localchalannumber"]) not in chalan_local_numbers,
                    "Duplicate local chalan number")
            chalan_ids.add(row["chalanid"])
            chalan_draft_ids.add(row["draftid"])
            chalan_local_numbers.add((row["machineid"], row["localchalannumber"]))
            if row["status"] == "SUBMITTED":
                require(row["billid"] in sale_bill_ids, "Submitted chalan links a missing sale bill")
                submitted_chalans += 1
            elif row["status"] == "PENDING_BILL":
                require(row["billid"] is None, "Pending chalan must not have a bill ID")
                pending_chalans += 1
            else:
                raise ValueError("Unexpected sample chalan status")
        require(submitted_chalans and pending_chalans, "Missing submitted or pending chalan coverage")
        category_pairs = {(row["design_id"], row["category_name"])
                          for row in self.rows["inventory_category"]}
        require(len(category_pairs) == len(self.rows["inventory_category"]), "Duplicate inventory category mapping")
        require({row["design_id"] for row in self.rows["inventory_category"]} == set(self.stock),
                "Every generated inventory design needs a category")
        require(all(row["design_id"] in self.stock and row["category_name"].strip()
                    for row in self.rows["inventory_category"]), "Invalid inventory category mapping")
        for slip_type in TYPES:
            numbers = sorted(r["slip_number"] for r in self.rows["order_slips_main"]
                             if r["slip_type"] == slip_type)
            require(numbers == list(range(1, len(numbers) + 1)), "Slip numbers must be sequential per type")
            counter = next(r for r in self.rows["order_slip_number_counters"] if r["slip_type"] == slip_type)
            require(counter["next_number"] == len(numbers) + 1, "Slip counter must follow assigned numbers")
        for tid, txn in txns.items():
            linked = [r for r in self.rows["journalentry"] if r["transaction_id"] == tid]
            require(len(linked) == 2 and sum(r["debit"] for r in linked) == abs(txn["amount"]),
                    "Payment journal mismatch")
            if txn["billid"] is not None:
                header = bills[txn["billid"]]
                require(header["billType"] == "sale" and header["customer_name"] == txn["customer_name"]
                        and txn["date"] <= header["date"].date(), "Incorrect payment-to-sale association")
        for name, customer in self.customers.items():
            owned = [r for r in bills.values() if r["customer_name"] == name]
            counts = self.plan[name]
            require(Counter(r["billType"] for r in owned) == {"sale": counts["sales"], "purchase": counts["purchases"]}
                    and counts["sales"] >= 25, "Wrong bill counts")
            require(sum(r["customer_name"] == name for r in txns.values()) == counts["transactions"] >= 80, "Wrong transaction count")
            require(sum(r["customer_name"] == name for r in self.rows["order_slips_main"]) == counts["orders"] >= 25, "Wrong order count")
            require(sum(r["transaction_type"] == "direct" and r["accountname"] == name
                        for r in self.rows["journalentry"]) == counts["direct"] >= 40, "Wrong direct journal count")
            bill_total = sum(r["TotalFinalCost"] for h in owned for r in details[h["BillID"]])
            receipts = sum(r["amount"] for r in txns.values() if r["customer_name"] == name)
            expected = customer["openingaccount"] + bill_total - receipts + direct_change[name]
            journal_net = sum(r["debit"] - r["credit"] for r in self.rows["journalentry"] if r["accountname"] == name)
            require(customer["balance"] == expected == journal_net, f"Balance mismatch for {name}")
        require(set(self.coverage) == {(False, False), (True, False), (False, True), (True, True)}, "Missing line combinations")
        return self.summary()

    def summary(self):
        return {"counts": {t: len(self.rows[t]) for t in TABLES},
                "journal_events": len(self.groups),
                "direct_journal_events": sum(pair[0]["transaction_type"] == "direct" for pair in self.groups),
                "journal_debits": str(sum(r["debit"] for r in self.rows["journalentry"])),
                "journal_credits": str(sum(r["credit"] for r in self.rows["journalentry"])),
                "line_coverage": {f"design={d},order={o}": n for (d, o), n in sorted(self.coverage.items())},
                "customers": {n: str(r["balance"]) for n, r in self.customers.items()},
                "per_customer_counts": self.plan,
                "items_per_bill": {"minimum": min(Counter(r["BillID"] for r in self.rows["billdetails"]).values()),
                                   "maximum": max(Counter(r["BillID"] for r in self.rows["billdetails"]).values())},
                "first_date": self.start.isoformat(),
                "last_date": max(e[0] for e in self.events).isoformat(),
                "validation": "Passed: counts, references, costing, stock, balances and journal pairs"}


def read_schema(path):
    source = path.read_text(encoding="utf-8-sig")
    ddl = {}
    for match in re.finditer(r"CREATE TABLE `(\w+)` \(.*?\) ENGINE=.*?;", source, re.S):
        ddl[match.group(1)] = match.group(0)
    require(set(TABLES) <= ddl.keys(), "structure.sql does not contain all required tables")
    return ddl


def sql_value(value):
    if value is None:
        return "NULL"
    if isinstance(value, (datetime, date)):
        value = value.isoformat(sep=" ") if isinstance(value, datetime) else value.isoformat()
    if isinstance(value, str):
        # The SQL loader explicitly uses NO_BACKSLASH_ESCAPES.
        return "'" + value.replace("'", "''") + "'"
    return str(value)


def insert_sql(table, rows):
    if not rows:
        return []
    columns = list(rows[0])
    chunks = []
    for offset in range(0, len(rows), 100):
        values = ["(" + ", ".join(sql_value(row[c]) for c in columns) + ")" for row in rows[offset:offset + 100]]
        chunks.append(f"INSERT INTO `{table}` (" + ", ".join(f"`{c}`" for c in columns) + ") VALUES\n"
                      + ",\n".join(values) + ";")
    return chunks


def validate_sqlite(sample, ddl):
    """Independently load all generated literals into a constrained in-memory database.

    SQLite verifies portable relational structure; this is not a MySQL server test.
    """
    with closing(sqlite3.connect(":memory:")) as con:
        con.execute("PRAGMA foreign_keys=ON")
        for table in TABLES:
            body = ddl[table].split("(", 1)[1].rsplit(") ENGINE", 1)[0]
            lines = []
            for line in body.splitlines():
                line = line.strip().rstrip(",")
                if not line or line.startswith("KEY "):
                    continue
                if line.startswith("UNIQUE KEY"):
                    line = re.sub(r"UNIQUE KEY `\w+`", "UNIQUE", line)
                line = re.sub(r"enum\([^)]*\)", "TEXT", line)
                line = line.replace(" AUTO_INCREMENT", "")
                # MySQL maintains this automatically; SQLite has no column-level ON UPDATE clause.
                line = re.sub(r"\s+ON UPDATE CURRENT_TIMESTAMP\b", "", line, flags=re.I)
                line = re.sub(r"decimal\(\d+,\d+\)", "NUMERIC", line, flags=re.I)
                if line:
                    lines.append(line)
            con.execute(f"CREATE TABLE `{table}` (" + ",\n".join(lines) + ")")
            columns = {r[1] for r in con.execute(f"PRAGMA table_info(`{table}`)")}
            for row in sample.rows[table]:
                require(set(row) <= columns, f"Unknown {table} column")
            for statement in insert_sql(table, sample.rows[table]):
                con.execute(statement)
        require(not con.execute("PRAGMA foreign_key_check").fetchall(), "Foreign key check failed")
        totals = con.execute("SELECT SUM(debit), SUM(credit) FROM journalentry").fetchone()
        require(abs(totals[0] - totals[1]) < .001, "SQL journal totals mismatch")
        for row in con.execute("SELECT customer_name, balance, (SELECT SUM(debit-credit) "
                               "FROM journalentry j WHERE j.accountname=c.customer_name) FROM customers c"):
            require(abs(row[1] - row[2]) < .001, f"SQL balance mismatch: {row[0]}")


def render(sample, ddl, database, seed):
    lines = ["-- Generated by samplegenerator.py; MySQL 8; synthetic business data.",
             f"-- Seed: {seed}. 10 customers; varying counts ABOVE the requested minimums:",
             "-- Per customer: 26-40 sales, 6-10 purchases, 81-120 cash transactions,",
             "-- 28-50 order slips, 41-65 direct journal submissions; each bill has 5-9 lines.",
             "-- Automatic journals are additional to direct journals.",
             "-- No users/passwords/grants, DELETE, TRUNCATE or table drops are included.",
             "-- Creates a separate schema; refuses to seed if any application table is populated.",
             "-- Requires CREATE DATABASE, CREATE TABLE, CREATE ROUTINE, ALTER ROUTINE and INSERT privileges.",
             "SET NAMES utf8mb4;", "SET @sample_old_sql_mode = @@SESSION.sql_mode;",
             "SET SESSION sql_mode = 'STRICT_TRANS_TABLES,NO_BACKSLASH_ESCAPES,NO_ENGINE_SUBSTITUTION';",
             "SET @sample_old_time_zone = @@SESSION.time_zone;", "SET SESSION time_zone = '+05:30';",
             f"CREATE DATABASE IF NOT EXISTS `{database}` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;",
             f"USE `{database}`;"]
    def generated_table_statement(table):
        # Keep the schema's column definitions/FKs; omit old dump auto-increment counters.
        statement = ddl[table].replace("CREATE TABLE", "CREATE TABLE IF NOT EXISTS", 1)
        statement = re.sub(r" AUTO_INCREMENT=\d+", "", statement)
        return statement

    for table in TABLES:
        lines.append(generated_table_statement(table))
    # Reassert the registry immediately before seeding. This covers an empty legacy
    # sample database where an earlier, interrupted import created older tables only.
    registry_statement = generated_table_statement("chalanBillConnectionTable")
    lines += ["DELIMITER $$", "CREATE PROCEDURE `sample_seed_generated`()", "BEGIN",
              "DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN ROLLBACK; RESIGNAL; END;",
              registry_statement,
              "START TRANSACTION;",
              "IF " + " OR ".join(f"EXISTS(SELECT 1 FROM `{t}` LIMIT 1)" for t in TABLES) + " THEN",
              "SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Sample import refused: schema must be empty. Choose a new sample database.';",
              "END IF;"]
    for table in TABLES:
        lines.extend(insert_sql(table, sample.rows[table]))
    lines += ["COMMIT;", "END$$", "CALL `sample_seed_generated`()$$",
              "DROP PROCEDURE `sample_seed_generated`$$", "DELIMITER ;",
              "SET SESSION sql_mode = @sample_old_sql_mode;",
              "SET SESSION time_zone = @sample_old_time_zone;",
              "SELECT COUNT(*) AS customers FROM customers;",
              "SELECT billType, COUNT(*) AS bills FROM bills GROUP BY billType;",
              "SELECT SUM(debit) AS debits, SUM(credit) AS credits, SUM(debit-credit) AS difference FROM journalentry;"]
    return "\n\n".join(lines) + "\n"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--seed", type=int, default=20261026)
    parser.add_argument("--start-date", type=date.fromisoformat, default=date(2026, 1, 1))
    parser.add_argument("--database", default="accounting_sample")
    parser.add_argument("--schema", type=Path, default=ROOT / "src" / "resources" / "structure.sql")
    parser.add_argument("--output", type=Path, default=ROOT / "sample.sql")
    args = parser.parse_args()
    require(bool(re.fullmatch(r"[A-Za-z][A-Za-z0-9_]{0,63}", args.database)), "Invalid sample database name")
    require(args.database.lower() not in {"mysql", "sys", "information_schema", "performance_schema"}, "System schema prohibited")
    sample = Sample(args.seed, args.start_date).generate()
    report = sample.validate()
    ddl = read_schema(args.schema)
    validate_sqlite(sample, ddl)
    content = render(sample, ddl, args.database, args.seed)
    report.update(seed=args.seed, database=args.database, sha256=hashlib.sha256(content.encode("utf-8")).hexdigest(),
                  sql_validation="SQLite in-memory load with schema foreign keys; MySQL server import not performed")
    args.output.parent.mkdir(parents=True, exist_ok=True)
    # Keep bytes identical across Windows/Linux so the reported hash matches the file.
    args.output.write_bytes(content.encode("utf-8"))
    report_path = args.output.with_suffix(".summary.json")
    report_path.write_text(json.dumps(report, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(json.dumps(report, indent=2, ensure_ascii=False))
    print(f"SQL: {args.output}\nReport: {report_path}")


if __name__ == "__main__":
    main()
