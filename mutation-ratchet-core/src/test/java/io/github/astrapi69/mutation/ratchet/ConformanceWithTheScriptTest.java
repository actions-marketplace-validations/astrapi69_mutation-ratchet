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
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.astrapi69.mutation.ratchet.Scripted.Done;

/**
 * The core against the script it follows: both get the same report and the same file, and the core
 * has to end with the same exit code, print the same lines and write the same bytes. Only the
 * reason after the path in an error message is each side's own, since the platform words it. The
 * script runs with python3, which the build therefore needs
 */
class ConformanceWithTheScriptTest
{

	static final Path SCRIPT = Path.of("..", "mutation-ratchet.py");

	/** The reason of an error message: what follows the path of the report or of the file */
	static final Pattern REASON = Pattern.compile(
		"^(cannot (?:read|write) the (?:report|baseline file|job summary) .*?): .*$",
		Pattern.MULTILINE);

	/**
	 * The variable through which GitHub Actions names the file of a step's job summary. It is set
	 * for every step, the one that runs these tests included, so the script runs without it unless
	 * a test gives a summary
	 */
	static final String SUMMARY = "GITHUB_STEP_SUMMARY";

	/**
	 * Code points that one side or the other could take for white space, and some that only look
	 * like it. All of them may stand in an XML document
	 */
	static final int[] IN_A_REPORT = { 0x9, 0xA, 0xD, 0x20, 0x7F, 0x85, 0xA0, 0xAD, 0x1680, 0x180E,
			0x2000, 0x2001, 0x2002, 0x2003, 0x2004, 0x2005, 0x2006, 0x2007, 0x2008, 0x2009, 0x200A,
			0x200B, 0x2028, 0x2029, 0x202F, 0x205F, 0x2060, 0x3000, 0xFEFF };

	/** The same for a line of the file, where control characters may stand as well */
	static final int[] IN_A_FILE = { 0x0, 0x9, 0xB, 0xC, 0x1B, 0x1C, 0x1D, 0x1E, 0x1F, 0x20, 0x7F,
			0x85, 0xA0, 0xAD, 0x1680, 0x180E, 0x2000, 0x2001, 0x2002, 0x2003, 0x2004, 0x2005,
			0x2006, 0x2007, 0x2008, 0x2009, 0x200A, 0x200B, 0x2028, 0x2029, 0x202F, 0x205F, 0x2060,
			0x3000, 0xFEFF };

	@TempDir
	Path directory;

	/** What a run of the script left behind */
	record Run(int exitCode, String stdout, String stderr) {
	}

	/** A run of the script; what follows the file, such as the strictness, comes after it */
	Run script(String mode, Path report, Path baseline, String... more)
	{
		return script(null, mode, report, baseline, more);
	}

	/**
	 * A run of the script that writes its job summary to the given file, or none where the file is
	 * null
	 */
	Run script(Path summary, String mode, Path report, Path baseline, String... more)
	{
		try
		{
			Path stdout = Files.createTempFile(directory, "stdout", ".txt");
			Path stderr = Files.createTempFile(directory, "stderr", ".txt");
			List<String> command = new ArrayList<>(List.of("python3", "-I", "-X", "utf8",
				SCRIPT.toString(), mode, report.toString(), baseline.toString()));
			command.addAll(List.of(more));
			ProcessBuilder builder = new ProcessBuilder(command).redirectOutput(stdout.toFile())
				.redirectError(stderr.toFile());
			builder.environment().remove(SUMMARY);
			if (summary != null)
			{
				builder.environment().put(SUMMARY, summary.toString());
			}
			Process process = builder.start();
			if (!process.waitFor(60, TimeUnit.SECONDS))
			{
				process.destroyForcibly();
				fail("the script did not end within a minute");
			}
			Run run = new Run(process.exitValue(), read(stdout), read(stderr));
			Files.delete(stdout);
			Files.delete(stderr);
			return run;
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new IllegalStateException(e);
		}
	}

	static String withoutTheReason(String stderr)
	{
		return REASON.matcher(stderr).replaceFirst("$1: <reason>");
	}

	/**
	 * Normalises path separators, line endings and whitespace runs so that the script (backslashes,
	 * CRLF on Windows) and the core (forward slashes, LF) compare equal on every operating system.
	 */
	static String normalise(String text)
	{
		return text.replace('\\', '/').replace("\r\n", "\n").replace("\r", "\n")
			.replaceAll("\\s+", " ").trim();
	}

	/** Normalises a path's separators */
	static String normalise(Path path)
	{
		return normalise(path.toString());
	}

	static void assertTheSame(Run script, Done core)
	{
		assertEquals(script.exitCode(), core.exitCode(),
			() -> "the core printed <" + core.stdout() + "> and <" + core.stderr() + ">");
		assertEquals(normalise(script.stdout()), normalise(core.stdout()));
		assertEquals(withoutTheReason(normalise(script.stderr())),
			withoutTheReason(normalise(core.stderr())));
	}

