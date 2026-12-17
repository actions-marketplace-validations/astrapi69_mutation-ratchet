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
package io.github.astrapi69.mutation.ratchet.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Runs {@code io.github.astrapi69.mutation-ratchet} the way a project that uses it does: in a
 * Gradle build of its own, through TestKit, on every Gradle version in
 * {@code functionalTestGradleVersions}. The reports and the baseline files are those of the
 * script's tests. PIT itself never runs here: its report lies where PIT would have written it
 */
class MutationRatchetPluginFunctionalTest
{

	static final String PLUGIN = """
		plugins {
		    id 'io.github.astrapi69.mutation-ratchet'
		}
		""";

	/** Where the plugin looks for PIT's report and for the baseline file when nothing is set */
	static final String REPORT = "build/reports/pitest/mutations.xml";
	static final String BASELINE = "mutation-baseline.txt";

	/** The mutant that the report test-weakened.xml no longer holds as a detected one */
	static final String MATH_LINE = "io.github.astrapi69.mutantenjagd.PriceCalculator | total | "
		+ "MathMutator | Replaced integer multiplication with division";

	/** The variable through which GitHub Actions names the file of a step's job summary */
	static final String SUMMARY = "GITHUB_STEP_SUMMARY";

	@TempDir
	File project;

	static Stream<String> gradleVersions()
	{
		return Arrays.stream(System.getProperty("functionalTestGradleVersions").split(","));
	}

	@BeforeEach
	void aProjectThatAppliesThePlugin()
	{
		write("settings.gradle", "rootProject.name = 'consumer'\n");
		write("build.gradle", PLUGIN);
	}

