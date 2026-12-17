/**
 * The MIT License
 *
 * Copyright (C) 2026 Asterios Raptis
 *
 * Permission is hereby granted, free of charge, to any person obtaining
 * a copy of this software and associated documentation files (the
 * "Software"), to deal in the Software without restriction, including
 * without limitation the rights to use, copy, modify, merge, publish,
 * distribute, sublicense, and/or sell copies of the Software, and to
 * permit persons to whom the Software is furnished to do so, subject to
 * the following conditions:
 *
 * The above copyright notice and this permission notice shall be
 * included in all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND,
 * EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF
 * MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
 * NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE
 * LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION
 * OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package io.github.astrapi69.mutation.ratchet;

import static io.github.astrapi69.mutation.ratchet.Scripted.fixture;
import static io.github.astrapi69.mutation.ratchet.Scripted.mutantLines;
import static io.github.astrapi69.mutation.ratchet.Scripted.read;
import static io.github.astrapi69.mutation.ratchet.Scripted.write;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import io.github.astrapi69.mutation.ratchet.Scripted.Done;

/**
 * The tests of the script, one for one, against the core: check and update against a baseline file,
 * with the reports of the companion project as fixtures
 */
class MutationRatchetTest
{

	static final String PRICE = "io.github.astrapi69.mutantenjagd.PriceCalculator | ";
	static final String MATH_LINE = PRICE
		+ "total | MathMutator | Replaced integer multiplication with division";
	static final String RETURN_LINE = PRICE
		+ "total | PrimitiveReturnsMutator | replaced int return with 0 for "
		+ "io/github/astrapi69/mutantenjagd/PriceCalculator::total";
	static final List<String> NEW_LINES = List.of(
		PRICE + "totalWithShipping | MathMutator | Replaced integer addition with subtraction",
		PRICE + "totalWithShipping | MathMutator | Replaced integer multiplication with division",
		PRICE + "totalWithShipping | PrimitiveReturnsMutator | replaced int return with 0 for "
			+ "io/github/astrapi69/mutantenjagd/PriceCalculator::totalWithShipping");
	static final String TWICE_LINE = "org.example.Twice | limit | NegateConditionalsMutator | negated conditional";

	@TempDir
	Path directory;

	Path baseline;

	@BeforeEach
	void theFileOfTheCleanTree() throws IOException
	{
		baseline = directory.resolve("mutation-baseline.txt");
		Files.copy(fixture("all-detected.baseline.txt"), baseline);
	}

	Done check(Path report)
	{
		return Scripted.check(report, baseline);
	}

	Done update(Path report)
	{
		return Scripted.update(report, baseline);
	}

	static String mutation(boolean detected, int line)
	{
		return "<mutation detected='" + detected + "' status='" + (detected ? "KILLED" : "SURVIVED")
			+ "' numberOfTestsRun='1'><sourceFile>Twice.java</sourceFile>"
			+ "<mutatedClass>org.example.Twice</mutatedClass><mutatedMethod>limit</mutatedMethod>"
			+ "<methodDescription>(I)Z</methodDescription><lineNumber>" + line + "</lineNumber>"
			+ "<mutator>org.pitest.mutationtest.engine.gregor.mutators.NegateConditionalsMutator</mutator>"
			+ "<indexes><index>5</index></indexes><blocks><block>0</block></blocks><killingTest/>"
			+ "<description>negated conditional</description></mutation>\n";
	}

	Path reportWithTheSameMutantTwice(boolean firstDetected, boolean secondDetected)
	{
		return write(directory.resolve("twice.xml"),
			"<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<mutations partial=\"true\">\n"
				+ mutation(firstDetected, 7) + mutation(secondDetected, 9) + "</mutations>\n");
	}

