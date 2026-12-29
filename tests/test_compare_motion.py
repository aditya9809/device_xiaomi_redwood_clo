# SPDX-License-Identifier: Apache-2.0
import csv
import sqlite3
import sys
import tempfile
import unittest
from pathlib import Path

TOOLS = Path(__file__).resolve().parents[1] / "tools"
sys.path.insert(0, str(TOOLS))
import compare_motion as motion


class Comparison(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.runs = [Path(tmp.name) / f"{i}.csv" for i in range(6)]
        for path, count in zip(self.runs, [5, 6, 80, 3, 2, 1]):
            path.write_text("process_name,kind,classified,frames_seen,janky_frames,p95_span_ms\n"
                            f"launcher,app,100,100,{count},12.5\n"
                            "sf,display,500,500,1,10\n")

    def report(self):
        return motion.compare(self.runs[:3], self.runs[3:], "launcher", "app")

    def test_median_and_process_filter(self):
        self.assertIn("-4.00 pp", self.report())
        self.assertIn("+0.00 ms", self.report())

    def test_reject_incomplete_or_restarted_runs(self):
        path = self.runs[0]
        valid = path.read_text()
        for invalid in ["", valid.replace("100,100", "50,100"),
                        valid.replace("12.5", "nan"), valid.replace("launcher", "other"),
                        valid + valid.splitlines()[1]]:
            path.write_text(invalid)
            with self.assertRaises(ValueError):
                self.report()

    def test_duplicate_capture(self):
        self.runs[0] = self.runs[3]
        with self.assertRaises(ValueError):
            self.report()

    def test_sql_groups_layers_and_separates_display(self):
        # Fixture with one frame per process. The percentile of one sample is itself.
        db = sqlite3.connect(":memory:")
        self.addCleanup(db.close)
        db.create_function("PERCENTILE", 2, lambda value, percentile: value)
        db.executescript("""
            CREATE TABLE process(upid, name);
            INSERT INTO process VALUES (1,'launcher'),(2,'sf');
            CREATE TABLE actual_frame_timeline_slice(
                upid,surface_frame_token,display_frame_token,ts,dur,jank_type,present_type);
            INSERT INTO actual_frame_timeline_slice VALUES
                (1,7,5,100,10000000,'None','On-time Present'),
                (1,7,5,100,9000000,'Dropped Frame','Dropped Frame'),
                (1,7,5,100,8500000,'Dropped Frame','Dropped Frame'),
                (2,0,5,100,12000000,'None','Late Present'),
                (1,8,6,100,-1,'Late','Late Present');
        """)
        cursor = db.execute((TOOLS / "motion.sql").read_text())
        with self.runs[0].open("w", newline="") as stream:
            writer = csv.writer(stream)
            writer.writerow([col[0] for col in cursor.description])
            writer.writerows(cursor)
        with self.runs[0].open() as stream:
            results = {r["process_name"]: r for r in csv.DictReader(stream)}
        self.assertEqual(results["launcher"]["dropped_frames"], "1")
        self.assertEqual(results["sf"]["late_frames"], "1")
        self.assertEqual(results["sf"]["dropped_frames"], "0")
        self.assertEqual(motion.read_run(self.runs[0], "launcher", "app"), (100, 10, 1))
        self.assertEqual(motion.read_run(self.runs[0], "sf", "display"), (0, 12, 1))


if __name__ == "__main__":
    unittest.main()
