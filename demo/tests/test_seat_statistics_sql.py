import pathlib
import re
import sqlite3
import unittest


class SeatStatisticsSqlTest(unittest.TestCase):
    def test_current_active_seats_and_overlapping_current_reservations_only(self):
        repository = pathlib.Path(__file__).resolve().parents[1] / (
            "src/main/java/com/example/demo/statistics/SeatStatisticsRepository.java"
        )
        sql = re.search(r'"""(.*?)"""', repository.read_text(encoding="utf-8"), re.S).group(1)
        with sqlite3.connect(":memory:") as db:
            db.execute("CREATE TABLE seats (seat_id INTEGER, is_active TEXT)")
            db.execute("CREATE TABLE reservations (seat_id INTEGER, start_time TEXT, end_time TEXT, status TEXT)")
            db.executemany("INSERT INTO seats VALUES (?, ?)", [(1, "Y"), (2, "Y"), (3, "N")])
            db.executemany("INSERT INTO reservations VALUES (?, ?, ?, ?)", [
                (1, "08:00", "09:00", "RESERVED"),
                (1, "09:00", "09:30", "CANCELLED"),
                (1, "09:00", "10:00", "AUTO_CANCELLED"),
                (1, "09:30", "10:30", "RESERVED"),
                (1, "10:00", "11:00", "CHECKED_IN"),
                (1, "12:00", "13:00", "RESERVED"),
                (3, "10:00", "11:00", "CHECKED_IN"),
            ])
            self.assertEqual(db.execute(sql, ("12:00", "09:00")).fetchall(), [
                (1, "09:30", "10:30", "RESERVED"),
                (1, "10:00", "11:00", "CHECKED_IN"),
                (2, None, None, None),
            ])
