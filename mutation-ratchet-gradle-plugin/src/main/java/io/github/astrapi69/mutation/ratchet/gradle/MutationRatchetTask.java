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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

import io.github.astrapi69.mutation.ratchet.MutationRatchet;
import io.github.astrapi69.mutation.ratchet.Outcome;
import io.github.astrapi69.mutation.ratchet.Strictness;

/**
 * What the two tasks of the ratchet share: the places of PIT's report and of the baseline file, the
 * call of the core, and how its outcome ends the task.
 * <p>
 * What the core prints goes to the log of the build, and the task fails unless the outcome is
 * {@link Outcome#OK}. The lines of a check that found a difference are logged as errors, so that a
 * quiet build shows them too. The task reads both files when it runs and keeps nothing between
 * builds, so it runs on every call
 */
@DisableCachingByDefault(because = "Abstract super-class, not to be instantiated directly")
public abstract class MutationRatchetTask extends DefaultTask
{

	/** Said after the message of the core when there is no report where the task looks for it */
	static final String WHAT_PIT_HAS_TO_WRITE = "PIT writes mutations.xml only when its output "
		+ "formats hold XML, and to a fixed place only when its reports are not time-stamped. "
		+ "With the plugin info.solidsoft.pitest: "
		+ "pitest { outputFormats = ['XML', 'HTML']; timestampedReports = false }";

	/** The strictness, made here and not by Gradle, because it has a setter of its own */
	private final Property<Strictness> strictness;

	/**
	 * For the two tasks of the plugin, which Gradle makes
	 *
	 * @param objects
	 *            Gradle's factory, which makes the property for the strictness
	 */
	protected MutationRatchetTask(ObjectFactory objects)
	{
		strictness = objects.property(Strictness.class);
	}

	/**
	 * PIT's report, the file {@code mutations.xml}. Unless set, the place the extension names
	 *
	 * @return the place of the report
	 */
	@Internal
	public abstract RegularFileProperty getReport();

	/**
	 * The baseline file. Unless set, the place the extension names
	 *
	 * @return the place of the baseline file
	 */
	@Internal
	public abstract RegularFileProperty getBaseline();

	/**
	 * The call that rewrites the baseline file, as a person would type it. A failed check names it,
	 * and it stands in the comment at the head of a written file. Unless set, the wrapper with the
	 * update task of this project
	 *
	 * @return the call that rewrites the baseline file
	 */
	@Internal
	public abstract Property<String> getRewriteCall();

	/**
	 * How strictly a check treats the difference between the report and the baseline file:
	 * {@link Strictness#STRICT} (the default) fails on every difference; {@link Strictness#LENIENT}
	 * fails only on a mutant that is no longer detected. Unless set, the strictness the extension
	 * names
	 *
	 * @return the strictness of the check
	 */
	@Internal
	public Property<Strictness> getStrictness()
	{
		return strictness;
	}

	/**
	 * Sets the strictness by its name, as a build script writes it:
	 * {@code tasks.named('mutationRatchetCheck') { strictness = 'lenient' }}. Without this setter
	 * Gradle turns the String into the enum itself, which it deprecates since Gradle 8 and will
	 * refuse in Gradle 10. The case of the name does not matter; {@code null} removes a value set
	 * before, so the strictness of the extension applies again.
	 *
	 * @param name
	 *            {@code strict} or {@code lenient}
	 * @throws IllegalArgumentException
	 *             if the name is neither
	 */
	public void setStrictness(String name)
	{
		strictness.set(StrictnessName.of(name));
	}

	/** Calls the core on the report and the baseline file and ends as its outcome says */
	@TaskAction
	public void run()
	{
		Path report = getReport().get().getAsFile().toPath();
		Path baseline = getBaseline().get().getAsFile().toPath();
		String rewriteCall = getRewriteCall().get();
		Strictness strictness = getStrictness().get();
		List<String> printed = new ArrayList<>();
		List<String> failed = new ArrayList<>();
		// the job summary of GitHub Actions: read when the task runs, since every step of a job
		// has a file of its own and a stored configuration must not keep an earlier one
		Outcome outcome = call(
			new MutationRatchet(path -> rewriteCall, printed::add, failed::add, strictness)
				.withJobSummaryFrom(System.getenv()),
			report, baseline);
		if (outcome != Outcome.CANNOT_WORK)
		{
			// a job summary that could not be written, which changes nothing else
			failed.forEach(line -> getLogger().warn(line));
		}
		if (outcome == Outcome.DIFFERENT)
		{
			printed.forEach(line -> getLogger().error(line));
			throw new GradleException(
				"The detected mutants of the report are not the lines of the baseline file "
					+ baseline);
		}
		printed.forEach(line -> getLogger().lifecycle(line));
		if (outcome == Outcome.CANNOT_WORK)
		{
			List<String> lines = new ArrayList<>(failed);
			if (!Files.exists(report))
			{
				lines.add(WHAT_PIT_HAS_TO_WRITE);
			}
			throw new GradleException(String.join(System.lineSeparator(), lines));
		}
	}

	/** The one call of the core that the task is for */
	abstract Outcome call(MutationRatchet ratchet, Path report, Path baseline);
}
