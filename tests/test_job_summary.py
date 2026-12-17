"""Black-box tests of the job summary (#75): what mutation-ratchet.py appends to the file that
GITHUB_STEP_SUMMARY names, so that the changed mutants of a check show on the summary page of the
job and not only in the log of its step.
"""
import os
import shutil
import tempfile
import unittest

from support import fixture, run_script

PRICE = "`io.github.astrapi69.mutantenjagd.PriceCalculator`"
TABLE = ("| Change | Class | Method | Mutator | Description |\n"
         "| --- | --- | --- | --- | --- |\n")
NEW_ROWS = (
    "| %s | " + PRICE + " | `totalWithShipping` | `MathMutator` | `Replaced integer addition with subtraction` |\n"
    "| %s | " + PRICE + " | `totalWithShipping` | `MathMutator` | "
    "`Replaced integer multiplication with division` |\n"
    "| %s | " + PRICE + " | `totalWithShipping` | `PrimitiveReturnsMutator` | "
    "`replaced int return with 0 for io/github/astrapi69/mutantenjagd/PriceCalculator::totalWithShipping` |\n")
LAMBDA_HINT = ("2 new and detected differ from a line of the file only in a lambda's number; javac renumbers "
               "lambdas when one is inserted or removed before others, or when javac moves from 23 to 24; see "
               "which lambdas were renamed before you rewrite the file.\n")


def read(path):
    with open(path, encoding="utf-8", newline="") as handle:
        return handle.read()


def mutation(mutated_class, method, description):
    return ("<mutation detected='true' status='KILLED'><mutatedClass>%s</mutatedClass>"
            "<mutatedMethod>%s</mutatedMethod><mutator>a.b.NegateConditionalsMutator</mutator>"
            "<description>%s</description></mutation>\n" % (mutated_class, method, description))


