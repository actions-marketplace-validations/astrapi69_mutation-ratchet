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

/**
 * How a call of the ratchet ended. The exit codes are those of the script
 * {@code mutation-ratchet.py}, so that a build can hand them on unchanged
 */
public enum Outcome
{

	/**
	 * The call did its work: for a check, the detected mutants of the report are the lines of the
	 * baseline file, or, with {@link Strictness#LENIENT}, differ from them only in mutants gone
	 * from the report or new and detected; for an update, the file is written
	 */
	OK(0),

	/**
	 * A check found a difference that fails it: with {@link Strictness#STRICT} any difference
	 * between the detected mutants of the report and the lines of the file, with
	 * {@link Strictness#LENIENT} a mutant that is no longer detected
	 */
	DIFFERENT(1),

	/**
	 * The call could not do its work: the report or the file cannot be read, the report holds no
	 * mutants, or the file cannot be written
	 */
	CANNOT_WORK(2);

	private final int exitCode;

	Outcome(int exitCode)
	{
		this.exitCode = exitCode;
	}

	/**
	 * The exit code of the script for this outcome
	 *
	 * @return 0 for {@link #OK}, 1 for {@link #DIFFERENT}, 2 for {@link #CANNOT_WORK}
	 */
	public int exitCode()
	{
		return exitCode;
	}
}
