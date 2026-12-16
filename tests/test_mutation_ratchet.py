"""Black-box tests of mutation-ratchet.py: check and update against a baseline file."""
import os
import shutil
import tempfile
import unittest

from support import fixture, run_script

PRICE = "io.github.astrapi69.mutantenjagd.PriceCalculator | "
MATH_LINE = PRICE + "total | MathMutator | Replaced integer multiplication with division"
RETURN_LINE = (PRICE + "total | PrimitiveReturnsMutator | replaced int return with 0 for "
               "io/github/astrapi69/mutantenjagd/PriceCalculator::total")
NEW_LINES = [
    PRICE + "totalWithShipping | MathMutator | Replaced integer addition with subtraction",
    PRICE + "totalWithShipping | MathMutator | Replaced integer multiplication with division",
    PRICE + "totalWithShipping | PrimitiveReturnsMutator | replaced int return with 0 for "
            "io/github/astrapi69/mutantenjagd/PriceCalculator::totalWithShipping",
]
MUTATION = ("<mutation detected='%s' status='%s' numberOfTestsRun='1'><sourceFile>Twice.java</sourceFile>"
            "<mutatedClass>org.example.Twice</mutatedClass><mutatedMethod>limit</mutatedMethod>"
            "<methodDescription>(I)Z</methodDescription><lineNumber>%d</lineNumber>"
            "<mutator>org.pitest.mutationtest.engine.gregor.mutators.NegateConditionalsMutator</mutator>"
            "<indexes><index>5</index></indexes><blocks><block>0</block></blocks><killingTest/>"
            "<description>negated conditional</description></mutation>\n")
TWICE_LINE = "org.example.Twice | limit | NegateConditionalsMutator | negated conditional"
TOTALS = "org.example.Totals | "
LAMBDA_MUTATION = ("<mutation detected='%s' status='%s' numberOfTestsRun='1'><sourceFile>Totals.java</sourceFile>"
                   "<mutatedClass>org.example.Totals</mutatedClass><mutatedMethod>%s</mutatedMethod>"
                   "<methodDescription>(I)Z</methodDescription><lineNumber>13</lineNumber>"
                   "<mutator>org.pitest.mutationtest.engine.gregor.mutators.NegateConditionalsMutator</mutator>"
                   "<indexes><index>5</index></indexes><blocks><block>0</block></blocks><killingTest/>"
                   "<description>negated conditional</description></mutation>\n")
LAMBDA_HINT = ("ratchet: %d new and detected differ from a line of the file only in a lambda's number; "
               "javac renumbers lambdas when one is inserted or removed before others, or when javac "
               "moves from 23 to 24; see which lambdas were renamed before you rewrite the file")


def read(path):
    with open(path, encoding="utf-8") as handle:
        return handle.read()


def mutant_lines(path):
    return [line for line in read(path).split("\n") if line and not line.startswith("#")]