	static int count(String text, String part)
	{
		int count = 0;
		for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + part.length()))
		{
			count++;
		}
		return count;
	}

	static void assertContains(String part, String text)
	{
		assertTrue(text.contains(part), () -> "expected <" + part + "> in <" + text + ">");
	}

	static void assertContainsNot(String part, String text)
	{
		assertFalse(text.contains(part), () -> "expected no <" + part + "> in <" + text + ">");
	}

	// check: the clean tree

	@Test
	void checkPassesWhenTheDetectedMutantsAreTheLinesOfTheFile()
	{
		Done done = check(fixture("all-detected.xml"));

		assertEquals(Outcome.OK, done.outcome(), done.stdout() + done.stderr());
		assertEquals(0, done.exitCode());
		assertEquals("report: 15 of 15 mutants detected (100%)\n"
			+ "mutation-baseline.txt: 15 detected mutants\n"
			+ "ratchet: the detected mutants of the report are the lines of mutation-baseline.txt\n",
			done.stdout());
		assertEquals("", done.stderr());
	}

	@Test
	void checkIgnoresCommentLinesAndEmptyLinesOfTheFile() throws IOException
	{
		Files.writeString(baseline, "\n# a note of the team\n\n", StandardOpenOption.APPEND);

		Done done = check(fixture("all-detected.xml"));

		assertEquals(Outcome.OK, done.outcome(), done.stdout() + done.stderr());
		assertContains("mutation-baseline.txt: 15 detected mutants\n", done.stdout());
	}

	// check: the violations

	@Test
	void checkNamesTheMutantsOfADeletedTestClassAndIsDifferent()
	{
		Done done = check(fixture("test-class-deleted.xml"));

		assertEquals(Outcome.DIFFERENT, done.outcome());
		assertEquals(1, done.exitCode());
		assertContains("report: 13 of 15 mutants detected (87%)\n", done.stdout());
		assertContains("mutation-baseline.txt: 15 detected mutants\n", done.stdout());
		assertContains("no longer detected: " + MATH_LINE + "\n", done.stdout());
		assertContains("no longer detected: " + RETURN_LINE + "\n", done.stdout());
		assertEquals(2, count(done.stdout(), "no longer detected: "));
		assertContains(
			"ratchet: 2 no longer detected, 0 gone from the report, 0 new and detected\n",
			done.stdout());
		assertContainsNot("are the lines of", done.stdout());
	}

	@Test
	void checkNamesTheMutantOfAWeakenedTestAndIsDifferent()
	{
		Done done = check(fixture("test-weakened.xml"));

		assertEquals(Outcome.DIFFERENT, done.outcome());
		assertContains("report: 14 of 15 mutants detected (93%)\n", done.stdout());
		assertContains("no longer detected: " + MATH_LINE + "\n", done.stdout());
		assertEquals(1, count(done.stdout(), "no longer detected: "));
		assertContains(
			"ratchet: 1 no longer detected, 0 gone from the report, 0 new and detected\n",
			done.stdout());
	}

	@Test
	void checkFailsOnNewDetectedMutantsThatTheFileDoesNotHoldYet()
	{
		Done done = check(fixture("new-tested-code.xml"));

		assertEquals(Outcome.DIFFERENT, done.outcome());
		assertContains("report: 18 of 18 mutants detected (100%)\n", done.stdout());
		for (String line : NEW_LINES)
		{
			assertContains("new and detected, not in the file: " + line + "\n", done.stdout());
		}
		assertEquals(3, count(done.stdout(), "new and detected, not in the file: "));
		assertContains(
			"ratchet: 0 no longer detected, 0 gone from the report, 3 new and detected\n",
			done.stdout());
		assertContains("mutation-ratchet.py update", done.stdout());
	}

	@Test
	void checkTellsAMutantThatLeftTheReportFromOneThatIsNoLongerDetected() throws IOException
	{
		Files.copy(fixture("new-tested-code.baseline.txt"), baseline,
			StandardCopyOption.REPLACE_EXISTING);

		Done done = check(fixture("all-detected.xml"));

		assertEquals(Outcome.DIFFERENT, done.outcome());
		for (String line : NEW_LINES)
		{
			assertContains("gone from the report: " + line + "\n", done.stdout());
		}
		assertEquals(3, count(done.stdout(), "gone from the report: "));
		assertContainsNot("no longer detected: ", done.stdout());
		assertContains(
			"ratchet: 0 no longer detected, 3 gone from the report, 0 new and detected\n",
			done.stdout());
	}

	@Test
	void checkCountsAMutantThatOccursTwiceTwice()
	{
		Path twice = write(directory.resolve("twice.txt"), TWICE_LINE + "\n" + TWICE_LINE + "\n");

		Done both = Scripted.check(reportWithTheSameMutantTwice(true, true), twice);
		Done one = Scripted.check(reportWithTheSameMutantTwice(true, false), twice);

		assertEquals(Outcome.OK, both.outcome(), both.stdout() + both.stderr());
		assertContains("twice.txt: 2 detected mutants\n", both.stdout());
		assertEquals(Outcome.DIFFERENT, one.outcome());
		assertContains("report: 1 of 2 mutants detected (50%)\n", one.stdout());
		assertEquals(1, count(one.stdout(), "no longer detected: " + TWICE_LINE + "\n"));
		assertContains(
			"ratchet: 1 no longer detected, 0 gone from the report, 0 new and detected\n",
			one.stdout());
	}

	@Test
	void thePercentageOfAHalfIsRoundedToTheEvenNumber()
	{
		String detected = mutation(true, 7);
		String not = mutation(false, 9);
		Path oneOfEight = write(directory.resolve("one-of-eight.xml"),
			"<mutations>" + detected + not + not + not + not + not + not + not + "</mutations>");
		Path threeOfEight = write(directory.resolve("three-of-eight.xml"), "<mutations>" + detected
			+ detected + detected + not + not + not + not + not + "</mutations>");

		assertContains("report: 1 of 8 mutants detected (12%)\n", check(oneOfEight).stdout());
		assertContains("report: 3 of 8 mutants detected (38%)\n", check(threeOfEight).stdout());
	}

	@Test
	void whiteSpaceInAFieldOfTheReportIsOneSpaceInTheLine()
	{
		Path report = write(directory.resolve("spaces.xml"),
			"<mutations><mutation detected=\"true\">"
				+ "<mutatedClass>\n\t org.example.Twice\u00a0</mutatedClass>"
				+ "<mutatedMethod>limit</mutatedMethod>"
				+ "<mutator> a.b.NegateConditionalsMutator\n</mutator>"
				+ "<description>negated\u00a0\u2007\n \u0085conditional\u3000</description>"
				+ "</mutation></mutations>");
		Path target = directory.resolve("spaces.txt");

		Scripted.update(report, target);

		assertEquals(List.of(TWICE_LINE), mutantLines(target));
	}

	@Test
	void checkNeverWritesTheFile()
	{
		String before = read(baseline);

		check(fixture("test-class-deleted.xml"));
		check(fixture("new-tested-code.xml"));

		assertEquals(before, read(baseline));
	}

	// check: lenient strictness

	static Stream<Arguments> lenientCases()
	{
		return Stream.of(Arguments.of("succeeds when only mutants are gone from the report",
			fixture("all-detected.xml"), fixture("new-tested-code.baseline.txt"), Outcome.OK, 0,
			"report: 15 of 15 mutants detected (100%)\n",
			"new-tested-code.baseline.txt: 18 detected mutants\n",
			List.of("gone from the report: "), List.of("no longer detected: "),
			"ratchet: lenient: 0 no longer detected, 3 gone from the report, 0 new and detected;"
				+ " only no longer detected fails the check\n"),
			Arguments.of("succeeds when only new mutants are detected",
				fixture("new-tested-code.xml"), fixture("all-detected.baseline.txt"), Outcome.OK, 0,
				"report: 18 of 18 mutants detected (100%)\n",
				"all-detected.baseline.txt: 15 detected mutants\n",
				List.of("new and detected, not in the file: "),
				List.of("no longer detected: ", "gone from the report: "),
				"ratchet: lenient: 0 no longer detected, 0 gone from the report, 3 new and detected;"
					+ " only no longer detected fails the check\n"),
			Arguments.of("fails on no longer detected even when lenient",
				fixture("test-class-deleted.xml"), fixture("all-detected.baseline.txt"),
				Outcome.DIFFERENT, 1, "report: 13 of 15 mutants detected (87%)\n",
				"all-detected.baseline.txt: 15 detected mutants\n", List.of("no longer detected: "),
				List.of("gone from the report: "),
				"ratchet: lenient: 2 no longer detected, 0 gone from the report, 0 new and detected;"
					+ " only no longer detected fails the check\n"));
	}

	@ParameterizedTest(name = "lenient: {0}")
	@MethodSource("lenientCases")
	void lenientCheckBehavesAsExpected(String name, Path report, Path baseline,
		Outcome expectedOutcome, int expectedExitCode, String reportLine, String baselineLine,
		List<String> contains, List<String> containsNot, String summary)
	{
		Done done = Scripted.check(report, baseline, Strictness.LENIENT);

		assertEquals(expectedOutcome, done.outcome(), done.stdout() + done.stderr());
		assertEquals(expectedExitCode, done.exitCode());
		assertContains(reportLine, done.stdout());
		assertContains(baselineLine, done.stdout());
		for (String part : contains)
		{
			assertContains(part, done.stdout());
		}
		for (String part : containsNot)
		{
			assertContainsNot(part, done.stdout());
		}
		// every case has differences, which stand just above the summary: it must not say there
		// are none, whether the check fails or not
		assertContainsNot("are the lines of", done.stdout());
		assertContains(summary, done.stdout());
		assertContains("ratchet: if this is the intended state, rewrite the file and commit it: ",
			done.stdout());
	}

	// check: fails closed without its basis

	@Test
	void checkWithoutTheFileCannotWorkAndSaysHowToMakeIt()
	{
		Path missing = directory.resolve("missing.txt");

		Done done = Scripted.check(fixture("all-detected.xml"), missing);

		assertEquals(Outcome.CANNOT_WORK, done.outcome());
		assertEquals(2, done.exitCode());
		assertEquals(
			"cannot read the baseline file " + missing + ": no such file or directory\n"
				+ "make it with: mutation-ratchet.py update <mutations.xml> " + missing + "\n",
			done.stderr());
		assertEquals("report: 15 of 15 mutants detected (100%)\n", done.stdout());
		assertContainsNot("ratchet: the detected mutants", done.stdout());
	}

	@Test
	void checkWithoutTheReportCannotWork()
	{
		Path report = directory.resolve("no-report.xml");

		Done done = check(report);

		assertEquals(Outcome.CANNOT_WORK, done.outcome());
		assertEquals("cannot read the report " + report + ": no such file or directory\n",
			done.stderr());
		assertEquals("", done.stdout());
	}

	static Stream<Arguments> cannotWorkReportCases()
	{
		return Stream.of(
			Arguments.of("a report that is not XML", "<mutations><mutation",
				"cannot read the report "),
			Arguments.of("a report that declares an unknown encoding",
				"<?xml version=\"1.0\" encoding=\"no-such-codec\"?>\n<mutations/>\n",
				"cannot read the report "),
			Arguments.of("a report with a document type declaration",
				"<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
					+ "<!DOCTYPE mutations [<!ENTITY name \"org.example.Twice\">]>\n"
					+ "<mutations>\n<mutation detected='true'><mutatedClass>&name;</mutatedClass>"
					+ "<mutatedMethod>limit</mutatedMethod>"
					+ "<mutator>a.NegateConditionalsMutator</mutator>"
					+ "<description>negated conditional</description></mutation>\n"
					+ "</mutations>\n",
				"cannot read the report "));
	}

	@ParameterizedTest(name = "cannot work: {0}")
	@MethodSource("cannotWorkReportCases")
	void aReportThatCannotBeReadCannotWork(String name, String reportContent,
		String stderrStartsWith) throws IOException
	{
		Path report = write(directory.resolve(name.replace(' ', '-') + ".xml"), reportContent);

		Done done = check(report);

		assertEquals(Outcome.CANNOT_WORK, done.outcome());
		assertTrue(done.stderr().startsWith(stderrStartsWith + report + ": "), done.stderr());
		assertEquals("", done.stdout());
		assertContainsNot("ratchet:", done.stdout());
	}

	@Test
	void aBaselineFileThatIsNotUtf8CannotWork() throws IOException
	{
		Files.write(baseline, new byte[] { (byte)0xff, '\n' });

		Done done = check(fixture("all-detected.xml"));

		assertEquals(Outcome.CANNOT_WORK, done.outcome());
		assertEquals(
			"cannot read the baseline file " + baseline + ": not UTF-8\n"
				+ "make it with: mutation-ratchet.py update <mutations.xml> " + baseline + "\n",
			done.stderr());
		assertContainsNot("ratchet:", done.stdout());
	}

	// edge-case fixture matrix, shared across script, core and plugins

	@Test
	void anEmptyReportCannotWorkForCheckAndForUpdate()
	{
		Path empty = fixture("empty.xml");
		String before = read(baseline);

		Done checked = check(empty);
		Done updated = update(empty);

		assertEquals(Outcome.CANNOT_WORK, checked.outcome());
		assertEquals("the report " + empty + " holds no mutants: nothing to compare\n",
			checked.stderr());
		assertEquals(Outcome.CANNOT_WORK, updated.outcome());
		assertEquals("the report " + empty + " holds no mutants: nothing to compare\n",
			updated.stderr());
		assertEquals(before, read(baseline));
	}

	@Test
	void aReportWithPipeAndSpecialCharsInDescriptionPassesWithMatchingBaseline()
	{
		Path pipeBaseline = fixture("pipe-chars.baseline.txt");

		Done done = Scripted.check(fixture("pipe-chars.xml"), pipeBaseline);

		assertEquals(Outcome.OK, done.outcome(), done.stdout() + done.stderr());
		assertEquals(0, done.exitCode());
		assertContains("report: 2 of 2 mutants detected (100%)\n", done.stdout());
		assertContains("ratchet: the detected mutants of the report are the lines of "
			+ pipeBaseline.getFileName() + "\n", done.stdout());
	}

	@Test
	void aReportWithDuplicateMutantsPassesWithMatchingBaseline()
	{
		Path dupBaseline = fixture("duplicate.baseline.txt");

		Done done = Scripted.check(fixture("duplicate.xml"), dupBaseline);

		assertEquals(Outcome.OK, done.outcome(), done.stdout() + done.stderr());
		assertEquals(0, done.exitCode());
		assertContains("report: 2 of 2 mutants detected (100%)\n", done.stdout());
		assertContains("ratchet: the detected mutants of the report are the lines of "
			+ dupBaseline.getFileName() + "\n", done.stdout());
	}

	@Test
	void aReportWithDuplicateMutantsFailsWhenOneBaselineLineIsMissing()
	{
		Path partialBaseline = write(directory.resolve("partial-duplicate.txt"),
			"org.example.Twice | limit | NegateConditionalsMutator | negated conditional\n");

		Done done = Scripted.check(fixture("duplicate.xml"), partialBaseline);

		assertEquals(Outcome.DIFFERENT, done.outcome());
		assertEquals(1, done.exitCode());
		assertContains("report: 2 of 2 mutants detected (100%)\n", done.stdout());
		assertContains(
			"new and detected, not in the file: "
				+ "org.example.Twice | limit | NegateConditionalsMutator | negated conditional\n",
			done.stdout());
		assertContains(
			"ratchet: 0 no longer detected, 0 gone from the report, " + "1 new and detected\n",
			done.stdout());
	}

	// check: lambdas that javac numbered anew (#77)

	static final String LAMBDA_HINT = "ratchet: %d new and detected differ from a line of the file "
		+ "only in a lambda's number; javac renumbers lambdas when one is inserted or removed "
		+ "before others, or when javac moves from 23 to 24; see which lambdas were renamed before "
		+ "you rewrite the file\n";

	@Test
	void aCheckSaysHowManyNewLinesDifferFromALineOfTheFileOnlyInALambdasNumber()
	{
		Done done = Scripted.check(fixture("lambda-renamed.xml"),
			fixture("lambda-renamed.baseline.txt"));

		assertEquals(Outcome.DIFFERENT, done.outcome());
		assertContains(
			"ratchet: 0 no longer detected, 2 gone from the report, 3 new and detected\n"
				+ LAMBDA_HINT.formatted(2)
				+ "ratchet: if this is the intended state, rewrite the file and commit it: ",
			done.stdout());
	}

	@Test
	void aLenientCheckSaysItTooAndStillPasses()
	{
		Done done = Scripted.check(fixture("lambda-renamed.xml"),
			fixture("lambda-renamed.baseline.txt"), Strictness.LENIENT);

		assertEquals(Outcome.OK, done.outcome(), done.stdout() + done.stderr());
		assertContains("ratchet: lenient: 0 no longer detected, 2 gone from the report, "
			+ "3 new and detected; only no longer detected fails the check\n"
			+ LAMBDA_HINT.formatted(2), done.stdout());
	}

	@Test
	void aCheckSaysNothingOfLambdasWhenNoLineDiffersOnlyInALambdasNumber()
	{
		Done done = Scripted.check(fixture("new-tested-code.xml"),
			fixture("all-detected.baseline.txt"));

		assertEquals(Outcome.DIFFERENT, done.outcome());
		assertFalse(done.stdout().contains("a lambda's number"), done.stdout());
	}

	// update

	@Test
	void updateWritesOneSortedLinePerDetectedMutantAfterCommentLines()
	{
		Path target = directory.resolve("new-baseline.txt");

		Done done = Scripted.update(fixture("all-detected.xml"), target);

		assertEquals(Outcome.OK, done.outcome(), done.stdout() + done.stderr());
		assertEquals("report: 15 of 15 mutants detected (100%)\n"
			+ "new-baseline.txt: written with 15 detected mutants\n", done.stdout());
		assertEquals(mutantLines(fixture("all-detected.baseline.txt")), mutantLines(target));
		assertTrue(read(target).startsWith("# "));
		assertTrue(read(target).endsWith("\n"));
	}

	@Test
	void updateLeavesOutTheMutantsThatAreNotDetected()
	{
		Done done = update(fixture("test-weakened.xml"));

		assertEquals(Outcome.OK, done.outcome(), done.stdout() + done.stderr());
		assertContains("written with 14 detected mutants\n", done.stdout());
		List<String> expected = new ArrayList<>(mutantLines(fixture("all-detected.baseline.txt")));
		assertTrue(expected.remove(MATH_LINE));
		assertEquals(expected, mutantLines(baseline));
	}

	@Test
	void updateWritesAMutantThatIsDetectedTwiceAsTwoLines()
	{
		Path target = directory.resolve("twice.txt");

		Scripted.update(reportWithTheSameMutantTwice(true, true), target);

		assertEquals(List.of(TWICE_LINE, TWICE_LINE), mutantLines(target));
	}

	@Test
	void updateTwiceWritesTheSameBytesAndCheckPassesAfterIt()
	{
		update(fixture("new-tested-code.xml"));
		String first = read(baseline);
		update(fixture("new-tested-code.xml"));

		assertEquals(first, read(baseline));
		assertEquals(mutantLines(fixture("new-tested-code.baseline.txt")), mutantLines(baseline));
		assertEquals(Outcome.OK, check(fixture("new-tested-code.xml")).outcome());
		assertEquals(Outcome.DIFFERENT, check(fixture("all-detected.xml")).outcome());
	}

	Path reportWithOneMutant(String mutatedClass, String description)
	{
		return write(directory.resolve("one.xml"),
			"<mutations><mutation detected=\"true\"><mutatedClass>" + mutatedClass
				+ "</mutatedClass><mutatedMethod>limit</mutatedMethod>"
				+ "<mutator>a.b.NegateConditionalsMutator</mutator><description>" + description
				+ "</description></mutation></mutations>");
	}

	// The line of a mutant has no white space at its ends, as the file is read: an empty first or
	// last field leaves no space of the separator there, and the check right after an update
	// passes.

	@Test
	void updateAndCheckOfAMutantWhoseLastFieldIsEmpty()
	{
		Path report = reportWithOneMutant("org.example.Twice", "");

		update(report);
		Done done = check(report);

		assertEquals(List.of("org.example.Twice | limit | NegateConditionalsMutator |"),
			mutantLines(baseline));
		assertEquals(Outcome.OK, done.outcome());
		assertContains(
			"ratchet: the detected mutants of the report are the lines of mutation-baseline.txt\n",
			done.stdout());
	}

	@Test
	void updateAndCheckOfAMutantWhoseFirstFieldIsEmpty()
	{
		Path report = reportWithOneMutant("", "negated conditional");

		update(report);
		Done done = check(report);

		assertEquals(List.of("| limit | NegateConditionalsMutator | negated conditional"),
			mutantLines(baseline));
		assertEquals(Outcome.OK, done.outcome());
		assertContains(
			"ratchet: the detected mutants of the report are the lines of mutation-baseline.txt\n",
			done.stdout());
	}

	@Test
	void updateThatCannotWriteTheFileCannotWork()
	{
		Path target = directory.resolve("no-such-directory").resolve("mutation-baseline.txt");

		Done done = Scripted.update(fixture("all-detected.xml"), target);

		assertEquals(Outcome.CANNOT_WORK, done.outcome());
		assertEquals("cannot write the baseline file " + target + ": no such file or directory\n",
			done.stderr());
		assertEquals("report: 15 of 15 mutants detected (100%)\n", done.stdout());
	}

	// the call that rewrites the file, as the messages and the file name it

	@Test
	void aFailedCheckNamesTheCallThatRewritesTheFile()
	{
		Done done = check(fixture("test-weakened.xml"));

		assertTrue(
			done.stdout().endsWith("ratchet: if this is the intended state, rewrite the file "
				+ "and commit it: mutation-ratchet.py update <mutations.xml> " + baseline + "\n"),
			done.stdout());
	}

	@Test
	void theWrittenFileNamesTheCheckAndTheCallThatRewritesIt()
	{
		update(fixture("all-detected.xml"));

		assertTrue(read(baseline)
			.startsWith("# The detected mutants of the last accepted PIT run, one per line:\n"
				+ "# class | method | mutator | description\n"
				+ "# mutation-ratchet (https://github.com/astrapi69/mutation-ratchet) fails when the "
				+ "detected mutants of a run\n"
				+ "# are not these lines. Do not edit by hand. Rewrite with:\n"
				+ "# mutation-ratchet.py update <mutations.xml> <this file>\n"
				+ "# io.github.astrapi69.mutantenjagd.AgeCheck\n"
				+ "io.github.astrapi69.mutantenjagd.AgeCheck | "),
			read(baseline));
	}

	// the job summary (#75): the script's tests of it are in tests/test_job_summary.py, and the
	// conformance tests hold the two summaries against each other

	Path summary()
	{
		return directory.resolve("step-summary.md");
	}

	@Test
	void aCheckWithoutADifferenceWritesOneLineToTheJobSummary()
	{
		Done done = Scripted.check(fixture("all-detected.xml"), baseline, Strictness.STRICT,
			summary());

		assertEquals(Outcome.OK, done.outcome());
		assertEquals("### Mutation ratchet: check, strict\n\n"
			+ "15 of 15 mutants detected (100%). No difference: the detected mutants of the report "
			+ "are the lines of `mutation-baseline.txt`.\n\n", read(summary()));
	}

	@Test
	void aFailedCheckWritesATableOfTheChangedMutantsToTheJobSummary()
	{
		Done done = Scripted.check(fixture("test-class-deleted.xml"), baseline, Strictness.STRICT,
			summary());

		assertEquals(Outcome.DIFFERENT, done.outcome());
		assertEquals("### Mutation ratchet: check, strict\n\n"
			+ "13 of 15 mutants detected (87%). 2 no longer detected, 0 gone from the report, "
			+ "0 new and detected.\n\n" + "| Change | Class | Method | Mutator | Description |\n"
			+ "| --- | --- | --- | --- | --- |\n"
			+ "| no longer detected | `io.github.astrapi69.mutantenjagd.PriceCalculator` | `total` | "
			+ "`MathMutator` | `Replaced integer multiplication with division` |\n"
			+ "| no longer detected | `io.github.astrapi69.mutantenjagd.PriceCalculator` | `total` | "
			+ "`PrimitiveReturnsMutator` | `replaced int return with 0 for "
			+ "io/github/astrapi69/mutantenjagd/PriceCalculator::total` |\n\n"
			+ "If this is the intended state, rewrite the file and commit it: "
			+ "`mutation-ratchet.py update <mutations.xml> " + baseline + "`.\n\n",
			read(summary()));
	}

	@Test
	void aLenientCheckMarksTheRowsThatDoNotFailItAsInformation()
	{
		Done done = Scripted.check(fixture("new-tested-code.xml"), baseline, Strictness.LENIENT,
			summary());

		assertEquals(Outcome.OK, done.outcome());
		assertContains("### Mutation ratchet: check, lenient\n\n", read(summary()));
		assertContains("3 new and detected; only no longer detected fails the check.\n\n",
			read(summary()));
		assertEquals(3, count(read(summary()), "| new and detected (information) | "));
	}

	@Test
	void updateWritesOneLineWithTheNumberOfLinesWrittenToTheJobSummary()
	{
		Done done = Scripted.update(fixture("new-tested-code.xml"), baseline, summary());

		assertEquals(Outcome.OK, done.outcome());
		assertEquals("### Mutation ratchet: update\n\n18 of 18 mutants detected (100%). "
			+ "`mutation-baseline.txt` written with 18 detected mutants.\n\n", read(summary()));
	}

	@Test
	void theJobSummaryIsAppendedToWhatTheFileHolds()
	{
		write(summary(), "## Before\n\n");

		Scripted.check(fixture("all-detected.xml"), baseline, Strictness.STRICT, summary());
		Scripted.update(fixture("all-detected.xml"), baseline, summary());

		assertTrue(read(summary()).startsWith(
			"## Before\n\n### Mutation ratchet: check, strict\n\n15 of 15 "), read(summary()));
		assertTrue(
			read(summary()).endsWith(".\n\n### Mutation ratchet: update\n\n15 of 15 mutants "
				+ "detected (100%). `mutation-baseline.txt` written with 15 detected mutants.\n\n"),
			read(summary()));
	}

	@Test
	void aJobSummaryThatCannotBeWrittenLeavesTheOutcomeAndTheLogAsTheyAre()
	{
		Done clean = Scripted.check(fixture("all-detected.xml"), baseline, Strictness.STRICT,
			directory);
		Done failed = Scripted.check(fixture("test-class-deleted.xml"), baseline, Strictness.STRICT,
			directory);

		assertEquals(Outcome.OK, clean.outcome());
		assertEquals(Outcome.DIFFERENT, failed.outcome());
		for (Done done : List.of(clean, failed))
		{
			assertTrue(done.stderr().startsWith("cannot write the job summary " + directory + ": "),
				done.stderr());
			assertEquals(1, count(done.stderr(), "\n"), done.stderr());
		}
		assertEquals(check(fixture("all-detected.xml")).stdout(), clean.stdout());
		assertEquals(check(fixture("test-class-deleted.xml")).stdout(), failed.stdout());
	}

	@Test
	void aCheckThatCannotWorkWritesNoJobSummary()
	{
		Done done = Scripted.check(fixture("all-detected.xml"), directory.resolve("missing.txt"),
			Strictness.STRICT, summary());

		assertEquals(Outcome.CANNOT_WORK, done.outcome());
		assertFalse(Files.exists(summary()));
	}

	@Test
	void withJobSummaryLeavesTheRatchetItIsCalledOnWithoutOne()
	{
		MutationRatchet ratchet = new MutationRatchet(path -> path, line -> {
		}, line -> {
		});

		MutationRatchet withSummary = ratchet.withJobSummary(summary());
		ratchet.check(fixture("all-detected.xml"), baseline);

		assertFalse(Files.exists(summary()));
		assertEquals(Outcome.OK, withSummary.check(fixture("all-detected.xml"), baseline));
		assertTrue(Files.exists(summary()));
	}

	@Test
	void withJobSummaryFromTakesTheFileThatGitHubActionsNames()
	{
		MutationRatchet ratchet = new MutationRatchet(path -> path, line -> {
		}, line -> {
		}).withJobSummaryFrom(Map.of("GITHUB_STEP_SUMMARY", summary().toString(), "OTHER", "x"));

		ratchet.check(fixture("all-detected.xml"), baseline);

		assertTrue(read(summary()).startsWith("### Mutation ratchet: check, strict\n\n"),
			read(summary()));
	}

	@Test
	void withJobSummaryFromWritesNoneWithoutTheVariableOrWithAnEmptyOne()
	{
		MutationRatchet ratchet = new MutationRatchet(path -> path, line -> {
		}, line -> {
		});

		assertSame(ratchet, ratchet.withJobSummaryFrom(Map.of()));
		assertSame(ratchet, ratchet.withJobSummaryFrom(Map.of("GITHUB_STEP_SUMMARY", "")));
	}

	// what a caller has to give

	@Test
	void theRatchetNeedsTheCallAndBothPlacesToPrintTo()
	{
		assertThrows(NullPointerException.class, () -> new MutationRatchet(null, line -> {
		}, line -> {
		}));
		assertThrows(NullPointerException.class,
			() -> new MutationRatchet(path -> path, null, line -> {
			}));
		assertThrows(NullPointerException.class, () -> new MutationRatchet(path -> path, line -> {
		}, null));
	}

	@Test
	void theJobSummaryNeedsAPath()
	{
		MutationRatchet ratchet = new MutationRatchet(path -> path, line -> {
		}, line -> {
		});

		assertThrows(NullPointerException.class, () -> ratchet.withJobSummary(null));
		assertThrows(NullPointerException.class, () -> ratchet.withJobSummaryFrom(null));
	}

	@Test
	void theOutcomesAreTheExitCodesOfTheScript()
	{
		assertEquals(0, Outcome.OK.exitCode());
		assertEquals(1, Outcome.DIFFERENT.exitCode());
		assertEquals(2, Outcome.CANNOT_WORK.exitCode());
	}
}
