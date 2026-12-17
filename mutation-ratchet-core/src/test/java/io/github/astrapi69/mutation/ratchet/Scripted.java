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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Shared by the tests of the core: the fixtures of the script's tests, which are the contract the
 * script and the core share, and a run of the core the way the script is run, with the call the
 * script names for a rewrite
 */
final class Scripted
{

	/** The call the script names in its messages and in the header of the file it writes */
	static final String REWRITE = "mutation-ratchet.py update <mutations.xml> ";

	private Scripted()
	{
	}

	/** What a run left behind: its outcome and what it printed, as one text per stream */
	record Done(Outcome outcome, String stdout, String stderr) {
		int exitCode()
		{
			return outcome.exitCode();
		}
	}

	/** A fixture of the script's tests; the tests run in the module's directory */
	static Path fixture(String name)
	{
		return Path.of("..", "tests", "fixtures", name);
	}

	static Done check(Path report, Path baseline)
	{
		return check(report, baseline, Strictness.STRICT);
	}

	static Done check(Path report, Path baseline, Strictness strictness)
	{
		List<String> out = new ArrayList<>();
		List<String> err = new ArrayList<>();
		Outcome outcome = new MutationRatchet(path -> REWRITE + path, out::add, err::add,
			strictness).check(report, baseline);
		return new Done(outcome, text(out), text(err));
	}

	/** check that also writes the job summary to the given file, as the script does (#75) */
	static Done check(Path report, Path baseline, Strictness strictness, Path summary)
	{
		List<String> out = new ArrayList<>();
		List<String> err = new ArrayList<>();
		Outcome outcome = new MutationRatchet(path -> REWRITE + path, out::add, err::add,
			strictness).withJobSummary(summary).check(report, baseline);
		return new Done(outcome, text(out), text(err));
	}

	static Done update(Path report, Path baseline)
	{
		List<String> out = new ArrayList<>();
		List<String> err = new ArrayList<>();
		Outcome outcome = new MutationRatchet(path -> REWRITE + path, out::add, err::add)
			.update(report, baseline);
		return new Done(outcome, text(out), text(err));
	}

	/** update that also writes the job summary to the given file, as the script does (#75) */
	static Done update(Path report, Path baseline, Path summary)
	{
		List<String> out = new ArrayList<>();
		List<String> err = new ArrayList<>();
		Outcome outcome = new MutationRatchet(path -> REWRITE + path, out::add, err::add)
			.withJobSummary(summary).update(report, baseline);
		return new Done(outcome, text(out), text(err));
	}

	static String read(Path path)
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

	static Path write(Path path, String text)
	{
		try
		{
			return Files.writeString(path, text, StandardCharsets.UTF_8);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/** The lines of a baseline file that name a mutant */
	static List<String> mutantLines(Path path)
	{
		return read(path).lines().filter(line -> !line.isEmpty() && !line.startsWith("#"))
			.collect(Collectors.toList());
	}

	private static String text(List<String> lines)
	{
		return lines.stream().map(line -> line + "\n").collect(Collectors.joining());
	}
}