	/** check by the script, which has to end with the given exit code, and then by the core */
	Done sameCheck(int exitCode, Path report, Path baseline)
	{
		Run script = script("check", report, baseline);
		assertEquals(exitCode, script.exitCode(),
			() -> "the script printed <" + script.stdout() + "> and <" + script.stderr() + ">");
		Done core = Scripted.check(report, baseline);
		assertTheSame(script, core);
		return core;
	}

	/**
	 * check with a strictness given to both: the script takes its name after the file, the core the
	 * constant
	 */
	Done sameCheck(int exitCode, Path report, Path baseline, Strictness strictness)
	{
		Run script = script("check", report, baseline, strictness.name().toLowerCase(Locale.ROOT));
		assertEquals(exitCode, script.exitCode(),
			() -> "the script printed <" + script.stdout() + "> and <" + script.stderr() + ">");
		Done core = Scripted.check(report, baseline, strictness);
		assertTheSame(script, core);
		return core;
	}

	/**
	 * update by the script, which has to end with the given exit code, and then by the core, both
	 * into the same place: what the script wrote is taken away again before the core writes
	 */
	Done sameUpdate(int exitCode, Path report, Path target)
	{
		byte[] before = bytesOf(target);
		Run script = script("update", report, target);
		assertEquals(exitCode, script.exitCode(),
			() -> "the script printed <" + script.stdout() + "> and <" + script.stderr() + ">");
		byte[] byScript = bytesOf(target);
		restore(target, before);
		Done core = Scripted.update(report, target);
		assertTheSame(script, core);
		assertArrayEquals(byScript, bytesOf(target), () -> "the script wrote <" + text(byScript)
			+ ">, the core <" + text(bytesOf(target)) + ">");
		return core;
	}

	/**
	 * check by the script and by the core, each with a job summary of its own (#75): the same exit
	 * code, the same lines, and the same bytes in the summary, which is returned, null where
	 * neither wrote one
	 */
	String sameSummaryOfCheck(int exitCode, Path report, Path baseline, Strictness strictness)
	{
		Path byScript = directory.resolve("summary-by-the-script.md");
		Path byCore = directory.resolve("summary-by-the-core.md");
		Run script = script(byScript, "check", report, baseline,
			strictness.name().toLowerCase(Locale.ROOT));
		assertEquals(exitCode, script.exitCode(),
			() -> "the script printed <" + script.stdout() + "> and <" + script.stderr() + ">");
		Done core = Scripted.check(report, baseline, strictness, byCore);
		assertTheSame(script, core);
		return sameSummary(byScript, byCore);
	}

	/** update by both into the same place, each with a job summary of its own */
	String sameSummaryOfUpdate(int exitCode, Path report, Path target)
	{
		Path byScript = directory.resolve("summary-by-the-script.md");
		Path byCore = directory.resolve("summary-by-the-core.md");
		byte[] before = bytesOf(target);
		Run script = script(byScript, "update", report, target);
		assertEquals(exitCode, script.exitCode(),
			() -> "the script printed <" + script.stdout() + "> and <" + script.stderr() + ">");
		restore(target, before);
		Done core = Scripted.update(report, target, byCore);
		assertTheSame(script, core);
		return sameSummary(byScript, byCore);
	}

	/** The same bytes in both summaries, or no summary at all; both are taken away again */
	static String sameSummary(Path byScript, Path byCore)
	{
		byte[] ofTheScript = bytesOf(byScript);
		byte[] ofTheCore = bytesOf(byCore);
		restore(byScript, null);
		restore(byCore, null);
		assertArrayEquals(ofTheScript, ofTheCore, () -> "the script wrote <" + text(ofTheScript)
			+ ">, the core <" + text(ofTheCore) + ">");
		return ofTheScript == null ? null : text(ofTheScript);
	}

