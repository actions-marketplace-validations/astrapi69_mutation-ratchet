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

import java.nio.file.Path;

import javax.inject.Inject;

import org.gradle.api.model.ObjectFactory;
import org.gradle.api.tasks.UntrackedTask;

import io.github.astrapi69.mutation.ratchet.MutationRatchet;
import io.github.astrapi69.mutation.ratchet.Outcome;

/**
 * Rewrites the baseline file from PIT's report. That is the deliberate act of accepting the
 * detected mutants of a run as the new state; the rewritten file is committed
 */
@UntrackedTask(because = "The file is rewritten on every call, whatever a person did to it since")
public abstract class MutationRatchetUpdate extends MutationRatchetTask
{

	/**
	 * Made by Gradle when the task is registered
	 *
	 * @param objects
	 *            Gradle's factory, which makes the property for the strictness
	 */
	@Inject
	public MutationRatchetUpdate(ObjectFactory objects)
	{
		super(objects);
	}

	@Override
	Outcome call(MutationRatchet ratchet, Path report, Path baseline)
	{
		return ratchet.update(report, baseline);
	}
}
