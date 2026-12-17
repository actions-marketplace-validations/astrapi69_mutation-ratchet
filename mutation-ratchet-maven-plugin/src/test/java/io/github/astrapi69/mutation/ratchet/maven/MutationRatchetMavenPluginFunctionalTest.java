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
package io.github.astrapi69.mutation.ratchet.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;

/**
 * Runs {@code mutation-ratchet-maven-plugin} the way a project that uses it does: in a Maven build
 * of its own, started as a process, on every Maven version in {@code functionalTestMavenVersions}.
 * <p>
 * The build of this repository publishes the plugin and the core into a repository in its build
 * directory, and Maven is set to take everything from there and nothing from the network: a build
 * that passes here needed nothing but the plugin and the core. The reports and the baseline files
 * are those of the script's tests. PIT itself never runs here: its report lies where PIT would have
 * written it
 */
class MutationRatchetMavenPluginFunctionalTest
{

	/** The plugin as the build of this repository publishes it */
	static final String GROUP = System.getProperty("pluginGroup");
	static final String ARTIFACT = "mutation-ratchet-maven-plugin";
	static final String VERSION = System.getProperty("pluginVersion");
	static final Path REPOSITORY = Path.of(System.getProperty("functionalTestRepository"));

	/** Where the plugin looks for PIT's report and for the baseline file when nothing is set */
	static final String REPORT = "target/pit-reports/mutations.xml";
	static final String BASELINE = "mutation-baseline.txt";

	/** The mutant that the report test-weakened.xml no longer holds as a detected one */
	static final String MATH_LINE = "io.github.astrapi69.mutantenjagd.PriceCalculator | total | "
		+ "MathMutator | Replaced integer multiplication with division";

	/** The variable through which GitHub Actions names the file of a step's job summary */
	static final String SUMMARY = "GITHUB_STEP_SUMMARY";

	/** The goal check as part of the build, in the phase its descriptor names */
	static final String BOUND_TO_THE_BUILD = """
		        <executions>
		          <execution>
		            <goals>
		              <goal>check</goal>
		            </goals>
		          </execution>
		        </executions>
		""";

	/**
	 * What Maven keeps between the builds of one run of these tests: its settings, its local
	 * repository and a home directory. All three are empty when the run starts, so the plugin comes
	 * from the repository of this build and not from an older copy, and nothing of the person who
	 * runs the tests is read
	 */
	@TempDir
	static Path ofMaven;

	static Path settings;

	@TempDir
	Path project;

	static Stream<String> mavenVersions()
	{
		return Arrays.stream(System.getProperty("functionalTestMavenVersions").split(","));
	}

	/**
	 * Every repository a build names, Maven's own included, is the one of this build, with releases
	 * and snapshots: the plugin is a snapshot until it is released
	 */
	@BeforeAll
	static void mavenTakesEverythingFromTheRepositoryOfThisBuild() throws IOException
	{
		String everything = """
			      <id>central</id>
			      <url>https://repo.maven.apache.org/maven2</url>
			      <releases><enabled>true</enabled></releases>
			      <snapshots><enabled>true</enabled><updatePolicy>always</updatePolicy></snapshots>
			""";
		Files.createDirectories(ofMaven.resolve("home"));
		settings = Files.writeString(ofMaven.resolve("settings.xml"), """
			<?xml version="1.0" encoding="UTF-8"?>
			<settings xmlns="http://maven.apache.org/SETTINGS/1.0.0">
			  <mirrors>
			    <mirror>
			      <id>repository-of-this-build</id>
			      <mirrorOf>*</mirrorOf>
			      <url>%s</url>
			    </mirror>
			  </mirrors>
			  <profiles>
			    <profile>
			      <id>repository-of-this-build</id>
			      <repositories>
			        <repository>
			%s        </repository>
			      </repositories>
			      <pluginRepositories>
			        <pluginRepository>
			%s        </pluginRepository>
			      </pluginRepositories>
			    </profile>
			  </profiles>
			  <activeProfiles>
			    <activeProfile>repository-of-this-build</activeProfile>
			  </activeProfiles>
			</settings>
			""".formatted(REPOSITORY.toUri(), everything, everything), StandardCharsets.UTF_8);
	}

	@BeforeEach
	void aProjectThatNamesThePlugin()
	{
		write("pom.xml", pom(plugin("")));
	}

	// check