class JobSummaryTest(unittest.TestCase):

    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.baseline = os.path.join(self.directory.name, "mutation-baseline.txt")
        shutil.copy(fixture("all-detected.baseline.txt"), self.baseline)
        self.summary = os.path.join(self.directory.name, "step-summary.md")

    def write(self, name, text):
        path = os.path.join(self.directory.name, name)
        with open(path, "w", encoding="utf-8") as handle:
            handle.write(text)
        return path

    def report(self, *mutations):
        return self.write("report.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<mutations>\n"
                          + "".join(mutations) + "</mutations>\n")

    def check(self, report, baseline=None, strictness="strict", summary=None):
        args = ["check", report, baseline or self.baseline]
        if strictness != "strict":
            args.append(strictness)
        return run_script("mutation-ratchet.py", *args, summary=self.summary if summary is None else summary)

    def rewrite(self, baseline=None):
        return ("If this is the intended state, rewrite the file and commit it: "
                "`mutation-ratchet.py update <mutations.xml> %s`.\n\n" % (baseline or self.baseline))

    # check

    def test_a_check_without_a_difference_writes_one_line(self):
        done = self.check(fixture("all-detected.xml"))

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual("### Mutation ratchet: check, strict\n\n"
                         "15 of 15 mutants detected (100%). No difference: the detected mutants of the report "
                         "are the lines of `mutation-baseline.txt`.\n\n", read(self.summary))

    def test_a_failed_check_writes_a_table_of_the_changed_mutants(self):
        done = self.check(fixture("test-class-deleted.xml"))

        self.assertEqual(1, done.returncode)
        self.assertEqual("### Mutation ratchet: check, strict\n\n"
                         "13 of 15 mutants detected (87%). 2 no longer detected, 0 gone from the report, "
                         "0 new and detected.\n\n"
                         + TABLE
                         + "| no longer detected | " + PRICE + " | `total` | `MathMutator` | "
                         "`Replaced integer multiplication with division` |\n"
                         "| no longer detected | " + PRICE + " | `total` | `PrimitiveReturnsMutator` | "
                         "`replaced int return with 0 for io/github/astrapi69/mutantenjagd/PriceCalculator::total` |\n"
                         "\n" + self.rewrite(), read(self.summary))

    def test_the_rows_stand_in_the_order_of_the_log(self):
        shutil.copy(fixture("new-tested-code.baseline.txt"), self.baseline)

        self.check(fixture("test-weakened.xml"))

        self.assertEqual("### Mutation ratchet: check, strict\n\n"
                         "14 of 15 mutants detected (93%). 1 no longer detected, 3 gone from the report, "
                         "0 new and detected.\n\n"
                         + TABLE
                         + "| no longer detected | " + PRICE + " | `total` | `MathMutator` | "
                         "`Replaced integer multiplication with division` |\n"
                         + NEW_ROWS % (("gone from the report",) * 3)
                         + "\n" + self.rewrite(), read(self.summary))

    def test_a_lenient_check_marks_the_rows_that_do_not_fail_it_as_information(self):
        done = self.check(fixture("new-tested-code.xml"), strictness="lenient")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual("### Mutation ratchet: check, lenient\n\n"
                         "18 of 18 mutants detected (100%). 0 no longer detected, 0 gone from the report, "
                         "3 new and detected; only no longer detected fails the check.\n\n"
                         + TABLE
                         + NEW_ROWS % (("new and detected (information)",) * 3)
                         + "\n" + self.rewrite(), read(self.summary))

    def test_a_lenient_check_does_not_mark_a_mutant_that_is_no_longer_detected(self):
        shutil.copy(fixture("new-tested-code.baseline.txt"), self.baseline)

        done = self.check(fixture("test-weakened.xml"), strictness="lenient")

        self.assertEqual(1, done.returncode)
        self.assertIn("| no longer detected | " + PRICE + " | `total` | `MathMutator` | ", read(self.summary))
        self.assertIn(NEW_ROWS % (("gone from the report (information)",) * 3), read(self.summary))

    def test_a_check_says_how_many_lines_differ_only_in_a_lambdas_number(self):
        self.check(fixture("lambda-renamed.xml"), fixture("lambda-renamed.baseline.txt"))

        self.assertIn("4 of 4 mutants detected (100%). 0 no longer detected, 2 gone from the report, "
                      "3 new and detected.\n\n" + LAMBDA_HINT + "\n" + TABLE, read(self.summary))
        self.assertIn("| gone from the report | `org.example.Totals` | `lambda$total$0` | `NegateConditionalsMutator` "
                      "| `negated conditional` |\n", read(self.summary))

    def test_a_pipe_in_a_cell_is_escaped(self):
        self.check(fixture("pipe-chars.xml"), self.write("empty.txt", "# no mutant yet\n"))

        self.assertIn("| new and detected | `org.example.Twice` | `limit` | `NegateConditionalsMutator` | "
                      "`pipe \\| in description` |\n"
                      "| new and detected | `org.example.Twice` | `limit` | `NegateConditionalsMutator` | "
                      "`special & < > symbols` |\n", read(self.summary))

    def test_a_backtick_in_a_cell_gets_a_longer_fence_and_an_empty_field_an_empty_cell(self):
        report = self.report(mutation("org.example.Quote", "limit", "a `b` c"),
                             mutation("org.example.Quote", "m", "`one` and ``two``"),
                             mutation("", "limit", "negated conditional"))

        self.check(report, self.write("empty.txt", "# no mutant yet\n"))

        # sorted by code point, as the log: a line without a class starts with "|", after the letters
        self.assertIn(TABLE
                      + "| new and detected | `org.example.Quote` | `limit` | `NegateConditionalsMutator` | "
                      "``a `b` c`` |\n"
                      "| new and detected | `org.example.Quote` | `m` | `NegateConditionalsMutator` | "
                      "``` `one` and ``two`` ``` |\n"
                      "| new and detected |  | `limit` | `NegateConditionalsMutator` | `negated conditional` |\n\n",
                      read(self.summary))

    def test_a_line_of_the_file_with_fewer_fields_gets_empty_cells(self):
        report = self.report(mutation("org.example.Quote", "limit", "negated conditional"))

        self.check(report, self.write("odd.txt", "org.example.Quote | limit | NegateConditionalsMutator | "
                                      "negated conditional\nno fields at all\n"))

        self.assertIn(TABLE + "| gone from the report | `no fields at all` |  |  |  |\n\n", read(self.summary))

    def test_the_table_ends_after_200_rows_and_says_how_many_more_the_log_holds(self):
        def report_of(count):
            return self.report(*(mutation("org.example.C%03d" % number, "m", "d") for number in range(count)))
        empty = self.write("empty.txt", "# no mutant yet\n")

        self.check(report_of(200), empty)
        all_rows = read(self.summary)
        os.remove(self.summary)
        self.check(report_of(201), empty)
        capped = read(self.summary)

        self.assertEqual(200, all_rows.count("| new and detected | "))
        self.assertNotIn("more, see the step log", all_rows)
        self.assertEqual(200, capped.count("| new and detected | "))
        self.assertIn("| new and detected | `org.example.C199` | `m` | `NegateConditionalsMutator` | `d` |\n\n"
                      "and 1 more, see the step log.\n\n" + self.rewrite(empty), capped)
        self.assertNotIn("org.example.C200", capped)

    def test_a_check_appends_to_what_the_file_holds(self):
        # with line feeds on every platform, as the script appends them
        with open(self.summary, "w", encoding="utf-8", newline="\n") as handle:
            handle.write("## Before\n\n")

        self.check(fixture("all-detected.xml"))

        self.assertTrue(read(self.summary).startswith("## Before\n\n### Mutation ratchet: check, strict\n\n"))

    def test_the_log_is_the_same_with_and_without_the_summary(self):
        for report in ("all-detected.xml", "test-class-deleted.xml", "new-tested-code.xml"):
            with self.subTest(report=report):
                plain = run_script("mutation-ratchet.py", "check", fixture(report), self.baseline)
                summarised = self.check(fixture(report))

                self.assertEqual(plain.returncode, summarised.returncode)
                self.assertEqual(plain.stdout, summarised.stdout)
                self.assertEqual(plain.stderr, summarised.stderr)

    def test_an_empty_variable_writes_no_summary(self):
        done = self.check(fixture("test-class-deleted.xml"), summary="")

        self.assertEqual(1, done.returncode)
        self.assertEqual("", done.stderr)

    def test_a_summary_that_cannot_be_written_leaves_the_result_as_it_is(self):
        for report, exit_code in (("all-detected.xml", 0), ("test-class-deleted.xml", 1)):
            with self.subTest(report=report):
                done = self.check(fixture(report), summary=self.directory.name)

                self.assertEqual(exit_code, done.returncode, done.stdout + done.stderr)
                self.assertIn("cannot write the job summary " + self.directory.name + ": ", done.stderr)
                self.assertNotIn("Traceback", done.stderr)

    def test_a_check_that_cannot_work_writes_no_summary(self):
        done = self.check(fixture("all-detected.xml"), os.path.join(self.directory.name, "missing.txt"))

        self.assertEqual(2, done.returncode)
        self.assertFalse(os.path.exists(self.summary))

    # update

    def test_update_writes_one_line_with_the_number_of_lines_written(self):
        target = os.path.join(self.directory.name, "new-baseline.txt")

        done = run_script("mutation-ratchet.py", "update", fixture("new-tested-code.xml"), target,
                          summary=self.summary)

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual("### Mutation ratchet: update\n\n"
                         "18 of 18 mutants detected (100%). `new-baseline.txt` written with 18 detected mutants.\n\n",
                         read(self.summary))


if __name__ == "__main__":
    unittest.main()