	// check

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void checkPassesWhenTheDetectedMutantsOfTheReportAreTheLinesOfTheFile(String gradleVersion)
	{
		place("all-detected.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);

		BuildResult result = runner(gradleVersion, "mutationRatchetCheck").build();

		assertEquals(TaskOutcome.SUCCESS, result.task(":mutationRatchetCheck").getOutcome());
		assertContains("report: 15 of 15 mutants detected (100%)", result.getOutput());
		assertContains("mutation-baseline.txt: 15 detected mutants", result.getOutput());
		assertContains(
			"ratchet: the detected mutants of the report are the lines of mutation-baseline.txt",
			result.getOutput());
	}

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void checkFailsTheBuildWhenATestIsWeakenedAndNamesTheMutantAndTheTaskThatRewritesTheFile(
		String gradleVersion)
	{
		place("test-weakened.xml", REPORT);
		Path baseline = place("all-detected.baseline.txt", BASELINE);
		String before = read(baseline);

		BuildResult result = runner(gradleVersion, "mutationRatchetCheck").buildAndFail();

		assertEquals(TaskOutcome.FAILED, result.task(":mutationRatchetCheck").getOutcome());
		assertContains("report: 14 of 15 mutants detected (93%)", result.getOutput());
		assertContains("no longer detected: " + MATH_LINE, result.getOutput());
		assertContains("ratchet: 1 no longer detected, 0 gone from the report, 0 new and detected",
			result.getOutput());
		assertContains("ratchet: if this is the intended state, rewrite the file and commit it: "
			+ "./gradlew mutationRatchetUpdate", result.getOutput());
		assertContains("The detected mutants of the report are not the lines of the baseline file",
			result.getOutput());
		assertEquals(before, read(baseline));
	}

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void aFailedCheckShowsTheDifferencesEvenInAQuietBuild(String gradleVersion)
	{
		place("test-weakened.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);

		BuildResult result = runner(gradleVersion, "mutationRatchetCheck", "--quiet")
			.buildAndFail();

		assertContains("no longer detected: " + MATH_LINE, result.getOutput());
		assertContains("./gradlew mutationRatchetUpdate", result.getOutput());
	}

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void aPassedCheckSaysNothingInAQuietBuild(String gradleVersion)
	{
		place("all-detected.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);

		BuildResult result = runner(gradleVersion, "mutationRatchetCheck", "--quiet").build();

		assertFalse(result.getOutput().contains("ratchet:"), result.getOutput());
		assertFalse(result.getOutput().contains("report:"), result.getOutput());
	}

	// update

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void updateWritesTheFileWithTheTaskThatRewritesItAndCheckPassesAfterIt(String gradleVersion)
	{
		place("new-tested-code.xml", REPORT);
		Path baseline = project.toPath().resolve(BASELINE);

		BuildResult updated = runner(gradleVersion, "mutationRatchetUpdate").build();
		BuildResult checked = runner(gradleVersion, "mutationRatchetCheck").build();

		assertEquals(TaskOutcome.SUCCESS, updated.task(":mutationRatchetUpdate").getOutcome());
		assertContains("mutation-baseline.txt: written with 18 detected mutants",
			updated.getOutput());
		assertEquals(mutantLines(fixture("new-tested-code.baseline.txt")), mutantLines(baseline));
		assertContains("# are not these lines. Do not edit by hand. Rewrite with:\n"
			+ "# ./gradlew mutationRatchetUpdate\n", read(baseline));
		assertEquals(TaskOutcome.SUCCESS, checked.task(":mutationRatchetCheck").getOutcome());
	}

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void updateRunsAgainWhenNothingChanged(String gradleVersion)
	{
		place("all-detected.xml", REPORT);

		runner(gradleVersion, "mutationRatchetUpdate").build();
		BuildResult second = runner(gradleVersion, "mutationRatchetUpdate").build();

		assertEquals(TaskOutcome.SUCCESS, second.task(":mutationRatchetUpdate").getOutcome());
		assertContains("mutation-baseline.txt: written with 15 detected mutants",
			second.getOutput());
	}

	// what cannot work

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void withoutAReportTheBuildFailsAndSaysWhatPitHasToWrite(String gradleVersion)
	{
		place("all-detected.baseline.txt", BASELINE);

		BuildResult checked = runner(gradleVersion, "mutationRatchetCheck").buildAndFail();
		BuildResult updated = runner(gradleVersion, "mutationRatchetUpdate").buildAndFail();

		for (BuildResult result : List.of(checked, updated))
		{
			assertContains("cannot read the report ", result.getOutput());
			assertContains("mutations.xml: no such file or directory", result.getOutput());
			assertContains("outputFormats", result.getOutput());
			assertContains("timestampedReports = false", result.getOutput());
		}
		assertEquals(TaskOutcome.FAILED, checked.task(":mutationRatchetCheck").getOutcome());
		assertEquals(TaskOutcome.FAILED, updated.task(":mutationRatchetUpdate").getOutcome());
	}

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void withoutTheFileTheBuildFailsAndNamesTheTaskThatMakesIt(String gradleVersion)
	{
		place("all-detected.xml", REPORT);

		BuildResult result = runner(gradleVersion, "mutationRatchetCheck").buildAndFail();

		assertEquals(TaskOutcome.FAILED, result.task(":mutationRatchetCheck").getOutcome());
		assertContains("cannot read the baseline file ", result.getOutput());
		assertContains("mutation-baseline.txt: no such file or directory", result.getOutput());
		assertContains("make it with: ./gradlew mutationRatchetUpdate", result.getOutput());
		assertFalse(result.getOutput().contains("outputFormats"), result.getOutput());
	}

	// edge-case fixture matrix, shared across script, core and plugins

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void anEmptyReportFailsTheTaskForCheckAndForUpdate(String gradleVersion)
	{
		place("all-detected.baseline.txt", BASELINE);
		place("empty.xml", REPORT);

		BuildResult checked = runner(gradleVersion, "mutationRatchetCheck").buildAndFail();
		BuildResult updated = runner(gradleVersion, "mutationRatchetUpdate").buildAndFail();

		assertEquals(TaskOutcome.FAILED, checked.task(":mutationRatchetCheck").getOutcome());
		assertEquals(TaskOutcome.FAILED, updated.task(":mutationRatchetUpdate").getOutcome());
		assertContains("no mutants", checked.getOutput());
		assertContains("no mutants", updated.getOutput());
	}

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void aBrokenXmlReportFailsTheTask(String gradleVersion)
	{
		place("all-detected.baseline.txt", BASELINE);
		place("broken.xml", REPORT);

		BuildResult result = runner(gradleVersion, "mutationRatchetCheck").buildAndFail();

		assertEquals(TaskOutcome.FAILED, result.task(":mutationRatchetCheck").getOutcome());
		assertContains("cannot read the report ", result.getOutput());
		assertContains("mutations.xml", result.getOutput());
	}

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void aReportWithPipeAndSpecialCharsInDescriptionPassesWithMatchingBaseline(String gradleVersion)
	{
		write("build.gradle", PLUGIN + """
			mutationRatchet {
			    report = layout.projectDirectory.file('pipe/mutations.xml')
			    baseline = file('config/ratchet/pipe-baseline.txt')
			}
			""");
		place("pipe-chars.xml", "pipe/mutations.xml");
		mkdirs("config/ratchet");
		place("pipe-chars.baseline.txt", "config/ratchet/pipe-baseline.txt");

		BuildResult checked = runner(gradleVersion, "mutationRatchetCheck").build();

		assertEquals(TaskOutcome.SUCCESS, checked.task(":mutationRatchetCheck").getOutcome());
		assertContains(
			"ratchet: the detected mutants of the report are the lines of " + "pipe-baseline.txt",
			checked.getOutput());
	}

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void aReportWithDuplicateMutantsPassesWithMatchingBaseline(String gradleVersion)
	{
		write("build.gradle", PLUGIN + """
			mutationRatchet {
			    report = layout.projectDirectory.file('dup/mutations.xml')
			    baseline = file('config/ratchet/dup-baseline.txt')
			}
			""");
		place("duplicate.xml", "dup/mutations.xml");
		mkdirs("config/ratchet");
		place("duplicate.baseline.txt", "config/ratchet/dup-baseline.txt");

		BuildResult checked = runner(gradleVersion, "mutationRatchetCheck").build();

		assertEquals(TaskOutcome.SUCCESS, checked.task(":mutationRatchetCheck").getOutcome());
		assertContains(
			"ratchet: the detected mutants of the report are the lines of " + "dup-baseline.txt",
			checked.getOutput());
	}

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void aFailedCheckSaysWhenNewLinesDifferFromLinesOfTheFileOnlyInALambdasNumber(
		String gradleVersion)
	{
		place("lambda-renamed.xml", REPORT);
		place("lambda-renamed.baseline.txt", BASELINE);

		BuildResult result = runner(gradleVersion, "mutationRatchetCheck").buildAndFail();

		assertEquals(TaskOutcome.FAILED, result.task(":mutationRatchetCheck").getOutcome());
		assertContains("ratchet: 2 new and detected differ from a line of the file only in a "
			+ "lambda's number; ", result.getOutput());
	}

	// strictness

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void strictByDefaultFailsWhenNewDetectedMutantsAreNotInTheFile(String gradleVersion)
	{
		place("new-tested-code.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);

		BuildResult result = runner(gradleVersion, "mutationRatchetCheck").buildAndFail();

		assertEquals(TaskOutcome.FAILED, result.task(":mutationRatchetCheck").getOutcome());
		assertContains("new and detected", result.getOutput());
	}

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void lenientAsTheReadmeSetsItPassesWithNewDetectedMutantsWithoutADeprecation(
		String gradleVersion)
	{
		write("build.gradle", PLUGIN + """
			mutationRatchet {
			    strictness = 'lenient'
			}
			""");
		place("new-tested-code.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);

		BuildResult result = runner(gradleVersion, "--warning-mode=all", "mutationRatchetCheck")
			.build();

		assertEquals(TaskOutcome.SUCCESS, result.task(":mutationRatchetCheck").getOutcome());
		assertContains("ratchet: lenient: 0 no longer detected, 0 gone from the report",
			result.getOutput());
		assertFalse(result.getOutput().toLowerCase().contains("deprecat"), result.getOutput());
	}

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void lenientAsAnEnumConstantPassesWithNewDetectedMutantsWithoutADeprecation(
		String gradleVersion)
	{
		write("build.gradle", PLUGIN + """
			mutationRatchet {
			    strictness = io.github.astrapi69.mutation.ratchet.Strictness.LENIENT
			}
			""");
		place("new-tested-code.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);

		BuildResult result = runner(gradleVersion, "--warning-mode=all", "mutationRatchetCheck")
			.build();

		assertEquals(TaskOutcome.SUCCESS, result.task(":mutationRatchetCheck").getOutcome());
		assertContains("ratchet: lenient: 0 no longer detected, 0 gone from the report",
			result.getOutput());
		assertFalse(result.getOutput().toLowerCase().contains("deprecat"), result.getOutput());
	}

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void lenientFromAProviderPassesWithNewDetectedMutants(String gradleVersion)
	{
		write("build.gradle", PLUGIN
			+ """
				mutationRatchet {
				    strictness = providers.provider { io.github.astrapi69.mutation.ratchet.Strictness.LENIENT }
				}
				""");
		place("new-tested-code.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);

		BuildResult result = runner(gradleVersion, "mutationRatchetCheck").build();

		assertEquals(TaskOutcome.SUCCESS, result.task(":mutationRatchetCheck").getOutcome());
		assertContains("ratchet: lenient: 0 no longer detected, 0 gone from the report",
			result.getOutput());
	}

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void lenientInCapitalsCountsAsLenient(String gradleVersion)
	{
		write("build.gradle", PLUGIN + """
			mutationRatchet {
			    strictness = 'LENIENT'
			}
			""");
		place("new-tested-code.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);

		BuildResult result = runner(gradleVersion, "mutationRatchetCheck").build();

		assertEquals(TaskOutcome.SUCCESS, result.task(":mutationRatchetCheck").getOutcome());
	}

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void anUnknownStrictnessFailsTheBuildAndNamesBothModes(String gradleVersion)
	{
		write("build.gradle", PLUGIN + """
			mutationRatchet {
			    strictness = 'sloppy'
			}
			""");
		place("new-tested-code.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);

		BuildResult result = runner(gradleVersion, "mutationRatchetCheck").buildAndFail();

		assertContains("strictness must be strict or lenient, not 'sloppy'", result.getOutput());
	}

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void strictnessSetToNullBringsBackTheDefault(String gradleVersion)
	{
		write("build.gradle", PLUGIN + """
			mutationRatchet {
			    strictness = 'lenient'
			    strictness = null
			}
			""");
		place("new-tested-code.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);

		BuildResult result = runner(gradleVersion, "mutationRatchetCheck").buildAndFail();

		assertEquals(TaskOutcome.FAILED, result.task(":mutationRatchetCheck").getOutcome());
		assertContains("new and detected", result.getOutput());
	}

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void lenientStillFailsWhenAMutantIsNoLongerDetected(String gradleVersion)
	{
		write("build.gradle", PLUGIN + """
			mutationRatchet {
			    strictness = 'lenient'
			}
			""");
		place("test-weakened.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);

		BuildResult result = runner(gradleVersion, "mutationRatchetCheck").buildAndFail();

		assertEquals(TaskOutcome.FAILED, result.task(":mutationRatchetCheck").getOutcome());
		assertContains("no longer detected: " + MATH_LINE, result.getOutput());
	}

	// strictness set on the task itself, not through the extension

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void lenientSetByNameOnTheTaskPassesWithNewDetectedMutantsWithoutADeprecation(
		String gradleVersion)
	{
		write("build.gradle", PLUGIN + """
			tasks.named('mutationRatchetCheck') {
			    strictness = 'lenient'
			}
			""");
		place("new-tested-code.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);

		BuildResult result = runner(gradleVersion, "--warning-mode=all", "mutationRatchetCheck")
			.build();

		assertEquals(TaskOutcome.SUCCESS, result.task(":mutationRatchetCheck").getOutcome());
		assertContains("ratchet: lenient: 0 no longer detected, 0 gone from the report",
			result.getOutput());
		assertFalse(result.getOutput().toLowerCase().contains("deprecat"), result.getOutput());
	}

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void lenientAsAnEnumConstantOnTheTaskPassesWithoutADeprecation(String gradleVersion)
	{
		write("build.gradle", PLUGIN + """
			tasks.named('mutationRatchetCheck') {
			    strictness = io.github.astrapi69.mutation.ratchet.Strictness.LENIENT
			}
			""");
		place("new-tested-code.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);

		BuildResult result = runner(gradleVersion, "--warning-mode=all", "mutationRatchetCheck")
			.build();

		assertEquals(TaskOutcome.SUCCESS, result.task(":mutationRatchetCheck").getOutcome());
		assertFalse(result.getOutput().toLowerCase().contains("deprecat"), result.getOutput());
	}

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void theTaskOverridesTheStrictnessOfTheExtension(String gradleVersion)
	{
		write("build.gradle", PLUGIN + """
			mutationRatchet {
			    strictness = 'lenient'
			}
			tasks.named('mutationRatchetCheck') {
			    strictness = io.github.astrapi69.mutation.ratchet.Strictness.STRICT
			}
			""");
		place("new-tested-code.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);

		BuildResult result = runner(gradleVersion, "mutationRatchetCheck").buildAndFail();

		assertEquals(TaskOutcome.FAILED, result.task(":mutationRatchetCheck").getOutcome());
		assertContains("new and detected", result.getOutput());
	}

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void anUnknownStrictnessOnTheTaskFailsTheBuildAndNamesBothModes(String gradleVersion)
	{
		write("build.gradle", PLUGIN + """
			tasks.named('mutationRatchetCheck') {
			    strictness = 'sloppy'
			}
			""");
		place("new-tested-code.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);

		BuildResult result = runner(gradleVersion, "mutationRatchetCheck").buildAndFail();

		assertContains("strictness must be strict or lenient, not 'sloppy'", result.getOutput());
	}

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void strictnessSetToNullOnTheTaskBringsBackTheStrictnessOfTheExtension(String gradleVersion)
	{
		write("build.gradle", PLUGIN + """
			mutationRatchet {
			    strictness = 'lenient'
			}
			tasks.named('mutationRatchetCheck') {
			    strictness = io.github.astrapi69.mutation.ratchet.Strictness.STRICT
			    strictness = null
			}
			""");
		place("new-tested-code.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);

		BuildResult result = runner(gradleVersion, "mutationRatchetCheck").build();

		assertEquals(TaskOutcome.SUCCESS, result.task(":mutationRatchetCheck").getOutcome());
		assertContains("ratchet: lenient: 0 no longer detected, 0 gone from the report",
			result.getOutput());
	}

	// where the report and the file are, and which task is named

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void theBuildScriptNamesOtherPlacesForTheReportAndTheFile(String gradleVersion)
	{
		write("build.gradle", PLUGIN + """
			mutationRatchet {
			    report = layout.projectDirectory.file('pit/mutations.xml')
			    baseline = file('config/ratchet/detected-mutants.txt')
			}
			""");
		place("all-detected.xml", "pit/mutations.xml");
		mkdirs("config/ratchet");
		Path baseline = project.toPath().resolve("config/ratchet/detected-mutants.txt");

		BuildResult updated = runner(gradleVersion, "mutationRatchetUpdate").build();
		BuildResult checked = runner(gradleVersion, "mutationRatchetCheck").build();

		assertContains("detected-mutants.txt: written with 15 detected mutants",
			updated.getOutput());
		assertEquals(mutantLines(fixture("all-detected.baseline.txt")), mutantLines(baseline));
		assertContains(
			"ratchet: the detected mutants of the report are the lines of detected-mutants.txt",
			checked.getOutput());
	}

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void inASubprojectTheNamedTaskHasThePathOfThatProject(String gradleVersion)
	{
		write("settings.gradle", "rootProject.name = 'consumer'\ninclude 'app'\n");
		write("build.gradle", "");
		write("app/build.gradle", PLUGIN);
		place("test-weakened.xml", "app/" + REPORT);
		place("all-detected.baseline.txt", "app/" + BASELINE);

		BuildResult result = runner(gradleVersion, ":app:mutationRatchetCheck").buildAndFail();

		assertEquals(TaskOutcome.FAILED, result.task(":app:mutationRatchetCheck").getOutcome());
		assertContains("rewrite the file and commit it: ./gradlew :app:mutationRatchetUpdate",
			result.getOutput());
	}

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void inSeveralProjectsEachProjectHasItsOwnReportAndFileAndAllPass(String gradleVersion)
	{
		write("settings.gradle", "rootProject.name = 'consumer'\ninclude 'app'\ninclude 'lib'\n");
		write("build.gradle", "");
		write("app/build.gradle", PLUGIN + """
			mutationRatchet {
			    report = layout.projectDirectory.file('pit/mutations.xml')
			    baseline = file('config/ratchet/detected-mutants.txt')
			}
			""");
		write("lib/build.gradle", PLUGIN + """
			mutationRatchet {
			    report = layout.projectDirectory.file('custom-pit/mutations.xml')
			    baseline = file('config/ratchet/detected-mutants.txt')
			}
			""");
		place("all-detected.xml", "app/pit/mutations.xml");
		mkdirs("app/config/ratchet");
		place("all-detected.xml", "lib/custom-pit/mutations.xml");
		mkdirs("lib/config/ratchet");

		BuildResult appUpdated = runner(gradleVersion, ":app:mutationRatchetUpdate").build();
		BuildResult libUpdated = runner(gradleVersion, ":lib:mutationRatchetUpdate").build();

		assertEquals(TaskOutcome.SUCCESS,
			appUpdated.task(":app:mutationRatchetUpdate").getOutcome());
		assertEquals(TaskOutcome.SUCCESS,
			libUpdated.task(":lib:mutationRatchetUpdate").getOutcome());

		BuildResult app = runner(gradleVersion, ":app:mutationRatchetCheck").build();
		BuildResult lib = runner(gradleVersion, ":lib:mutationRatchetCheck").build();

		assertEquals(TaskOutcome.SUCCESS, app.task(":app:mutationRatchetCheck").getOutcome());
		assertContains(
			"ratchet: the detected mutants of the report are the lines of detected-mutants.txt",
			app.getOutput());
		assertEquals(TaskOutcome.SUCCESS, lib.task(":lib:mutationRatchetCheck").getOutcome());
		assertContains(
			"ratchet: the detected mutants of the report are the lines of detected-mutants.txt",
			lib.getOutput());
	}

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void inSeparateCallsEachProjectPassesOrFailsOnItsOwn(String gradleVersion)
	{
		write("settings.gradle", "rootProject.name = 'consumer'\ninclude 'app'\ninclude 'lib'\n");
		write("build.gradle", "");
		write("app/build.gradle", PLUGIN);
		write("lib/build.gradle", PLUGIN);
		place("all-detected.xml", "app/" + REPORT);
		place("all-detected.baseline.txt", "app/" + BASELINE);
		place("test-weakened.xml", "lib/" + REPORT);
		place("all-detected.baseline.txt", "lib/" + BASELINE);

		BuildResult app = runner(gradleVersion, ":app:mutationRatchetCheck").build();
		BuildResult lib = runner(gradleVersion, ":lib:mutationRatchetCheck").buildAndFail();

		assertEquals(TaskOutcome.SUCCESS, app.task(":app:mutationRatchetCheck").getOutcome());
		assertEquals(TaskOutcome.FAILED, lib.task(":lib:mutationRatchetCheck").getOutcome());
		assertContains("no longer detected: " + MATH_LINE, lib.getOutput());
		assertContains("ratchet: if this is the intended state, rewrite the file and commit it: "
			+ "./gradlew :lib:mutationRatchetUpdate", lib.getOutput());
	}

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void inOneCallGradleStopsAtTheFailingTaskAndDoesNotRunTheOnesAfterIt(String gradleVersion)
	{
		failingProjectAndPassingProject();

		BuildResult build = runner(gradleVersion, ":lib:mutationRatchetCheck",
			":app:mutationRatchetCheck").buildAndFail();

		assertEquals(TaskOutcome.FAILED, build.task(":lib:mutationRatchetCheck").getOutcome());
		assertNull(build.task(":app:mutationRatchetCheck"), build.getOutput());
	}

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void withContinueEveryProjectRunsItsCheckAndTheBuildFails(String gradleVersion)
	{
		failingProjectAndPassingProject();

		BuildResult build = runner(gradleVersion, "--continue", ":lib:mutationRatchetCheck",
			":app:mutationRatchetCheck").buildAndFail();

		assertEquals(TaskOutcome.FAILED, build.task(":lib:mutationRatchetCheck").getOutcome());
		assertEquals(TaskOutcome.SUCCESS, build.task(":app:mutationRatchetCheck").getOutcome());
		assertContains("no longer detected: " + MATH_LINE, build.getOutput());
	}

	/** Two subprojects: lib, whose check fails, and app, whose check passes */
	private void failingProjectAndPassingProject()
	{
		write("settings.gradle", "rootProject.name = 'consumer'\ninclude 'app'\ninclude 'lib'\n");
		write("build.gradle", "");
		write("app/build.gradle", PLUGIN);
		write("lib/build.gradle", PLUGIN);
		place("test-weakened.xml", "lib/" + REPORT);
		place("all-detected.baseline.txt", "lib/" + BASELINE);
		place("all-detected.xml", "app/" + REPORT);
		place("all-detected.baseline.txt", "app/" + BASELINE);
	}

	// with PIT in the same build

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void bothTasksRunAfterATaskNamedPitestWhateverTheOrderOnTheCommandLine(String gradleVersion)
	{
		write("build.gradle", PLUGIN + """
			tasks.register('pitest', Copy) {
			    from 'what-pit-writes'
			    into layout.buildDirectory.dir('reports/pitest')
			}
			""");
		place("all-detected.xml", "what-pit-writes/mutations.xml");

		BuildResult updated = runner(gradleVersion, "mutationRatchetUpdate", "pitest").build();
		delete(REPORT);
		BuildResult checked = runner(gradleVersion, "mutationRatchetCheck", "pitest").build();

		assertEquals(TaskOutcome.SUCCESS, updated.task(":pitest").getOutcome());
		assertEquals(TaskOutcome.SUCCESS, updated.task(":mutationRatchetUpdate").getOutcome());
		assertEquals(TaskOutcome.SUCCESS, checked.task(":pitest").getOutcome());
		assertEquals(TaskOutcome.SUCCESS, checked.task(":mutationRatchetCheck").getOutcome());
		assertEquals(15, mutantLines(project.toPath().resolve(BASELINE)).size());
	}

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void theTasksDoNotRunPitThemselves(String gradleVersion)
	{
		write("build.gradle", PLUGIN + """
			tasks.register('pitest') {
			    doLast {
			        throw new GradleException('PIT was started')
			    }
			}
			""");
		place("all-detected.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);

		BuildResult result = runner(gradleVersion, "mutationRatchetCheck").build();

		assertEquals(TaskOutcome.SUCCESS, result.task(":mutationRatchetCheck").getOutcome());
		assertNull(result.task(":pitest"));
	}

	// the configuration cache

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void aStoredConfigurationIsUsedAgainAndTheFilesAreReadAnew(String gradleVersion)
	{
		place("all-detected.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);

		BuildResult first = runner(gradleVersion, "mutationRatchetCheck", "--configuration-cache")
			.build();
		place("test-weakened.xml", REPORT);
		BuildResult second = runner(gradleVersion, "mutationRatchetCheck", "--configuration-cache")
			.buildAndFail();

		assertEquals(TaskOutcome.SUCCESS, first.task(":mutationRatchetCheck").getOutcome());
		assertContains("Reusing configuration cache.", second.getOutput());
		assertContains("no longer detected: " + MATH_LINE, second.getOutput());
	}

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void withAStoredConfigurationUpdateWritesTheFileFromTheReportOfThatCall(String gradleVersion)
	{
		place("all-detected.xml", REPORT);
		Path baseline = project.toPath().resolve(BASELINE);

		BuildResult first = runner(gradleVersion, "mutationRatchetUpdate", "--configuration-cache")
			.build();
		place("new-tested-code.xml", REPORT);
		BuildResult second = runner(gradleVersion, "mutationRatchetUpdate", "--configuration-cache")
			.build();

		assertContains("mutation-baseline.txt: written with 15 detected mutants",
			first.getOutput());
		assertContains("Reusing configuration cache.", second.getOutput());
		assertContains("mutation-baseline.txt: written with 18 detected mutants",
			second.getOutput());
		assertEquals(mutantLines(fixture("new-tested-code.baseline.txt")), mutantLines(baseline));
	}

	// the job summary of GitHub Actions (#75)

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void inGitHubActionsCheckAndUpdateWriteTheJobSummary(String gradleVersion)
	{
		place("test-weakened.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);
		Path summary = project.toPath().resolve("step-summary.md");

		runner(gradleVersion, summary, "mutationRatchetCheck").buildAndFail();
		runner(gradleVersion, summary, "mutationRatchetUpdate").build();

		String text = read(summary);
		assertTrue(text.startsWith("### Mutation ratchet: check, strict\n\n"
			+ "14 of 15 mutants detected (93%). 1 no longer detected, 0 gone from the report, "
			+ "0 new and detected.\n\n"), text);
		assertContains(
			"| no longer detected | `io.github.astrapi69.mutantenjagd.PriceCalculator` "
				+ "| `total` | `MathMutator` | `Replaced integer multiplication with division` |\n",
			text);
		assertContains("rewrite the file and commit it: `./gradlew mutationRatchetUpdate`.\n\n"
			+ "### Mutation ratchet: update\n\n14 of 15 mutants detected (93%). "
			+ "`mutation-baseline.txt` written with 14 detected mutants.\n\n", text);
	}

	/**
	 * The variable is read when the task runs, not when the build is configured: GitHub Actions
	 * names another file for every step, and a stored configuration must not keep the first
	 */
	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void withAStoredConfigurationTheJobSummaryIsTheFileOfTheRun(String gradleVersion)
	{
		place("all-detected.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);
		Path first = project.toPath().resolve("first-step.md");
		Path second = project.toPath().resolve("second-step.md");

		runner(gradleVersion, first, "mutationRatchetCheck", "--configuration-cache").build();
		BuildResult again = runner(gradleVersion, second, "mutationRatchetCheck",
			"--configuration-cache").build();

		assertContains("Reusing configuration cache.", again.getOutput());
		for (Path summary : List.of(first, second))
		{
			assertEquals("### Mutation ratchet: check, strict\n\n15 of 15 mutants detected (100%). "
				+ "No difference: the detected mutants of the report are the lines of "
				+ "`mutation-baseline.txt`.\n\n", read(summary));
		}
	}

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void aJobSummaryThatCannotBeWrittenIsAWarningAndLeavesTheResultAsItIs(String gradleVersion)
	{
		place("all-detected.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);

		BuildResult result = runner(gradleVersion, project.toPath(), "mutationRatchetCheck")
			.build();

		assertEquals(TaskOutcome.SUCCESS, result.task(":mutationRatchetCheck").getOutcome());
		assertContains("cannot write the job summary " + project.toPath() + ": ",
			result.getOutput());
	}

	// how a person finds the tasks

	@ParameterizedTest(name = "Gradle {0}")
	@MethodSource("gradleVersions")
	void theTasksAreListedWithWhatTheyDo(String gradleVersion)
	{
		BuildResult result = runner(gradleVersion, "tasks", "--group", "verification").build();

		assertContains("mutationRatchetCheck - ", result.getOutput());
		assertContains("mutationRatchetUpdate - ", result.getOutput());
	}

	private GradleRunner runner(String gradleVersion, String... arguments)
	{
		return runner(gradleVersion, (Path)null, arguments);
	}

	/**
	 * A build whose tasks write the job summary to the given file, or none where it is null. GitHub
	 * Actions sets GITHUB_STEP_SUMMARY for every step, the one that runs these tests included; the
	 * build gets the environment of this JVM without it, so that no test writes to the summary of
	 * that job
	 */
	private GradleRunner runner(String gradleVersion, Path summary, String... arguments)
	{
		coverage(gradleVersion, Arrays.asList(arguments).contains("--configuration-cache"));
		Map<String, String> environment = new HashMap<>(System.getenv());
		environment.remove(SUMMARY);
		if (summary != null)
		{
			environment.put(SUMMARY, summary.toString());
		}
		return GradleRunner.create().withProjectDir(project).withGradleVersion(gradleVersion)
			.withPluginClasspath().withEnvironment(environment).withArguments(arguments)
			.forwardOutput();
	}

	/**
	 * The plugin runs in the daemon of TestKit, not in this JVM: the build of this repository hands
	 * over the agent of JaCoCo, so that the coverage of the tests includes it. Gradle 8 refuses an
	 * agent in a TestKit build with the configuration cache ("support for using a Java agent with
	 * TestKit builds is not yet implemented with the configuration cache", Gradle 8.14.4), so such
	 * a build runs without it there
	 */
	private void coverage(String gradleVersion, boolean configurationCache)
	{
		String agent = System.getProperty("functionalTestJacocoAgent");
		boolean refused = configurationCache && gradleVersion.startsWith("8.");
		if (agent == null || agent.isEmpty() || refused)
		{
			try
			{
				Files.deleteIfExists(project.toPath().resolve("gradle.properties"));
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
			return;
		}
		write("gradle.properties", "org.gradle.jvmargs=" + agent.replace("\\", "\\\\") + "\n");
	}

	/** A fixture of the script's tests; the tests run in the module's directory */
	private static Path fixture(String name)
	{
		return Path.of("..", "tests", "fixtures", name);
	}

	/** Puts a fixture of the script's tests into the project, over what is there */
	private Path place(String fixture, String at)
	{
		try
		{
			Path target = project.toPath().resolve(at);
			Files.createDirectories(target.getParent());
			return Files.copy(fixture(fixture), target, StandardCopyOption.REPLACE_EXISTING);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	private Path mkdirs(String directory)
	{
		try
		{
			return Files.createDirectories(project.toPath().resolve(directory));
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	private void delete(String file)
	{
		try
		{
			Files.delete(project.toPath().resolve(file));
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	private void write(String file, String content)
	{
		try
		{
			Path target = project.toPath().resolve(file);
			Files.createDirectories(target.getParent());
			Files.writeString(target, content, StandardCharsets.UTF_8);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	private static String read(Path path)
	{
		try
		{
			return Files.readString(path, StandardCharsets.UTF_8);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/** The lines of a baseline file that name a mutant */
	private static List<String> mutantLines(Path path)
	{
		return read(path).lines().filter(line -> !line.isEmpty() && !line.startsWith("#"))
			.collect(Collectors.toList());
	}

	private static void assertContains(String part, String text)
	{
		assertTrue(text.contains(part), () -> "expected <" + part + "> in <" + text + ">");
	}
}