	@ParameterizedTest(name = "Maven {0}")
	@MethodSource("mavenVersions")
	void checkPassesWhenTheDetectedMutantsOfTheReportAreTheLinesOfTheFile(String mavenVersion)
	{
		place("all-detected.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);

		Build build = maven(mavenVersion, "mutation-ratchet:check");

		assertEquals(0, build.exitCode(), build.output());
		assertContains("report: 15 of 15 mutants detected (100%)", build.output());
		assertContains("mutation-baseline.txt: 15 detected mutants", build.output());
		assertContains(
			"ratchet: the detected mutants of the report are the lines of mutation-baseline.txt",
			build.output());
	}

	@ParameterizedTest(name = "Maven {0}")
	@MethodSource("mavenVersions")
	void checkFailsTheBuildWhenATestIsWeakenedAndNamesTheMutantAndTheGoalThatRewritesTheFile(
		String mavenVersion)
	{
		place("test-weakened.xml", REPORT);
		Path baseline = place("all-detected.baseline.txt", BASELINE);
		String before = read(baseline);

		Build build = maven(mavenVersion, "mutation-ratchet:check");

		assertEquals(1, build.exitCode(), build.output());
		assertContains("report: 14 of 15 mutants detected (93%)", build.output());
		assertContains("no longer detected: " + MATH_LINE, build.output());
		assertContains("ratchet: 1 no longer detected, 0 gone from the report, 0 new and detected",
			build.output());
		assertContains("ratchet: if this is the intended state, rewrite the file and commit it: "
			+ "mvn mutation-ratchet:update", build.output());
		assertContains("The detected mutants of the report are not the lines of the baseline file",
			build.output());
		assertContains("BUILD FAILURE", build.output());
		assertEquals(before, read(baseline));
	}

	@ParameterizedTest(name = "Maven {0}")
	@MethodSource("mavenVersions")
	void aFailedCheckShowsTheDifferencesEvenInAQuietBuild(String mavenVersion)
	{
		place("test-weakened.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);

		Build build = maven(mavenVersion, "mutation-ratchet:check", "--quiet");

		assertEquals(1, build.exitCode(), build.output());
		assertContains("no longer detected: " + MATH_LINE, build.output());
		assertContains("mvn mutation-ratchet:update", build.output());
	}

	@ParameterizedTest(name = "Maven {0}")
	@MethodSource("mavenVersions")
	void aPassedCheckSaysNothingInAQuietBuild(String mavenVersion)
	{
		place("all-detected.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);

		Build build = maven(mavenVersion, "mutation-ratchet:check", "--quiet");

		assertEquals(0, build.exitCode(), build.output());
		assertFalse(build.output().contains("ratchet:"), build.output());
		assertFalse(build.output().contains("report:"), build.output());
	}

	@ParameterizedTest(name = "Maven {0}")
	@MethodSource("mavenVersions")
	void mavenHasNothingToWarnOfInABuildWithThePlugin(String mavenVersion)
	{
		place("all-detected.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);

		// verbose: Maven then names what it holds against a plugin itself, not only against the
		// way a POM uses it
		Build build = maven(mavenVersion, "mutation-ratchet:check",
			"-Dmaven.plugin.validation=verbose");

		assertEquals(0, build.exitCode(), build.output());
		assertFalse(build.output().contains("[WARNING]"), build.output());
	}

	// update

	@ParameterizedTest(name = "Maven {0}")
	@MethodSource("mavenVersions")
	void updateWritesTheFileWithTheGoalThatRewritesItAndCheckPassesAfterIt(String mavenVersion)
	{
		place("new-tested-code.xml", REPORT);
		Path baseline = project.resolve(BASELINE);

		Build updated = maven(mavenVersion, "mutation-ratchet:update");
		Build checked = maven(mavenVersion, "mutation-ratchet:check");

		assertEquals(0, updated.exitCode(), updated.output());
		assertContains("mutation-baseline.txt: written with 18 detected mutants", updated.output());
		assertEquals(mutantLines(fixture("new-tested-code.baseline.txt")), mutantLines(baseline));
		assertContains("# are not these lines. Do not edit by hand. Rewrite with:\n"
			+ "# mvn mutation-ratchet:update\n", read(baseline));
		assertEquals(0, checked.exitCode(), checked.output());
	}

	// the job summary of GitHub Actions (#75)

	@ParameterizedTest(name = "Maven {0}")
	@MethodSource("mavenVersions")
	void inGitHubActionsCheckAndUpdateWriteTheJobSummary(String mavenVersion)
	{
		place("test-weakened.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);
		Path summary = project.resolve("step-summary.md");

		Build checked = maven(summary, mavenVersion, "mutation-ratchet:check");
		Build updated = maven(summary, mavenVersion, "mutation-ratchet:update");

		assertEquals(1, checked.exitCode(), checked.output());
		assertEquals(0, updated.exitCode(), updated.output());
		String text = read(summary);
		assertTrue(text.startsWith("### Mutation ratchet: check, strict\n\n"
			+ "14 of 15 mutants detected (93%). 1 no longer detected, 0 gone from the report, "
			+ "0 new and detected.\n\n"), text);
		assertContains(
			"| no longer detected | `io.github.astrapi69.mutantenjagd.PriceCalculator` "
				+ "| `total` | `MathMutator` | `Replaced integer multiplication with division` |\n",
			text);
		assertContains("rewrite the file and commit it: `mvn mutation-ratchet:update`.\n\n"
			+ "### Mutation ratchet: update\n\n14 of 15 mutants detected (93%). "
			+ "`mutation-baseline.txt` written with 14 detected mutants.\n\n", text);
	}

	@ParameterizedTest(name = "Maven {0}")
	@MethodSource("mavenVersions")
	void aJobSummaryThatCannotBeWrittenIsAWarningAndLeavesTheResultAsItIs(String mavenVersion)
	{
		place("all-detected.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);

		Build build = maven(project, mavenVersion, "mutation-ratchet:check");

		assertEquals(0, build.exitCode(), build.output());
		assertContains("[WARNING] cannot write the job summary " + project + ": ", build.output());
	}

	// what cannot work

	@ParameterizedTest(name = "Maven {0}")
	@MethodSource("mavenVersions")
	void withoutAReportTheBuildFailsAndSaysWhatPitHasToWrite(String mavenVersion)
	{
		place("all-detected.baseline.txt", BASELINE);

		Build checked = maven(mavenVersion, "mutation-ratchet:check");
		Build updated = maven(mavenVersion, "mutation-ratchet:update");

		for (Build build : List.of(checked, updated))
		{
			assertEquals(1, build.exitCode(), build.output());
			assertContains("cannot read the report ", build.output());
			assertContains("mutations.xml: no such file or directory", build.output());
			assertContains("<outputFormats>", build.output());
			assertContains("timestampedReports", build.output());
		}
	}

	@ParameterizedTest(name = "Maven {0}")
	@MethodSource("mavenVersions")
	void withoutTheFileTheBuildFailsAndNamesTheGoalThatMakesIt(String mavenVersion)
	{
		place("all-detected.xml", REPORT);

		Build build = maven(mavenVersion, "mutation-ratchet:check");

		assertEquals(1, build.exitCode(), build.output());
		assertContains("cannot read the baseline file ", build.output());
		assertContains("mutation-baseline.txt: no such file or directory", build.output());
		assertContains("make it with: mvn mutation-ratchet:update", build.output());
		assertFalse(build.output().contains("outputFormats"), build.output());
	}

	// edge-case fixture matrix, shared across script, core and plugins

	@ParameterizedTest(name = "Maven {0}")
	@MethodSource("mavenVersions")
	void anEmptyReportFailsTheBuildForCheckAndForUpdate(String mavenVersion)
	{
		place("all-detected.baseline.txt", BASELINE);
		place("empty.xml", REPORT);

		Build checked = maven(mavenVersion, "mutation-ratchet:check");
		Build updated = maven(mavenVersion, "mutation-ratchet:update");

		for (Build build : List.of(checked, updated))
		{
			assertEquals(1, build.exitCode(), build.output());
			assertContains("no mutants", build.output());
		}
	}

	@ParameterizedTest(name = "Maven {0}")
	@MethodSource("mavenVersions")
	void aBrokenXmlReportFailsTheBuild(String mavenVersion)
	{
		place("all-detected.baseline.txt", BASELINE);
		place("broken.xml", REPORT);

		Build build = maven(mavenVersion, "mutation-ratchet:check");

		assertEquals(1, build.exitCode(), build.output());
		assertContains("cannot read the report ", build.output());
		assertContains("mutations.xml", build.output());
	}

	@ParameterizedTest(name = "Maven {0}")
	@MethodSource("mavenVersions")
	void aReportWithPipeAndSpecialCharsInDescriptionPassesWithMatchingBaseline(String mavenVersion)
	{
		write("pom.xml", pom(plugin("""
			    <configuration>
			      <report>pipe/mutations.xml</report>
			      <baseline>config/ratchet/pipe-baseline.txt</baseline>
			    </configuration>
			""")));
		place("pipe-chars.xml", "pipe/mutations.xml");
		mkdirs("config/ratchet");
		place("pipe-chars.baseline.txt", "config/ratchet/pipe-baseline.txt");

		Build checked = maven(mavenVersion, "mutation-ratchet:check");

		assertEquals(0, checked.exitCode(), checked.output());
		assertContains(
			"ratchet: the detected mutants of the report are the lines of " + "pipe-baseline.txt",
			checked.output());
	}

	@ParameterizedTest(name = "Maven {0}")
	@MethodSource("mavenVersions")
	void aReportWithDuplicateMutantsPassesWithMatchingBaseline(String mavenVersion)
	{
		write("pom.xml", pom(plugin("""
			    <configuration>
			      <report>dup/mutations.xml</report>
			      <baseline>config/ratchet/dup-baseline.txt</baseline>
			    </configuration>
			""")));
		place("duplicate.xml", "dup/mutations.xml");
		mkdirs("config/ratchet");
		place("duplicate.baseline.txt", "config/ratchet/dup-baseline.txt");

		Build checked = maven(mavenVersion, "mutation-ratchet:check");

		assertEquals(0, checked.exitCode(), checked.output());
		assertContains(
			"ratchet: the detected mutants of the report are the lines of " + "dup-baseline.txt",
			checked.output());
	}

	@ParameterizedTest(name = "Maven {0}")
	@MethodSource("mavenVersions")
	void aFailedCheckSaysWhenNewLinesDifferFromLinesOfTheFileOnlyInALambdasNumber(
		String mavenVersion)
	{
		write("pom.xml", pom(plugin("""
			    <configuration>
			      <report>lambda/mutations.xml</report>
			      <baseline>config/ratchet/lambda-baseline.txt</baseline>
			    </configuration>
			""")));
		place("lambda-renamed.xml", "lambda/mutations.xml");
		mkdirs("config/ratchet");
		place("lambda-renamed.baseline.txt", "config/ratchet/lambda-baseline.txt");

		Build checked = maven(mavenVersion, "mutation-ratchet:check");

		assertEquals(1, checked.exitCode(), checked.output());
		assertContains("ratchet: 2 new and detected differ from a line of the file only in a "
			+ "lambda's number; ", checked.output());
	}

	// where the report and the file are

	@ParameterizedTest(name = "Maven {0}")
	@MethodSource("mavenVersions")
	void thePomNamesOtherPlacesForTheReportAndTheFile(String mavenVersion)
	{
		write("pom.xml", pom(plugin("""
			        <configuration>
			          <report>pit/mutations.xml</report>
			          <baseline>config/ratchet/detected-mutants.txt</baseline>
			        </configuration>
			""")));
		place("all-detected.xml", "pit/mutations.xml");
		mkdirs("config/ratchet");
		Path baseline = project.resolve("config/ratchet/detected-mutants.txt");

		Build updated = maven(mavenVersion, "mutation-ratchet:update");
		Build checked = maven(mavenVersion, "mutation-ratchet:check");

		assertEquals(0, updated.exitCode(), updated.output());
		assertContains("detected-mutants.txt: written with 15 detected mutants", updated.output());
		assertEquals(mutantLines(fixture("all-detected.baseline.txt")), mutantLines(baseline));
		assertEquals(0, checked.exitCode(), checked.output());
		assertContains(
			"ratchet: the detected mutants of the report are the lines of detected-mutants.txt",
			checked.output());
	}

	@ParameterizedTest(name = "Maven {0}")
	@MethodSource("mavenVersions")
	void theCommandLineNamesOtherPlacesForTheReportAndTheFile(String mavenVersion)
	{
		place("all-detected.xml", "pit/mutations.xml");
		Path baseline = project.resolve("detected-mutants.txt");

		Build updated = maven(mavenVersion, "mutation-ratchet:update",
			"-DmutationRatchet.report=pit/mutations.xml",
			"-DmutationRatchet.baseline=detected-mutants.txt");
		Build checked = maven(mavenVersion, "mutation-ratchet:check",
			"-DmutationRatchet.report=pit/mutations.xml",
			"-DmutationRatchet.baseline=detected-mutants.txt");

		assertEquals(0, updated.exitCode(), updated.output());
		assertEquals(mutantLines(fixture("all-detected.baseline.txt")), mutantLines(baseline));
		assertEquals(0, checked.exitCode(), checked.output());
		assertContains(
			"ratchet: the detected mutants of the report are the lines of detected-mutants.txt",
			checked.output());
	}

	// strictness

	@ParameterizedTest(name = "Maven {0}")
	@MethodSource("mavenVersions")
	void strictByDefaultFailsWhenNewDetectedMutantsAreNotInTheFile(String mavenVersion)
	{
		place("new-tested-code.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);

		Build build = maven(mavenVersion, "mutation-ratchet:check");

		assertEquals(1, build.exitCode(), build.output());
		assertContains("new and detected", build.output());
		assertContains("BUILD FAILURE", build.output());
	}

	@ParameterizedTest(name = "Maven {0}")
	@MethodSource("mavenVersions")
	void lenientOnTheCommandLinePassesWithNewDetectedMutants(String mavenVersion)
	{
		place("new-tested-code.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);

		Build build = maven(mavenVersion, "mutation-ratchet:check",
			"-DmutationRatchet.strictness=lenient");

		assertEquals(0, build.exitCode(), build.output());
		assertContains("ratchet: lenient: 0 no longer detected, 0 gone from the report",
			build.output());
	}

	@ParameterizedTest(name = "Maven {0}")
	@MethodSource("mavenVersions")
	void lenientInThePomStillFailsWhenAMutantIsNoLongerDetected(String mavenVersion)
	{
		write("pom.xml", pom(plugin("""
			<configuration>
			  <strictness>lenient</strictness>
			</configuration>
			""")));
		place("test-weakened.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);

		Build build = maven(mavenVersion, "mutation-ratchet:check");

		assertEquals(1, build.exitCode(), build.output());
		assertContains("no longer detected: " + MATH_LINE, build.output());
	}

	// as part of the build

	@ParameterizedTest(name = "Maven {0}")
	@MethodSource("mavenVersions")
	void boundToTheBuildTheCheckRunsInThePhaseVerifyAndNotBeforeIt(String mavenVersion)
	{
		write("pom.xml", pom(plugin(BOUND_TO_THE_BUILD)));
		place("test-weakened.xml", REPORT);
		place("all-detected.baseline.txt", BASELINE);

		Build packaged = maven(mavenVersion, "package");
		Build verified = maven(mavenVersion, "verify");

		assertEquals(0, packaged.exitCode(), packaged.output());
		assertFalse(packaged.output().contains("ratchet:"), packaged.output());
		assertEquals(1, verified.exitCode(), verified.output());
		assertContains("no longer detected: " + MATH_LINE, verified.output());
	}

	@ParameterizedTest(name = "Maven {0}")
	@MethodSource("mavenVersions")
	void inAModuleTheReportAndTheFileAreThoseOfThatModule(String mavenVersion)
	{
		write("pom.xml", pom("""
			  <modules>
			    <module>app</module>
			  </modules>
			"""));
		write("app/pom.xml", """
			<?xml version="1.0" encoding="UTF-8"?>
			<project xmlns="http://maven.apache.org/POM/4.0.0">
			  <modelVersion>4.0.0</modelVersion>
			  <parent>
			    <groupId>example</groupId>
			    <artifactId>consumer</artifactId>
			    <version>1</version>
			  </parent>
			  <artifactId>app</artifactId>
			  <packaging>pom</packaging>
			%s</project>
			""".formatted(plugin(BOUND_TO_THE_BUILD)));
		place("all-detected.xml", "app/" + REPORT);
		place("all-detected.baseline.txt", "app/" + BASELINE);

		// started at the top, where neither a report nor a file is
		Build build = maven(mavenVersion, "verify");

		assertEquals(0, build.exitCode(), build.output());
		assertContains(
			"ratchet: the detected mutants of the report are the lines of mutation-baseline.txt",
			build.output());
	}

	@ParameterizedTest(name = "Maven {0}")
	@MethodSource("mavenVersions")
	void inSeveralModulesEachModuleHasItsOwnReportAndFileAndAllPass(String mavenVersion)
	{
		write("pom.xml", pom("""
				<modules>
				  <module>app</module>
				  <module>lib</module>
				</modules>
			"""));
		write("app/pom.xml", """
			<?xml version="1.0" encoding="UTF-8"?>
			<project xmlns="http://maven.apache.org/POM/4.0.0">
			  <modelVersion>4.0.0</modelVersion>
			  <parent>
			    <groupId>example</groupId>
			    <artifactId>consumer</artifactId>
			    <version>1</version>
			  </parent>
			  <artifactId>app</artifactId>
			  <packaging>pom</packaging>
			%s</project>
			""".formatted(plugin(BOUND_TO_THE_BUILD)));
		write("lib/pom.xml", """
			<?xml version="1.0" encoding="UTF-8"?>
			<project xmlns="http://maven.apache.org/POM/4.0.0">
			  <modelVersion>4.0.0</modelVersion>
			  <parent>
			    <groupId>example</groupId>
			    <artifactId>consumer</artifactId>
			    <version>1</version>
			  </parent>
			  <artifactId>lib</artifactId>
			  <packaging>pom</packaging>
			%s</project>
			""".formatted(plugin(BOUND_TO_THE_BUILD + """
			    <configuration>
			      <report>custom-pit/mutations.xml</report>
			      <baseline>config/ratchet/detected-mutants.txt</baseline>
			    </configuration>
			""")));
		place("all-detected.xml", "app/" + REPORT);
		place("all-detected.baseline.txt", "app/" + BASELINE);
		place("all-detected.xml", "lib/custom-pit/mutations.xml");
		place("all-detected.baseline.txt", "lib/config/ratchet/detected-mutants.txt");

		Build build = maven(mavenVersion, "verify");

		assertEquals(0, build.exitCode(), build.output());
		assertContains(
			"ratchet: the detected mutants of the report are the lines of mutation-baseline.txt",
			build.output());
		assertContains(
			"ratchet: the detected mutants of the report are the lines of detected-mutants.txt",
			build.output());
	}

	@ParameterizedTest(name = "Maven {0}")
	@MethodSource("mavenVersions")
	void inSeveralModulesAModuleBeforeTheFailingOneHasRunItsCheck(String mavenVersion)
	{
		write("pom.xml", pom("""
				<modules>
				  <module>app</module>
				  <module>lib</module>
				</modules>
			"""));
		write("app/pom.xml", """
			<?xml version="1.0" encoding="UTF-8"?>
			<project xmlns="http://maven.apache.org/POM/4.0.0">
			  <modelVersion>4.0.0</modelVersion>
			  <parent>
			    <groupId>example</groupId>
			    <artifactId>consumer</artifactId>
			    <version>1</version>
			  </parent>
			  <artifactId>app</artifactId>
			  <packaging>pom</packaging>
			%s</project>
			""".formatted(plugin(BOUND_TO_THE_BUILD)));
		write("lib/pom.xml", """
			<?xml version="1.0" encoding="UTF-8"?>
			<project xmlns="http://maven.apache.org/POM/4.0.0">
			  <modelVersion>4.0.0</modelVersion>
			  <parent>
			    <groupId>example</groupId>
			    <artifactId>consumer</artifactId>
			    <version>1</version>
			  </parent>
			  <artifactId>lib</artifactId>
			  <packaging>pom</packaging>
			%s</project>
			""".formatted(plugin(BOUND_TO_THE_BUILD)));
		place("all-detected.xml", "app/" + REPORT);
		place("all-detected.baseline.txt", "app/" + BASELINE);
		place("test-weakened.xml", "lib/" + REPORT);
		place("all-detected.baseline.txt", "lib/" + BASELINE);

		Build build = maven(mavenVersion, "verify");

		assertEquals(1, build.exitCode(), build.output());
		assertContains(
			"ratchet: the detected mutants of the report are the lines of mutation-baseline.txt",
			build.output());
		assertContains("no longer detected: " + MATH_LINE, build.output());
		assertContains("BUILD FAILURE", build.output());
	}

	@ParameterizedTest(name = "Maven {0}")
	@MethodSource("mavenVersions")
	void inSeveralModulesMavenStopsAtTheFailingModuleAndSkipsTheOnesAfterIt(String mavenVersion)
	{
		failingModuleBeforePassingModule();

		Build build = maven(mavenVersion, "verify");

		assertEquals(1, build.exitCode(), build.output());
		assertContains("no longer detected: " + MATH_LINE, build.output());
		assertContains("SKIPPED", build.output());
		assertFalse(build.output().contains(
			"ratchet: the detected mutants of the report are the lines of mutation-baseline.txt"),
			build.output());
	}

	@ParameterizedTest(name = "Maven {0}")
	@MethodSource("mavenVersions")
	void withFailAtEndEveryModuleRunsItsCheckAndTheBuildFailsAtTheEnd(String mavenVersion)
	{
		failingModuleBeforePassingModule();

		Build build = maven(mavenVersion, "--fail-at-end", "verify");

		assertEquals(1, build.exitCode(), build.output());
		assertContains("no longer detected: " + MATH_LINE, build.output());
		assertContains(
			"ratchet: the detected mutants of the report are the lines of mutation-baseline.txt",
			build.output());
		assertContains("BUILD FAILURE", build.output());
	}

	/** Two modules in reactor order: lib, whose check fails, then app, whose check passes */
	private void failingModuleBeforePassingModule()
	{
		write("pom.xml", pom("""
				<modules>
				  <module>lib</module>
				  <module>app</module>
				</modules>
			"""));
		for (String module : new String[] { "lib", "app" })
		{
			write(module + "/pom.xml", """
				<?xml version="1.0" encoding="UTF-8"?>
				<project xmlns="http://maven.apache.org/POM/4.0.0">
				  <modelVersion>4.0.0</modelVersion>
				  <parent>
				    <groupId>example</groupId>
				    <artifactId>consumer</artifactId>
				    <version>1</version>
				  </parent>
				  <artifactId>%s</artifactId>
				  <packaging>pom</packaging>
				%s</project>
				""".formatted(module, plugin(BOUND_TO_THE_BUILD)));
		}
		place("test-weakened.xml", "lib/" + REPORT);
		place("all-detected.baseline.txt", "lib/" + BASELINE);
		place("all-detected.xml", "app/" + REPORT);
		place("all-detected.baseline.txt", "app/" + BASELINE);
	}

	// what the build of this repository publishes

	@Test
	void thePublishedPomIsThatOfAMavenPluginAndNeedsOnlyTheCore() throws Exception
	{
		Document pom;
		try (InputStream in = Files.newInputStream(published(".pom")))
		{
			pom = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(in);
		}

		assertEquals("maven-plugin", text(pom, "/project/packaging"));
		assertEquals(List.of(GROUP + ":mutation-ratchet-core:" + VERSION + ":runtime"),
			texts(pom, "/project/dependencies/dependency",
				"concat(groupId, ':', artifactId, ':', version, ':', scope)"));
	}

	@Test
	void theDescriptorInThePublishedJarNamesThePrefixTheTwoGoalsAndTheCore() throws Exception
	{
		Document descriptor = descriptor();

		assertEquals("mutation-ratchet", text(descriptor, "/plugin/goalPrefix"));
		assertEquals(List.of("check", "update"),
			texts(descriptor, "/plugin/mojos/mojo", "string(goal)").stream().sorted()
				.collect(Collectors.toList()));
		assertEquals("verify", text(descriptor, "/plugin/mojos/mojo[goal='check']/phase"));
		assertEquals("", text(descriptor, "/plugin/mojos/mojo[goal='update']/phase"));
		assertEquals("true", text(descriptor, "/plugin/mojos/mojo[goal='check']/threadSafe"));
		assertEquals("true", text(descriptor, "/plugin/mojos/mojo[goal='update']/threadSafe"));
		assertEquals(List.of(GROUP + ":mutation-ratchet-core"), texts(descriptor,
			"/plugin/dependencies/dependency", "concat(groupId, ':', artifactId)"));
	}

	/**
	 * The descriptions of the descriptor are what Maven shows of a goal and its parameters to
	 * whoever asks for them: plain text, so no tag of Javadoc and no markup stands in them
	 */
	@Test
	void theDescriptorDescribesTheGoalsAndTheirParametersInPlainText() throws Exception
	{
		Document descriptor = descriptor();

		for (String goal : List.of("check", "update"))
		{
			String parameter = "/plugin/mojos/mojo[goal='" + goal + "']/parameters/parameter";
			assertEquals(
				"PIT's report, the file mutations.xml. Unless set, the place the plugin "
					+ "org.pitest:pitest-maven writes it to when its own directory is not set.",
				inOneLine(text(descriptor, parameter + "[name='report']/description")));
			assertEquals(
				"The baseline file: the detected mutants of the last accepted run, one in a "
					+ "line, kept in the repository. Unless set, mutation-baseline.txt beside "
					+ "the POM.",
				inOneLine(text(descriptor, parameter + "[name='baseline']/description")));
		}
		assertContains("a person calls it, as mvn mutation-ratchet:update.",
			inOneLine(text(descriptor, "/plugin/mojos/mojo[goal='update']/description")));

		// of the plugin, of its two goals and of the three parameters of each
		List<String> descriptions = texts(descriptor, "//description", "string(.)");
		assertEquals(9, descriptions.size());
		for (String description : descriptions)
		{
			assertFalse(description.contains("{@"), () -> "a tag of Javadoc in: " + description);
			assertFalse(description.contains("<"), () -> "markup in: " + description);
		}
	}

	/** What one build of Maven ended with and wrote, its errors included */
	record Build(int exitCode, String output) {
	}

	/** Starts Maven in the project, in batch mode, and waits for its end */
	private Build maven(String mavenVersion, String... arguments)
	{
		return maven(null, mavenVersion, arguments);
	}

	/**
	 * Starts Maven with the job summary in the given file, or none where it is null. GitHub Actions
	 * sets GITHUB_STEP_SUMMARY for every step, the one that runs these tests included; Maven gets
	 * the environment without it, so that no test writes to the summary of that job
	 */
	private Build maven(Path summary, String mavenVersion, String... arguments)
	{
		Path home = Path.of(System.getProperty("functionalTestMavenDistributions"),
			"apache-maven-" + mavenVersion);
		// through sh: whether the unpacked script may be executed does not matter then
		List<String> command = new ArrayList<>(List.of("sh",
			home.resolve("bin").resolve("mvn").toString(), "--batch-mode", "--settings",
			settings.toString(), "-Dmaven.repo.local=" + ofMaven.resolve("repository")));
		command.addAll(List.of(arguments));
		try
		{
			Path log = Files.createTempFile(ofMaven, "maven-", ".log");
			ProcessBuilder builder = new ProcessBuilder(command).directory(project.toFile())
				.redirectErrorStream(true).redirectOutput(log.toFile());
			Map<String, String> environment = builder.environment();
			environment.keySet().removeIf(name -> name.startsWith("MAVEN_")
				|| name.equals("M2_HOME") || name.equals(SUMMARY));
			if (summary != null)
			{
				environment.put(SUMMARY, summary.toString());
			}
			// Maven on the JDK of the tests, without the files of the person who runs them
			environment.put("JAVA_HOME", System.getProperty("java.home"));
			environment.put("MAVEN_SKIP_RC", "true");
			// The plugin runs in Maven's JVM, not in this one: the build of this repository hands
			// over the agent of JaCoCo, so that the coverage of the tests includes it
			String agent = System.getProperty("functionalTestJacocoAgent");
			environment.put("MAVEN_OPTS", "-Duser.home=" + ofMaven.resolve("home")
				+ (agent == null || agent.isEmpty() ? "" : " " + agent));
			Process process = builder.start();
			if (!process.waitFor(5, TimeUnit.MINUTES))
			{
				process.destroyForcibly();
				throw new AssertionError(
					"Maven " + mavenVersion + " did not end within 5 minutes: " + read(log));
			}
			String output = read(log);
			System.out.println(output);
			return new Build(process.exitValue(), output);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new AssertionError(e);
		}
	}

	/** A POM of a project that builds nothing itself, so that Maven needs no other plugin */
	private static String pom(String rest)
	{
		return """
			<?xml version="1.0" encoding="UTF-8"?>
			<project xmlns="http://maven.apache.org/POM/4.0.0">
			  <modelVersion>4.0.0</modelVersion>
			  <groupId>example</groupId>
			  <artifactId>consumer</artifactId>
			  <version>1</version>
			  <packaging>pom</packaging>
			%s</project>
			""".formatted(rest);
	}

	/** The part of a POM that names the plugin, with what stands inside its element */
	private static String plugin(String inside)
	{
		return """
			  <build>
			    <plugins>
			      <plugin>
			        <groupId>%s</groupId>
			        <artifactId>%s</artifactId>
			        <version>%s</version>
			%s      </plugin>
			    </plugins>
			  </build>
			""".formatted(GROUP, ARTIFACT, VERSION, inside);
	}

	/**
	 * A file of the plugin in the repository of this build. A snapshot has the time of its
	 * publication in its name, so the last of the names is the newest
	 */
	private static Path published(String extension) throws IOException
	{
		Path directory = REPOSITORY.resolve(GROUP.replace('.', '/')).resolve(ARTIFACT)
			.resolve(VERSION);
		try (Stream<Path> files = Files.list(directory))
		{
			Path pom = files.filter(file -> file.getFileName().toString().endsWith(".pom"))
				.max(Comparator.comparing(file -> file.getFileName().toString())).orElseThrow();
			String name = pom.getFileName().toString();
			return directory
				.resolve(name.substring(0, name.length() - ".pom".length()) + extension);
		}
	}

	/** The descriptor of the plugin, from the jar the build of this repository publishes */
	private static Document descriptor() throws Exception
	{
		try (JarFile jar = new JarFile(published(".jar").toFile());
			InputStream in = jar.getInputStream(jar.getEntry("META-INF/maven/plugin.xml")))
		{
			return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(in);
		}
	}

	/** A text of the descriptor without its line breaks */
	private static String inOneLine(String text)
	{
		return text.replaceAll("\\s+", " ").trim();
	}

	private static String text(Document document, String path) throws Exception
	{
		return XPathFactory.newInstance().newXPath().evaluate(path, document);
	}

	/** For every node of the path, what the expression gives there */
	private static List<String> texts(Document document, String path, String expression)
		throws Exception
	{
		NodeList nodes = (NodeList)XPathFactory.newInstance().newXPath().evaluate(path, document,
			XPathConstants.NODESET);
		List<String> texts = new ArrayList<>();
		for (int i = 0; i < nodes.getLength(); i++)
		{
			texts.add(XPathFactory.newInstance().newXPath().evaluate(expression, nodes.item(i)));
		}
		return texts;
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
			Path target = project.resolve(at);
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
			return Files.createDirectories(project.resolve(directory));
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
			Path target = project.resolve(file);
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