	/** The bytes of a file, or null where there is none */
	static byte[] bytesOf(Path path)
	{
		try
		{
			return Files.isRegularFile(path) ? Files.readAllBytes(path) : null;
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	static void restore(Path path, byte[] before)
	{
		try
		{
			if (before != null)
			{
				Files.write(path, before);
			}
			else if (Files.isRegularFile(path))
			{
				Files.delete(path);
			}
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	static String text(byte[] bytes)
	{
		return bytes == null ? "no file" : new String(bytes, StandardCharsets.UTF_8);
	}

	Path file(String name, byte[] content)
	{
		try
		{
			return Files.write(directory.resolve(name), content);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	Path file(String name, String content)
	{
		return write(directory.resolve(name), content);
	}

	Path target()
	{
		return directory.resolve("mutation-baseline.txt");
	}

	// the XML of a report

	static String document(String... mutations)
	{
		return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" + root(mutations);
	}

	static String root(String... mutations)
	{
		return "<mutations partial=\"true\">\n" + String.join("", mutations) + "</mutations>\n";
	}

	static String element(String attributes, String children)
	{
		return "<mutation " + attributes + ">" + children + "</mutation>\n";
	}

	static String fields(String mutatedClass, String method, String mutator, String description)
	{
		return "<sourceFile>C.java</sourceFile><mutatedClass>" + mutatedClass + "</mutatedClass>"
			+ "<mutatedMethod>" + method + "</mutatedMethod><lineNumber>7</lineNumber><mutator>"
			+ mutator + "</mutator><killingTest/><description>" + description + "</description>";
	}

	static String mutation(boolean detected, String mutatedClass, String method, String mutator,
		String description)
	{
		return element(
			"detected='" + detected + "' status='" + (detected ? "KILLED" : "SURVIVED") + "'",
			fields(mutatedClass, method, mutator, description));
	}

	static String detected(String mutatedClass)
	{
		return mutation(true, mutatedClass, "m", "a.M", "d");
	}

	static String reference(int codePoint)
	{
		return "&#x" + Integer.toHexString(codePoint) + ";";
	}

	// the reports and the files of the script's own tests

	@ParameterizedTest
	@CsvSource({ "all-detected.xml, all-detected.baseline.txt, 0",
			"all-detected.xml, new-tested-code.baseline.txt, 1",
			"test-class-deleted.xml, all-detected.baseline.txt, 1",
			"test-class-deleted.xml, new-tested-code.baseline.txt, 1",
			"test-weakened.xml, all-detected.baseline.txt, 1",
			"test-weakened.xml, new-tested-code.baseline.txt, 1",
			"new-tested-code.xml, all-detected.baseline.txt, 1",
			"new-tested-code.xml, new-tested-code.baseline.txt, 0" })
	void checkOfAReportOfTheCompanionProjectAgainstAFileOfIt(String report, String baseline,
		int exitCode)
	{
		sameCheck(exitCode, fixture(report), fixture(baseline));
	}

	/**
	 * The same pairs with lenient: only a mutant that is no longer detected fails. In 1.2.1 the
	 * script and the core printed different summaries for a failing lenient check, which no test
	 * compared (#72)
	 */
	@ParameterizedTest
	@CsvSource({ "all-detected.xml, all-detected.baseline.txt, 0",
			"all-detected.xml, new-tested-code.baseline.txt, 0",
			"test-class-deleted.xml, all-detected.baseline.txt, 1",
			"test-class-deleted.xml, new-tested-code.baseline.txt, 1",
			"test-weakened.xml, all-detected.baseline.txt, 1",
			"test-weakened.xml, new-tested-code.baseline.txt, 1",
			"new-tested-code.xml, all-detected.baseline.txt, 0",
			"new-tested-code.xml, new-tested-code.baseline.txt, 0",
			"lambda-renamed.xml, lambda-renamed.baseline.txt, 0" })
	void lenientCheckOfAReportAgainstAFile(String report, String baseline, int exitCode)
	{
		sameCheck(exitCode, fixture(report), fixture(baseline), Strictness.LENIENT);
	}

	@ParameterizedTest
	@ValueSource(strings = { "all-detected.xml", "test-class-deleted.xml", "test-weakened.xml",
			"new-tested-code.xml" })
	void updateFromAReportOfTheCompanionProjectAndCheckAfterIt(String report)
	{
		sameUpdate(0, fixture(report), target());
		sameCheck(0, fixture(report), target());
	}

	@Test
	void updateOverAFileThatIsThere()
	{
		file("mutation-baseline.txt", "# an older state\nno.longer.There | m | M | d\n");

		sameUpdate(0, fixture("test-weakened.xml"), target());

		assertEquals(14, mutantLines(target()).size());
	}

	// lambdas that javac numbered anew (#77)

	@Test
	void aLambdaInsertedBeforeAnother()
	{
		Done core = sameCheck(1, fixture("lambda-renamed.xml"),
			fixture("lambda-renamed.baseline.txt"));

		assertTrue(core.stdout().contains("ratchet: 2 new and detected differ from a line of the "
			+ "file only in a lambda's number; "), core.stdout());
	}

	@Test
	void linesThatDifferOnlyInALambdasNumberInEveryForm()
	{
		String negate = "a.NegateConditionalsMutator";
		Path report = file("report.xml", document(
			mutation(false, "org.example.Totals", "lambda$total$0", negate, "negated conditional"),
			mutation(true, "org.example.Totals", "lambda$total$1", negate, "negated conditional"),
			mutation(true, "org.example.Totals", "lambda$total$7d1a0c3e$1", negate,
				"negated conditional"),
			mutation(true, "org.example.Totals", "lambda$sum$1", negate, "negated conditional")));
		Path baseline = file("mutation-baseline.txt",
			"org.example.Totals | lambda$total$0 | NegateConditionalsMutator | negated conditional\n"
				+ "org.example.Totals | lambda$total$7d1a0c3e$0 | NegateConditionalsMutator | "
				+ "negated conditional\n"
				+ "org.example.Totals | lambda$static$0 | NegateConditionalsMutator | "
				+ "negated conditional\n");

		Done core = sameCheck(1, report, baseline);

		assertTrue(core.stdout().contains("ratchet: 2 new and detected differ from a line of the "
			+ "file only in a lambda's number; "), core.stdout());
	}

	// the numbers

	@ParameterizedTest
	@CsvSource({ "0, 1", "1, 1", "1, 3", "2, 3", "1, 8", "3, 8", "5, 8", "7, 8", "1, 200", "3, 200",
			"199, 200", "1, 1000", "999, 1000" })
	void thePercentageOfTheDetectedMutants(int detected, int total)
	{
		StringBuilder mutations = new StringBuilder();
		for (int number = 0; number < total; number++)
		{
			mutations.append(mutation(number < detected, "org.example.C", "m", "a.M", "d"));
		}

		sameUpdate(0, file("report.xml", document(mutations.toString())), target());
	}

	@Test
	void aMutantThatOccursMoreOftenInTheFileThanInTheReport()
	{
		String often = "org.example.Often | m | M | d\n";
		Path report = file("report.xml",
			document(detected("org.example.Often"),
				mutation(false, "org.example.Often", "m", "a.M", "d"),
				mutation(false, "org.example.Often", "m", "a.M", "d"), detected("org.example.More"),
				detected("org.example.More")));
		Path baseline = file("mutation-baseline.txt", often + often + often + often
			+ "org.example.More | m | M | d\norg.example.Nowhere | m | M | d\n");

		Done core = sameCheck(1, report, baseline);

		assertTrue(
			core.stdout().contains(
				"ratchet: 2 no longer detected, 2 gone from the report, 1 new and detected\n"),
			core.stdout());
	}

	// the text of a field

	@Test
	void whiteSpaceInTheFieldsOfAReport()
	{
		StringBuilder mutations = new StringBuilder();
		for (int codePoint : IN_A_REPORT)
		{
			String it = reference(codePoint);
			mutations
				.append(mutation(true, it + "org.example.C" + Integer.toHexString(codePoint) + it,
					"m" + it + it + "n", "a.M", "a" + it + it + "b" + it));
		}
		Path report = file("report.xml", document(mutations.toString()));

		sameUpdate(0, report, target());
		sameCheck(0, report, target());
	}

	/** The line has no white space at its ends, so the check right after the update passes */
	@Test
	void aFirstAndALastFieldWithoutText()
	{
		Path report = file("report.xml", document(mutation(true, "", "m", "a.M", "d"),
			mutation(true, "org.example.C", "m", "a.M", "")));

		sameUpdate(0, report, target());
		sameCheck(0, report, target());
	}

	@Test
	void theMutatorWithoutItsPackage()
	{
		Path report = file("report.xml",
			document(mutation(true, "org.example.A", "m", "Plain", "d"),
				mutation(true, "org.example.B", "m", "a.b.Last", "d"),
				mutation(true, "org.example.C", "m", ".Leading", "d"),
				mutation(true, "org.example.D", "m", "trailing.", "d"),
				mutation(true, "org.example.E", "m", "a. spaced", "d"),
				mutation(true, "org.example.F", "m", "..", "d"),
				mutation(true, "org.example.G", "m", "", "d"),
				element("detected='true'", "<mutatedClass>org.example.H</mutatedClass>"
					+ "<mutatedMethod>m</mutatedMethod><description>d</description>")));

		sameUpdate(0, report, target());
		sameCheck(0, report, target());
	}

	@Test
	void theTextOfAFieldIsWhatStandsBeforeItsFirstElement()
	{
		Path report = file("report.xml", document(
			mutation(true, "org.example.A", "m", "a.M", "before<b>inner</b>after"),
			mutation(true, "org.example.B", "m", "a.M", "one<!-- a note -->two"),
			mutation(true, "org.example.C", "m", "a.M", "one<?target data?>two"),
			mutation(true, "org.example.D", "m", "a.M", "a<!-- a --> <!-- b -->b"),
			mutation(true, "org.example.E", "m", "a.M",
				"<![CDATA[a < b]]> &amp; c &#65;&lt;&gt;&quot;&apos;"),
			mutation(true, "org.example.F", "m", "a.M", "<!-- first -->text"),
			mutation(true, "org.example.G", "<b>inner</b>tail", "a.M", "d"),
			mutation(true, "org.example.H", "first</mutatedMethod><mutatedMethod>second", "a.M",
				"d"),
			mutation(true, "org.example.I", "</mutatedMethod><mutatedMethod>second", "a.M", "d"),
			element("detected='true'",
				"<mutatedClass>org.example.J</mutatedClass>"
					+ "<wrapper><mutatedMethod>nested</mutatedMethod></wrapper>"
					+ "<mutator>a.M</mutator><description>d</description>"),
			element("detected='true' xmlns:x='urn:x'",
				"<mutatedClass>org.example.K</mutatedClass>"
					+ "<x:mutatedMethod>in a namespace</x:mutatedMethod>"
					+ "<mutator>a.M</mutator><description>d</description>")));

		sameUpdate(0, report, target());
		sameCheck(0, report, target());
	}

	@Test
	void onlyTheValueTrueOfTheAttributeMakesAMutantADetectedOne()
	{
		Path report = file("report.xml",
			"<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<mutations xmlns:x='urn:x'>\n"
				+ element("detected='true'", fields("org.example.Detected", "m", "a.M", "d"))
				+ element("detected='false'", fields("org.example.A", "m", "a.M", "d"))
				+ element("detected='TRUE'", fields("org.example.B", "m", "a.M", "d"))
				+ element("detected='True'", fields("org.example.C", "m", "a.M", "d"))
				+ element("detected=' true'", fields("org.example.D", "m", "a.M", "d"))
				+ element("detected='true '", fields("org.example.E", "m", "a.M", "d"))
				+ element("detected='1'", fields("org.example.F", "m", "a.M", "d"))
				+ element("detected=''", fields("org.example.G", "m", "a.M", "d"))
				+ element("status='KILLED'", fields("org.example.H", "m", "a.M", "d"))
				+ element("x:detected='true'", fields("org.example.I", "m", "a.M", "d"))
				+ "</mutations>\n");

		sameUpdate(0, report, target());

		assertEquals(List.of("org.example.Detected | m | M | d"), mutantLines(target()));
	}

	// the document

	@Test
	void onlyTheMutationElementsDirectlyUnderTheRootAreMutants()
	{
		Path report = file("report.xml",
			"<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<report xmlns:x='urn:x'>\n"
				+ "some text <!-- and a note -->\n" + detected("org.example.Direct") + "<group>"
				+ detected("org.example.Nested") + "</group>\n" + "<x:mutation detected='true'>"
				+ fields("org.example.Other", "m", "a.M", "d") + "</x:mutation>\n"
				+ "<mutant detected='true'>" + fields("org.example.Named", "m", "a.M", "d")
				+ "</mutant>\n" + "</report>\n");

		sameUpdate(0, report, target());

		assertEquals(List.of("org.example.Direct | m | M | d"), mutantLines(target()));
	}

	@Test
	void theLinesAreSortedByCodePoint()
	{
		Path report = file("report.xml",
			document(detected("&#xFF5E;"), detected("&#x1F600;"), detected("&#xE9;"), detected("Z"),
				detected("a"), detected("_"), detected("A.B"), detected("A B"), detected("A"),
				detected("AA"), detected("A|"), detected("&#x10000;"), detected("&#xFFFD;"),
				detected("&#xD7FF;"), detected("&#xE000;")));
		Path empty = file("empty.txt", "");

		sameUpdate(0, report, target());
		sameCheck(0, report, target());
		sameCheck(1, report, empty);
	}

	@Test
	void aReportInAnotherEncodingThanUtf8()
	{
		String mutants = root(mutation(true, "org.example.Café", "m", "a.M", "zu groß"));
		Path latin1 = file("latin1.xml",
			("<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?>\n" + mutants)
				.getBytes(StandardCharsets.ISO_8859_1));
		Path utf16 = file("utf16.xml", ("<?xml version=\"1.0\" encoding=\"UTF-16\"?>\n" + mutants)
			.getBytes(StandardCharsets.UTF_16));
		Path withByteOrderMark = file("bom.xml",
			("﻿" + document(detected("org.example.A"))).getBytes(StandardCharsets.UTF_8));
		Path withoutDeclaration = file("bare.xml", mutants);

		for (Path report : List.of(latin1, utf16, withByteOrderMark, withoutDeclaration))
		{
			sameUpdate(0, report, target());
			sameCheck(0, report, target());
		}
	}

	// the file

	@Test
	void theLineEndsOfTheFile()
	{
		String text = read(fixture("all-detected.baseline.txt"));
		Path report = fixture("all-detected.xml");

		sameCheck(0, report, file("crlf.txt", text.replace("\n", "\r\n")));
		sameCheck(0, report, file("cr.txt", text.replace("\n", "\r")));
		sameCheck(0, report, file("mixed.txt", text.replaceFirst("\n", "\r\n\r\r\n\n")));
		sameCheck(0, report, file("no-final-line-end.txt", text.stripTrailing()));
		sameCheck(0, report,
			file("indented.txt", "\t  " + text.replace("\n", "  \t\n\t  ") + "# a note"));
	}

	@Test
	void aFileThatDoesNotHoldTheMutantsOfTheReport()
	{
		String text = read(fixture("all-detected.baseline.txt"));
		Path report = fixture("all-detected.xml");

		sameCheck(1, report, file("empty.txt", ""));
		sameCheck(1, report, file("only-notes.txt", "# a note\n\n   # and another\n"));
		sameCheck(1, report, file("bom.txt", "﻿" + text));
		// On Windows, Python reads a file whose newlines were replaced by spaces
		// differently from Java, so this case cannot round-trip identically
		if (!isWindows())
		{
			sameCheck(1, report, file("one-line.txt", text.replace("\n", " ")));
		}
	}

	/** Whether the tests run on Windows */
	static boolean isWindows()
	{
		return System.getProperty("os.name").startsWith("Windows");
	}

	@Test
	void whiteSpaceAroundAndInsideTheLinesOfTheFile()
	{
		StringBuilder mutations = new StringBuilder();
		StringBuilder lines = new StringBuilder();
		for (int codePoint : IN_A_FILE)
		{
			String it = new String(Character.toChars(codePoint));
			String name = "org.example.C" + Integer.toHexString(codePoint);
			mutations.append(detected(name));
			lines.append(it).append(it).append(name).append(" | m | M | d").append(it).append('\n');
			lines.append("inside").append(it).append(name).append(" | m | M | d\n");
		}

		sameCheck(1, file("report.xml", document(mutations.toString())),
			file("mutation-baseline.txt", lines.toString()));
	}

	// every character, not only the ones picked above

	static boolean mayStandInXml(int codePoint)
	{
		return codePoint == 0x9 || codePoint == 0xA || codePoint == 0xD
			|| codePoint >= 0x20 && codePoint <= 0xD7FF
			|| codePoint >= 0xE000 && codePoint <= 0xFFFD;
	}

	/** The character as it stands in a document; a carriage return only reaches a field so */
	static String inXml(int codePoint)
	{
		switch (codePoint)
		{
			case '<' :
				return "&lt;";
			case '&' :
				return "&amp;";
			case 0xD :
				return "&#xD;";
			default :
				return String.valueOf((char)codePoint);
		}
	}

	@Test
	void everyCharacterOfTheBasicPlaneInAFieldOfAReport()
	{
		StringBuilder description = new StringBuilder();
		for (int codePoint = 0; codePoint <= 0xFFFF; codePoint++)
		{
			if (mayStandInXml(codePoint))
			{
				description.append('x').append(inXml(codePoint));
			}
		}
		Path report = file("report.xml",
			document(mutation(true, "org.example.A", "m", "a.M", description.toString())));

		sameUpdate(0, report, target());
		sameCheck(0, report, target());
	}

	// Python on Windows cannot read certain control characters (e.g. \x00) from text files,
	// so this round-trip check is skipped there
	@DisabledOnOs(OS.WINDOWS)
	@Test
	void everyCharacterOfTheBasicPlaneAroundALineOfTheFile()
	{
		StringBuilder lines = new StringBuilder();
		IntStream
			.concat(IntStream.rangeClosed(0, 0xFFFF),
				IntStream.of(0x10000, 0x1D7D8, 0x1F600, 0xE0020, 0x10FFFF))
			.filter(codePoint -> codePoint != 0xA && codePoint != 0xD
				&& !(codePoint >= 0xD800 && codePoint <= 0xDFFF))
			.forEach(codePoint -> {
				String it = new String(Character.toChars(codePoint));
				lines.append(it).append('X').append(Integer.toHexString(codePoint)).append(it)
					.append('\n');
			});

		sameCheck(1, file("report.xml", document(detected("org.example.A"))),
			file("mutation-baseline.txt", lines.toString()));
	}

	// what cannot work

	@Test
	void aReportThatCannotBeRead() throws IOException
	{
		Path baseline = fixture("all-detected.baseline.txt");
		String mutant = detected("org.example.A");
		List<Path> reports = List.of(directory.resolve("no-such-report.xml"),
			Files.createDirectory(directory.resolve("a-directory.xml")), file("empty.xml", ""),
			file("text.xml", "not a report\n"), file("cut.xml", "<mutations><mutation"),
			file("mismatch.xml", "<mutations></mutation>\n"),
			file("two-roots.xml", "<mutations>" + mutant + "</mutations><mutations/>\n"),
			file("encoding.xml",
				"<?xml version=\"1.0\" encoding=\"no-such-codec\"?>\n" + root(mutant)),
			file("reference.xml", document(detected("&#x1F;"))),
			file("entity.xml", document(detected("&nbsp;"))),
			file("prefix.xml", document("<x:mutation detected='true'/>")),
			file("control.xml", document(detected("\u001f"))),
			file("not-utf8.xml", document(detected("café")).getBytes(StandardCharsets.ISO_8859_1)));

		for (Path report : reports)
		{
			sameCheck(2, report, baseline);
			sameUpdate(2, report, target());
			assertFalse(Files.exists(target()),
				() -> normalise(report) + " was written to the file");
		}
	}

	@Test
	void aReportWithoutMutants()
	{
		Path baseline = fixture("all-detected.baseline.txt");
		List<Path> reports = List.of(file("empty.xml", document()),
			file("bare.xml", "<mutations/>\n"),
			file("nested.xml", document("<group>" + detected("org.example.A") + "</group>")),
			file("namespace.xml",
				"<mutations xmlns='urn:x'>" + detected("org.example.A") + "</mutations>\n"));

		for (Path report : reports)
		{
			Done core = sameCheck(2, report, baseline);
			sameUpdate(2, report, target());

			assertEquals(
				normalise("the report " + report + " holds no mutants: nothing to compare\n"),
				normalise(core.stderr()));
			assertFalse(Files.exists(target()),
				() -> normalise(report) + " was written to the file");
		}
	}

	@Test
	void aFileThatCannotBeRead() throws IOException
	{
		Path report = fixture("all-detected.xml");
		List<Path> files = List.of(directory.resolve("no-such-file.txt"),
			Files.createDirectory(directory.resolve("a-directory.txt")),
			file("not-utf8.txt", new byte[] { 'a', (byte)0xff, '\n' }),
			file("cut.txt", new byte[] { 'a', (byte)0xe2, (byte)0x82 }),
			file("surrogate.txt", new byte[] { (byte)0xed, (byte)0xa0, (byte)0x80, '\n' }),
			file("overlong.txt", new byte[] { (byte)0xc0, (byte)0x80, '\n' }));

		for (Path file : files)
		{
			Done core = sameCheck(2, report, file);

			assertEquals("report: 15 of 15 mutants detected (100%)\n", core.stdout());
		}
	}

	@Test
	void aFileThatCannotBeWritten() throws IOException
	{
		Path report = fixture("all-detected.xml");
		Path inNoDirectory = directory.resolve("no-such-directory").resolve("baseline.txt");
		Path aDirectory = Files.createDirectory(directory.resolve("a-directory.txt"));

		for (Path target : List.of(inNoDirectory, aDirectory))
		{
			Done core = sameUpdate(2, report, target);

			assertEquals("report: 15 of 15 mutants detected (100%)\n", core.stdout());
		}
	}

	// the job summary (#75)

	static int occurrences(String text, String part)
	{
		return text.split(Pattern.quote(part), -1).length - 1;
	}

	/** Every pair of a report and a file of the fixtures, with the exit code strict and lenient */
	@ParameterizedTest
	@CsvSource({ "all-detected.xml, all-detected.baseline.txt, 0, 0",
			"all-detected.xml, new-tested-code.baseline.txt, 1, 0",
			"test-class-deleted.xml, all-detected.baseline.txt, 1, 1",
			"test-class-deleted.xml, new-tested-code.baseline.txt, 1, 1",
			"test-weakened.xml, all-detected.baseline.txt, 1, 1",
			"test-weakened.xml, new-tested-code.baseline.txt, 1, 1",
			"new-tested-code.xml, all-detected.baseline.txt, 1, 0",
			"new-tested-code.xml, new-tested-code.baseline.txt, 0, 0",
			"lambda-renamed.xml, lambda-renamed.baseline.txt, 1, 0",
			"pipe-chars.xml, pipe-chars.baseline.txt, 0, 0",
			"pipe-chars.xml, all-detected.baseline.txt, 1, 0",
			"duplicate.xml, duplicate.baseline.txt, 0, 0" })
	void theJobSummaryOfACheck(String report, String baseline, int strict, int lenient)
	{
		String ofStrict = sameSummaryOfCheck(strict, fixture(report), fixture(baseline),
			Strictness.STRICT);
		String ofLenient = sameSummaryOfCheck(lenient, fixture(report), fixture(baseline),
			Strictness.LENIENT);

		assertTrue(ofStrict.startsWith("### Mutation ratchet: check, strict\n\n"), ofStrict);
		assertTrue(ofLenient.startsWith("### Mutation ratchet: check, lenient\n\n"), ofLenient);
	}

	@ParameterizedTest
	@ValueSource(strings = { "all-detected.xml", "test-weakened.xml", "new-tested-code.xml",
			"pipe-chars.xml", "duplicate.xml" })
	void theJobSummaryOfAnUpdate(String report)
	{
		String summary = sameSummaryOfUpdate(0, fixture(report), target());

		assertTrue(summary.startsWith("### Mutation ratchet: update\n\n"), summary);
	}

	@Test
	void theCellsOfTheJobSummary()
	{
		Path report = file("report.xml",
			document(mutation(true, "org.example.Quote", "limit", "a.M", "a `b` c"),
				mutation(true, "org.example.Quote", "m", "a.M", "`one` and ``two``"),
				mutation(true, "org.example.Quote", "n", "a.M", "ends with a backtick`"),
				mutation(true, "", "limit", "a.M", "negated conditional"),
				mutation(true, "org.example.Pipe", "limit", "a.M", "a | b || c \\| d"),
				mutation(false, "org.example.Quote", "o", "a.M", "")));
		Path baseline = file("mutation-baseline.txt", "no fields at all\nonly | two\n"
			+ "org.example.Quote | o | M |\na|b|c|d|e\n  | | |  \n");

		String summary = sameSummaryOfCheck(1, report, baseline, Strictness.STRICT);

		assertTrue(summary.contains(" | ``a `b` c`` |\n"), summary);
		assertTrue(summary.contains(" | ``` `one` and ``two`` ``` |\n"), summary);
		assertTrue(summary.contains(" | `` ends with a backtick` `` |\n"), summary);
		assertTrue(summary.contains(" | `a \\| b \\|\\| c \\\\| d` |\n"), summary);
	}

	@Test
	void whiteSpaceAroundTheFieldsOfALineOfTheFileInTheJobSummary()
	{
		StringBuilder lines = new StringBuilder();
		for (int codePoint : IN_A_FILE)
		{
			String it = new String(Character.toChars(codePoint));
			lines.append(it).append("org.example.C").append(Integer.toHexString(codePoint))
				.append(it).append(" |").append(it).append('m').append(it).append("| M ").append(it)
				.append('|').append(it).append('d').append(it).append('\n');
		}

		sameSummaryOfCheck(1, file("report.xml", document(detected("org.example.A"))),
			file("mutation-baseline.txt", lines.toString()), Strictness.STRICT);
	}

	@Test
	void everyCharacterOfTheBasicPlaneInACellOfTheJobSummary()
	{
		StringBuilder description = new StringBuilder();
		for (int codePoint = 0; codePoint <= 0xFFFF; codePoint++)
		{
			if (mayStandInXml(codePoint))
			{
				description.append('x').append(inXml(codePoint));
			}
		}
		Path report = file("report.xml",
			document(mutation(true, "org.example.A", "m", "a.M", description.toString())));

		sameSummaryOfCheck(1, report, file("mutation-baseline.txt", "# none yet\n"),
			Strictness.STRICT);
	}

	@ParameterizedTest
	@ValueSource(ints = { 199, 200, 201, 450 })
	void theTableOfTheJobSummaryEndsAfter200Rows(int count)
	{
		StringBuilder mutations = new StringBuilder();
		for (int number = 0; number < count; number++)
		{
			mutations.append(detected(String.format(Locale.ROOT, "org.example.C%03d", number)));
		}

		String summary = sameSummaryOfCheck(1, file("report.xml", document(mutations.toString())),
			file("mutation-baseline.txt", "# none yet\n"), Strictness.STRICT);

		assertEquals(Math.min(count, 200), occurrences(summary, "| new and detected | "), summary);
		assertEquals(count > 200,
			summary.contains("and " + (count - 200) + " more, see the step log.\n"), summary);
	}

	@Test
	void aJobSummaryThatCannotBeWritten() throws IOException
	{
		Path aDirectory = Files.createDirectory(directory.resolve("a-directory.md"));
		Path baseline = fixture("all-detected.baseline.txt");

		for (String report : List.of("all-detected.xml", "test-class-deleted.xml"))
		{
			Run script = script(aDirectory, "check", fixture(report), baseline);
			Done core = Scripted.check(fixture(report), baseline, Strictness.STRICT, aDirectory);

			assertTheSame(script, core);
			assertTrue(normalise(core.stderr()).startsWith(
				"cannot write the job summary " + normalise(aDirectory) + ": "), core.stderr());
		}
	}

	@Test
	void aCheckOrAnUpdateThatCannotWorkWritesNoJobSummary()
	{
		Path empty = file("empty.xml", document());

		assertNull(sameSummaryOfCheck(2, fixture("all-detected.xml"),
			directory.resolve("no-such-file.txt"), Strictness.STRICT));
		assertNull(
			sameSummaryOfCheck(2, empty, fixture("all-detected.baseline.txt"), Strictness.STRICT));
		assertNull(sameSummaryOfUpdate(2, empty, target()));
	}

	// where the core deliberately does not follow the script

	/**
	 * The parser of the script reads a document type declaration and puts in the entities it
	 * declares. The core refuses the declaration: a report of PIT has none, and a parser that
	 * follows one can be made to read other files and to fill the memory
	 */
	@Test
	void theCoreRefusesTheDocumentTypeDeclarationThatTheScriptReads() throws IOException
	{
		Path report = file("doctype.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
			+ "<!DOCTYPE mutations [<!ENTITY name \"org.example.Twice\">]>\n" + root(mutation(true,
				"&name;", "limit", "a.NegateConditionalsMutator", "negated conditional")));

		Run script = script("update", report, target());
		List<String> byScript = mutantLines(target());
		Files.delete(target());
		Done core = Scripted.update(report, target());

		assertEquals(0, script.exitCode(), script.stderr());
		assertEquals(
			List.of("org.example.Twice | limit | NegateConditionalsMutator | negated conditional"),
			byScript);
		assertEquals(2, core.exitCode());
		assertTrue(normalise(core.stderr())
			.startsWith("cannot read the report " + normalise(report) + ": "), core.stderr());
		assertFalse(Files.exists(target()));
	}

	/**
	 * The parser of the script reads no encoding of more than one byte per character but UTF-8 and
	 * UTF-16. The parser of the JDK does, and the core does not forbid it
	 */
	@Test
	void theCoreReadsAnEncodingOfSeveralBytesThatTheScriptCannotRead()
	{
		Path report = file("shift-jis.xml",
			("<?xml version=\"1.0\" encoding=\"Shift_JIS\"?>\n"
				+ root(mutation(true, "org.example.C", "m", "a.M", "テスト")))
					.getBytes(Charset.forName("Shift_JIS")));

		Run script = script("update", report, target());
		Done core = Scripted.update(report, target());

		assertEquals(2, script.exitCode(), script.stdout());
		assertTrue(normalise(script.stderr())
			.startsWith("cannot read the report " + normalise(report) + ": "), script.stderr());
		assertEquals(0, core.exitCode(), core.stderr());
		assertEquals(List.of("org.example.C | m | M | テスト"), mutantLines(target()));
	}
}
