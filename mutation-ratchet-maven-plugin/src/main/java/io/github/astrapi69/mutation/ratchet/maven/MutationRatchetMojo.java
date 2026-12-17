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

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.Parameter;

import io.github.astrapi69.mutation.ratchet.MutationRatchet;
import io.github.astrapi69.mutation.ratchet.Outcome;
import io.github.astrapi69.mutation.ratchet.Strictness;

/**
 * What the two goals of the ratchet share: the places of PIT's report and of the baseline file, the
 * call of the core, and how its outcome ends the goal.
 * <p>
 * What the core prints goes to the log of the build, and the goal fails unless the outcome is
 * {@link Outcome#OK}. The lines of a check that found a difference are logged as errors, so that a
 * quiet build shows them too. A difference is what Maven calls a failure of the build, a
 * {@link MojoFailureException}: the goal worked and the project does not pass. A report or a file
 * that cannot be read or written is a {@link MojoExecutionException}: the goal could not work.
 * <p>
 * A goal reads both files when it runs, in the project it runs for: in a build of several modules,
 * the places are those of each module that names the plugin
 */
public abstract class MutationRatchetMojo extends AbstractMojo
{

	/**
	 * The call that rewrites the baseline file, as a person types it in the directory of the POM
	 * that names the plugin. A failed check names it, and it stands in the comment at the head of a
	 * written file
	 */
	static final String REWRITE_CALL = "mvn mutation-ratchet:update";

	/** Said after the message of the core when there is no report where the goal looks for it */
	static final String WHAT_PIT_HAS_TO_WRITE = "PIT writes mutations.xml only when its output "
		+ "formats hold XML, and to a fixed place only when its reports are not time-stamped. "
		+ "With the plugin org.pitest:pitest-maven: "
		+ "<outputFormats><param>XML</param><param>HTML</param></outputFormats>, "
		+ "and timestampedReports left at false";

	/**
	 * PIT's report, the file <code>mutations.xml</code>. Unless set, the place the plugin
	 * <code>org.pitest:pitest-maven</code> writes it to when its own directory is not set.
	 */
	@Parameter(property = "mutationRatchet.report", defaultValue = "${project.build.directory}/pit-reports/mutations.xml", required = true)
	private File report;

	/**
	 * The baseline file: the detected mutants of the last accepted run, one in a line, kept in the
	 * repository. Unless set, <code>mutation-baseline.txt</code> beside the POM.
	 */
	@Parameter(property = "mutationRatchet.baseline", defaultValue = "${project.basedir}/mutation-baseline.txt", required = true)
	private File baseline;

	/**
	 * How strictly a check treats the difference between the report and the baseline file:
	 * <code>strict</code> (the default) fails on every difference; <code>lenient</code> fails only
	 * on a mutant that is no longer detected, and reports deletions and newly detected mutants as
	 * information.
	 */
	@Parameter(property = "mutationRatchet.strictness", defaultValue = "strict")
	private String strictness;

	/** For the two goals of the plugin, which Maven makes */
	protected MutationRatchetMojo()
	{
	}

	/** Calls the core on the report and the baseline file and ends as its outcome says */
	@Override
	public void execute() throws MojoExecutionException, MojoFailureException
	{
		Path reportPath = report.toPath();
		Path baselinePath = baseline.toPath();
		List<String> printed = new ArrayList<>();
		List<String> failed = new ArrayList<>();
		Strictness strictnessLevel = Strictness
			.valueOf(strictness.toUpperCase(java.util.Locale.ROOT));
		Outcome outcome = call(
			new MutationRatchet(path -> REWRITE_CALL, printed::add, failed::add, strictnessLevel)
				.withJobSummaryFrom(System.getenv()),
			reportPath, baselinePath);
		if (outcome != Outcome.CANNOT_WORK)
		{
			// a job summary of GitHub Actions that could not be written, which changes nothing else
			failed.forEach(line -> getLog().warn(line));
		}
		if (outcome == Outcome.DIFFERENT)
		{
			printed.forEach(line -> getLog().error(line));
			throw new MojoFailureException(
				"The detected mutants of the report are not the lines of the baseline file "
					+ baselinePath);
		}
		printed.forEach(line -> getLog().info(line));
		if (outcome == Outcome.CANNOT_WORK)
		{
			List<String> lines = new ArrayList<>(failed);
			if (!Files.exists(reportPath))
			{
				lines.add(WHAT_PIT_HAS_TO_WRITE);
			}
			throw new MojoExecutionException(String.join(System.lineSeparator(), lines));
		}
	}

	/** The one call of the core that the goal is for */
	abstract Outcome call(MutationRatchet ratchet, Path report, Path baseline);
}