class MutationRatchetTest(unittest.TestCase):

    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.baseline = os.path.join(self.directory.name, "mutation-baseline.txt")
        shutil.copy(fixture("all-detected.baseline.txt"), self.baseline)

    def write(self, name, text):
        path = os.path.join(self.directory.name, name)
        with open(path, "w", encoding="utf-8") as handle:
            handle.write(text)
        return path

    def report_with_the_same_mutant_twice(self, first_detected, second_detected):
        def mutation(detected, line):
            return MUTATION % (("true", "KILLED", line) if detected else ("false", "SURVIVED", line))
        return self.write("twice.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<mutations partial=\"true\">\n"
                          + mutation(first_detected, 7) + mutation(second_detected, 9) + "</mutations>\n")

    def check(self, report, baseline=None, strictness="strict"):
        args = ["check", report, baseline or self.baseline]
        if strictness != "strict":
            args.append(strictness)
        return run_script("mutation-ratchet.py", *args)

    def update(self, report, baseline=None):
        return run_script("mutation-ratchet.py", "update", report, baseline or self.baseline)

    # check: the clean tree

    def test_check_passes_when_the_detected_mutants_are_the_lines_of_the_file(self):
        done = self.check(fixture("all-detected.xml"))

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual(
            "report: 15 of 15 mutants detected (100%)\n"
            "mutation-baseline.txt: 15 detected mutants\n"
            "ratchet: the detected mutants of the report are the lines of mutation-baseline.txt\n", done.stdout)

    def test_check_ignores_comment_lines_and_empty_lines_of_the_file(self):
        with open(self.baseline, "a", encoding="utf-8") as handle:
            handle.write("\n# a note of the team\n\n")

        done = self.check(fixture("all-detected.xml"))

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("mutation-baseline.txt: 15 detected mutants\n", done.stdout)

    # check: the violations

    def test_check_names_the_mutants_of_a_deleted_test_class_and_exits_with_1(self):
        done = self.check(fixture("test-class-deleted.xml"))

        self.assertEqual(1, done.returncode)
        self.assertIn("report: 13 of 15 mutants detected (87%)\n", done.stdout)
        self.assertIn("mutation-baseline.txt: 15 detected mutants\n", done.stdout)
        self.assertIn("no longer detected: " + MATH_LINE + "\n", done.stdout)
        self.assertIn("no longer detected: " + RETURN_LINE + "\n", done.stdout)
        self.assertEqual(2, done.stdout.count("no longer detected: "))
        self.assertIn("ratchet: 2 no longer detected, 0 gone from the report, 0 new and detected\n", done.stdout)
        self.assertNotIn("are the lines of", done.stdout)

    def test_check_names_the_mutant_of_a_weakened_test_and_exits_with_1(self):
        done = self.check(fixture("test-weakened.xml"))

        self.assertEqual(1, done.returncode)
        self.assertIn("report: 14 of 15 mutants detected (93%)\n", done.stdout)
        self.assertIn("no longer detected: " + MATH_LINE + "\n", done.stdout)
        self.assertEqual(1, done.stdout.count("no longer detected: "))
        self.assertIn("ratchet: 1 no longer detected, 0 gone from the report, 0 new and detected\n", done.stdout)

    def test_check_fails_on_new_detected_mutants_that_the_file_does_not_hold_yet(self):
        done = self.check(fixture("new-tested-code.xml"))

        self.assertEqual(1, done.returncode)
        self.assertIn("report: 18 of 18 mutants detected (100%)\n", done.stdout)
        for line in NEW_LINES:
            self.assertIn("new and detected, not in the file: " + line + "\n", done.stdout)
        self.assertEqual(3, done.stdout.count("new and detected, not in the file: "))
        self.assertIn("ratchet: 0 no longer detected, 0 gone from the report, 3 new and detected\n", done.stdout)
        self.assertIn("mutation-ratchet.py update", done.stdout)

    def test_check_tells_a_mutant_that_left_the_report_from_one_that_is_no_longer_detected(self):
        shutil.copy(fixture("new-tested-code.baseline.txt"), self.baseline)

        done = self.check(fixture("all-detected.xml"))

        self.assertEqual(1, done.returncode)
        for line in NEW_LINES:
            self.assertIn("gone from the report: " + line + "\n", done.stdout)
        self.assertEqual(3, done.stdout.count("gone from the report: "))
        self.assertNotIn("no longer detected: ", done.stdout)
        self.assertIn("ratchet: 0 no longer detected, 3 gone from the report, 0 new and detected\n", done.stdout)

    def test_lenient_check_succeeds_when_only_mutants_are_gone_from_the_report(self):
        done = self.check(fixture("all-detected.xml"),
                          fixture("new-tested-code.baseline.txt"), strictness="lenient")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("report: 15 of 15 mutants detected (100%)\n", done.stdout)
        self.assertIn("new-tested-code.baseline.txt: 18 detected mutants\n", done.stdout)
        for line in NEW_LINES:
            self.assertIn("gone from the report: " + line + "\n", done.stdout)
        self.assertEqual(3, done.stdout.count("gone from the report: "))
        self.assertNotIn("no longer detected: ", done.stdout)
        # the differences stand just above, so the summary must not say there are none
        self.assertNotIn("are the lines of", done.stdout)
        self.assertIn("ratchet: lenient: 0 no longer detected, 3 gone from the report, 0 new and detected; "
                      "only no longer detected fails the check\n", done.stdout)
        self.assertIn("mutation-ratchet.py update", done.stdout)

    def test_lenient_check_succeeds_when_only_new_mutants_are_detected(self):
        done = self.check(fixture("new-tested-code.xml"),
                          fixture("all-detected.baseline.txt"), strictness="lenient")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("report: 18 of 18 mutants detected (100%)\n", done.stdout)
        self.assertIn("all-detected.baseline.txt: 15 detected mutants\n", done.stdout)
        for line in NEW_LINES:
            self.assertIn("new and detected, not in the file: " + line + "\n", done.stdout)
        self.assertEqual(3, done.stdout.count("new and detected, not in the file: "))
        self.assertNotIn("no longer detected: ", done.stdout)
        self.assertNotIn("gone from the report: ", done.stdout)
        self.assertNotIn("are the lines of", done.stdout)
        self.assertIn("ratchet: lenient: 0 no longer detected, 0 gone from the report, 3 new and detected; "
                      "only no longer detected fails the check\n", done.stdout)
        self.assertIn("mutation-ratchet.py update", done.stdout)

    def test_lenient_check_fails_on_no_longer_detected(self):
        done = self.check(fixture("test-class-deleted.xml"),
                          fixture("all-detected.baseline.txt"), strictness="lenient")

        self.assertEqual(1, done.returncode)
        self.assertIn("report: 13 of 15 mutants detected (87%)\n", done.stdout)
        self.assertIn("all-detected.baseline.txt: 15 detected mutants\n", done.stdout)
        self.assertIn("no longer detected: " + MATH_LINE + "\n", done.stdout)
        self.assertIn("no longer detected: " + RETURN_LINE + "\n", done.stdout)
        self.assertEqual(2, done.stdout.count("no longer detected: "))
        self.assertIn("ratchet: lenient: 2 no longer detected, 0 gone from the report, 0 new and detected; "
                      "only no longer detected fails the check\n", done.stdout)
        self.assertIn("mutation-ratchet.py update", done.stdout)

    # check: lambdas that javac numbered anew (#77)

    def test_check_says_how_many_new_lines_differ_from_a_line_of_the_file_only_in_a_lambdas_number(self):
        done = self.check(fixture("lambda-renamed.xml"), fixture("lambda-renamed.baseline.txt"))

        self.assertEqual(1, done.returncode)
        self.assertIn("gone from the report: " + TOTALS + "lambda$total$0 | NegateConditionalsMutator | "
                      "negated conditional\n", done.stdout)
        self.assertIn("new and detected, not in the file: " + TOTALS + "lambda$total$1 | "
                      "BooleanTrueReturnValsMutator | replaced boolean return with true for "
                      "org/example/Totals::lambda$total$1\n", done.stdout)
        self.assertIn("ratchet: 0 no longer detected, 2 gone from the report, 3 new and detected\n"
                      + LAMBDA_HINT % 2 + "\n"
                      + "ratchet: if this is the intended state, rewrite the file and commit it: ", done.stdout)

    def test_lenient_check_says_it_too_and_still_succeeds(self):
        done = self.check(fixture("lambda-renamed.xml"), fixture("lambda-renamed.baseline.txt"),
                          strictness="lenient")

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("ratchet: lenient: 0 no longer detected, 2 gone from the report, 3 new and detected; "
                      "only no longer detected fails the check\n" + LAMBDA_HINT % 2 + "\n", done.stdout)

    def test_a_line_of_the_file_that_is_no_longer_detected_under_its_old_name_counts_too(self):
        # an inserted lambda took the old name, and its mutant of the same kind survives
        report = self.write("renamed.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<mutations>\n"
                            + LAMBDA_MUTATION % ("false", "SURVIVED", "lambda$total$0")
                            + LAMBDA_MUTATION % ("true", "KILLED", "lambda$total$1") + "</mutations>\n")
        baseline = self.write("renamed.txt", TOTALS + "lambda$total$0 | NegateConditionalsMutator | "
                              "negated conditional\n")

        for strictness in ("strict", "lenient"):
            done = self.check(report, baseline, strictness=strictness)

            self.assertEqual(1, done.returncode, strictness)
            self.assertIn("no longer detected: " + TOTALS + "lambda$total$0 | ", done.stdout)
            self.assertIn(LAMBDA_HINT % 1 + "\n", done.stdout)

    def test_the_number_of_a_serializable_lambda_counts_but_not_its_hash(self):
        def check(new_name):
            report = self.write("serializable.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<mutations>\n"
                                + LAMBDA_MUTATION % ("true", "KILLED", new_name) + "</mutations>\n")
            baseline = self.write("serializable.txt", TOTALS + "lambda$total$7d1a0c3e$0 | "
                                  "NegateConditionalsMutator | negated conditional\n")
            return self.check(report, baseline)

        self.assertIn(LAMBDA_HINT % 1 + "\n", check("lambda$total$7d1a0c3e$1").stdout)
        self.assertNotIn("a lambda's number", check("lambda$total$5b2f9e40$0").stdout)

    def test_check_says_nothing_of_lambdas_when_no_line_differs_only_in_a_lambdas_number(self):
        for report in ("new-tested-code.xml", "test-class-deleted.xml", "all-detected.xml"):
            done = self.check(fixture(report))

            self.assertNotIn("a lambda's number", done.stdout, report)
        renamed_method = self.check(fixture("lambda-renamed.xml"), self.write("other.txt", TOTALS
                                    + "lambda$sum$0 | NegateConditionalsMutator | negated conditional\n"))
        self.assertNotIn("a lambda's number", renamed_method.stdout)

    def test_check_counts_a_mutant_that_occurs_twice_twice(self):
        baseline = self.write("twice.txt", TWICE_LINE + "\n" + TWICE_LINE + "\n")

        both = self.check(self.report_with_the_same_mutant_twice(True, True), baseline)
        one = self.check(self.report_with_the_same_mutant_twice(True, False), baseline)

        self.assertEqual(0, both.returncode, both.stdout + both.stderr)
        self.assertIn("twice.txt: 2 detected mutants\n", both.stdout)
        self.assertEqual(1, one.returncode)
        self.assertIn("report: 1 of 2 mutants detected (50%)\n", one.stdout)
        self.assertEqual(1, one.stdout.count("no longer detected: " + TWICE_LINE + "\n"))
        self.assertIn("ratchet: 1 no longer detected, 0 gone from the report, 0 new and detected\n", one.stdout)

    def test_check_never_writes_the_file(self):
        before = read(self.baseline)

        self.check(fixture("test-class-deleted.xml"))
        self.check(fixture("new-tested-code.xml"))

        self.assertEqual(before, read(self.baseline))

    # check: fails closed without its basis

    def test_check_without_the_file_exits_with_2_and_says_how_to_make_it(self):
        done = self.check(fixture("all-detected.xml"), os.path.join(self.directory.name, "missing.txt"))

        self.assertEqual(2, done.returncode)
        self.assertIn("missing.txt", done.stderr)
        self.assertIn("mutation-ratchet.py update", done.stderr)
        self.assertNotIn("ratchet: the detected mutants", done.stdout)

    def test_check_without_the_report_exits_with_2(self):
        done = self.check(os.path.join(self.directory.name, "no-report.xml"))

        self.assertEqual(2, done.returncode)
        self.assertIn("no-report.xml", done.stderr)

    def test_a_report_without_mutants_exits_with_2_for_check_and_for_update(self):
        empty = self.write("empty.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<mutations partial=\"true\">\n</mutations>\n")
        before = read(self.baseline)

        checked = self.check(empty)
        updated = self.update(empty)

        self.assertEqual(2, checked.returncode)
        self.assertIn("no mutants", checked.stderr)
        self.assertEqual(2, updated.returncode)
        self.assertIn("no mutants", updated.stderr)
        self.assertEqual(before, read(self.baseline))

    def test_a_report_that_is_not_xml_exits_with_2(self):
        done = self.check(self.write("broken.xml", "<mutations><mutation"))

        self.assertEqual(2, done.returncode)
        self.assertIn("broken.xml", done.stderr)

    def test_a_report_that_declares_an_unknown_encoding(self):
        report = self.write("unknown.xml", "<?xml version=\"1.0\" encoding=\"no-such-codec\"?>\n<mutations/>\n")

        done = self.check(report)

        self.assertEqual(2, done.returncode)
        self.assertIn("cannot read the report " + report, done.stderr)
        self.assertNotIn("Traceback", done.stderr)
        self.assertNotIn("ratchet:", done.stdout)

    def test_a_report_that_declares_a_multi_byte_encoding(self):
        report = self.write("shift-jis.xml", "<?xml version=\"1.0\" encoding=\"Shift_JIS\"?>\n<mutations/>\n")

        done = self.check(report)

        self.assertEqual(2, done.returncode)
        self.assertIn("cannot read the report " + report, done.stderr)
        self.assertNotIn("Traceback", done.stderr)
        self.assertNotIn("ratchet:", done.stdout)

    def test_a_baseline_file_that_is_not_utf_8(self):
        with open(self.baseline, "wb") as handle:
            handle.write(b"\xff\n")

        done = self.check(fixture("all-detected.xml"))

        self.assertEqual(2, done.returncode)
        self.assertIn("cannot read the baseline file " + self.baseline, done.stderr)
        self.assertNotIn("Traceback", done.stderr)
        self.assertNotIn("ratchet:", done.stdout)

    # edge-case fixture matrix, shared across script, core and plugins

    def test_an_empty_report_exits_with_2_for_check_and_for_update(self):
        empty = fixture("empty.xml")
        before = read(self.baseline)

        checked = self.check(empty)
        updated = self.update(empty)

        self.assertEqual(2, checked.returncode)
        self.assertIn("no mutants", checked.stderr)
        self.assertEqual(2, updated.returncode)
        self.assertIn("no mutants", updated.stderr)
        self.assertEqual(before, read(self.baseline))

    def test_a_report_with_pipe_and_special_chars_in_description(self):
        baseline = self.write("pipe-chars.baseline.txt",
                              read(fixture("pipe-chars.baseline.txt")))

        done = self.check(fixture("pipe-chars.xml"), baseline)

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("ratchet: the detected mutants of the report are the lines of "
                      + "pipe-chars.baseline.txt\n", done.stdout)

    def test_a_report_with_duplicate_mutants(self):
        baseline = self.write("duplicate.baseline.txt",
                              read(fixture("duplicate.baseline.txt")))

        done = self.check(fixture("duplicate.xml"), baseline)

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("ratchet: the detected mutants of the report are the lines of "
                      + "duplicate.baseline.txt\n", done.stdout)

    def test_a_report_with_duplicate_mutants_but_one_missing_baseline_line(self):
        baseline = self.write("duplicate.baseline.txt",
                              "org.example.Twice | limit | NegateConditionalsMutator | "
                              "negated conditional\n")

        done = self.check(fixture("duplicate.xml"), baseline)

        self.assertEqual(1, done.returncode)
        self.assertIn("report: 2 of 2 mutants detected (100%)\n", done.stdout)
        self.assertIn("new and detected, not in the file: "
                      + "org.example.Twice | limit | NegateConditionalsMutator | "
                      + "negated conditional\n", done.stdout)

    def test_a_wrong_call_exits_with_2_and_prints_the_usage(self):
        for args in ((), ("check",), ("check", fixture("all-detected.xml")),
                     ("compare", fixture("all-detected.xml"), self.baseline),
                     (fixture("all-detected.xml"), fixture("test-weakened.xml"))):
            with self.subTest(args=args):
                done = run_script("mutation-ratchet.py", *args)

                self.assertEqual(2, done.returncode)
                self.assertIn("usage: mutation-ratchet.py check|update <mutations.xml> <baseline file>", done.stderr)

    # update

    def test_update_writes_one_sorted_line_per_detected_mutant_after_comment_lines(self):
        target = os.path.join(self.directory.name, "new-baseline.txt")

        done = self.update(fixture("all-detected.xml"), target)

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertEqual("report: 15 of 15 mutants detected (100%)\n"
                         "new-baseline.txt: written with 15 detected mutants\n", done.stdout)
        self.assertEqual(mutant_lines(fixture("all-detected.baseline.txt")), mutant_lines(target))
        self.assertTrue(read(target).startswith("# "))
        self.assertTrue(read(target).endswith("\n"))

    def test_update_leaves_out_the_mutants_that_are_not_detected(self):
        done = self.update(fixture("test-weakened.xml"))

        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("written with 14 detected mutants\n", done.stdout)
        expected = mutant_lines(fixture("all-detected.baseline.txt"))
        expected.remove(MATH_LINE)
        self.assertEqual(expected, mutant_lines(self.baseline))

    def test_update_writes_a_mutant_that_is_detected_twice_as_two_lines(self):
        target = os.path.join(self.directory.name, "twice.txt")

        self.update(self.report_with_the_same_mutant_twice(True, True), target)

        self.assertEqual([TWICE_LINE, TWICE_LINE], mutant_lines(target))

    def test_update_twice_writes_the_same_bytes_and_check_passes_after_it(self):
        self.update(fixture("new-tested-code.xml"))
        first = read(self.baseline)
        self.update(fixture("new-tested-code.xml"))

        self.assertEqual(first, read(self.baseline))
        self.assertEqual(mutant_lines(fixture("new-tested-code.baseline.txt")), mutant_lines(self.baseline))
        self.assertEqual(0, self.check(fixture("new-tested-code.xml")).returncode)
        self.assertEqual(1, self.check(fixture("all-detected.xml")).returncode)

    def test_update_ends_every_line_of_the_file_with_a_line_feed_on_every_platform(self):
        self.update(fixture("all-detected.xml"))

        with open(self.baseline, "rb") as handle:
            data = handle.read()
        self.assertEqual(25, data.count(b"\n"))
        self.assertNotIn(b"\r", data)
        self.assertTrue(data.endswith(b"\n"))

    def report_with_one_mutant(self, mutated_class, description):
        return self.write("one.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<mutations partial=\"true\">\n"
                          "<mutation detected=\"true\" status=\"KILLED\"><mutatedClass>%s</mutatedClass>"
                          "<mutatedMethod>limit</mutatedMethod><mutator>a.b.NegateConditionalsMutator</mutator>"
                          "<description>%s</description></mutation>\n</mutations>\n" % (mutated_class, description))

    # The line of a mutant has no white space at its ends, as the file is read: an empty first or
    # last field leaves no space of the separator there, and the check right after an update passes.

    def test_update_and_check_of_a_mutant_whose_last_field_is_empty(self):
        report = self.report_with_one_mutant("org.example.Twice", "")

        self.update(report)
        done = self.check(report)

        self.assertEqual(["org.example.Twice | limit | NegateConditionalsMutator |"], mutant_lines(self.baseline))
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("ratchet: the detected mutants of the report are the lines of mutation-baseline.txt\n",
                      done.stdout)

    def test_update_and_check_of_a_mutant_whose_first_field_is_empty(self):
        report = self.report_with_one_mutant("", "negated conditional")

        self.update(report)
        done = self.check(report)

        self.assertEqual(["| limit | NegateConditionalsMutator | negated conditional"], mutant_lines(self.baseline))
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertIn("ratchet: the detected mutants of the report are the lines of mutation-baseline.txt\n",
                      done.stdout)

    # the call that rewrites the file, as the messages and the file name it

    def test_a_failed_check_names_the_call_that_rewrites_the_file(self):
        done = self.check(fixture("test-weakened.xml"))

        self.assertIn("rewrite the file and commit it: mutation-ratchet.py update <mutations.xml> "
                      + self.baseline + "\n", done.stdout)
        self.assertNotIn(".github/scripts", done.stdout)

    def test_a_missing_file_names_the_call_that_makes_it(self):
        missing = os.path.join(self.directory.name, "missing.txt")

        done = self.check(fixture("all-detected.xml"), missing)

        self.assertIn("make it with: mutation-ratchet.py update <mutations.xml> " + missing, done.stderr)
        self.assertNotIn(".github/scripts", done.stderr)

    def test_the_written_file_names_the_check_and_the_call_that_rewrites_it(self):
        self.update(fixture("all-detected.xml"))
        header = [line for line in read(self.baseline).split("\n") if line.startswith("#")]

        self.assertIn("# mutation-ratchet (https://github.com/astrapi69/mutation-ratchet) fails when the detected "
                      "mutants of a run", header)
        self.assertIn("# mutation-ratchet.py update <mutations.xml> <this file>", header)
        self.assertFalse([line for line in header if ".github/scripts" in line or "Mutation testing" in line])


if __name__ == "__main__":
    unittest.main()
