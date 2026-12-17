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

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

import javax.xml.parsers.ParserConfigurationException;

import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;

/**
 * A ratchet for mutation testing with PIT: the detected mutants of a run against a file in the
 * repository, the baseline file.
 * <p>
 * The baseline file holds one line per detected mutant of the last accepted run:
 * {@code class | method | mutator | description}. The line number is left out, so that code moving
 * up or down does not look like a new mutant. A mutant that occurs twice is two lines. Lines that
 * start with {@code #} and empty lines are ignored.
 * <p>
 * {@link #check(Path, Path) check} demands that the detected mutants of PIT's report
 * {@code mutations.xml} are exactly the lines of the file. It demands equality, not only that
 * nothing is lost: otherwise new code would never be protected, and a removed line in a pull
 * request is what the reviewer sees. {@link #update(Path, Path) update} rewrites the file from the
 * report, which is the deliberate act of accepting a new state.
 * <p>
 * Both do what the script {@code mutation-ratchet.py} of this project does, and the tests of this
 * module hold the two against each other: the same outcome, the same lines printed, the same file
 * written, so that a file written by one is read by the other, and the same job summary (see
 * {@link #withJobSummary(Path)}). The core's own are the reason it gives after a path when it
 * cannot read or write, the encodings of a report that the JDK's parser reads beyond those the
 * script reads, and that it refuses a report with a document type declaration, which a report of
 * PIT does not have.
 * <p>
 * An instance keeps no state of a call and can be used for any number of calls
 */
public final class MutationRatchet
{

	/** What the call that rewrites the file is asked for when it stands in the file itself */
	private static final String THIS_FILE = "<this file>";

	/** The comment lines at the head of a written file; the call that rewrites it follows */
	private static final List<String> HEADER = List.of(
		"# The detected mutants of the last accepted PIT run, one per line:",
		"# class | method | mutator | description",
		"# mutation-ratchet (https://github.com/astrapi69/mutation-ratchet) fails when the detected"
			+ " mutants of a run",
		"# are not these lines. Do not edit by hand. Rewrite with:");

	/**
	 * The number javac gives a lambda's method: {@code lambda$<method>$<n>}, and
	 * {@code lambda$<method>$<hash>$<n>} for a serializable lambda. javac counts it per class (JDK
	 * 23 and older) or per enclosing method name (JDK 24 and newer), so a lambda inserted before
	 * others renames the later ones (#77). The same expression as in the script
	 */
	private static final Pattern LAMBDA_NUMBER = Pattern
		.compile("(lambda\\$[^ |]*?)\\$[0-9]+(?![0-9A-Za-z_$])");

	/** Said after the counts when new lines differ from lines of the file only in that number */
	private static final String LAMBDA_HINT = " new and detected differ from a line of the file "
		+ "only in a lambda's number; javac renumbers lambdas when one is inserted or removed "
		+ "before others, or when javac moves from 23 to 24; see which lambdas were renamed before "
		+ "you rewrite the file";

	/**
	 * The rows of the table in the job summary; GitHub takes at most 1 MiB of summary per step, and
	 * the log holds every row (#75)
	 */
	private static final int SUMMARY_ROWS = 200;

	/** The variable through which GitHub Actions names the file of a step's job summary */
	private static final String JOB_SUMMARY = "GITHUB_STEP_SUMMARY";

	/** The change of a mutant that fails a lenient check too */
	private static final String NO_LONGER_DETECTED = "no longer detected";

	private final UnaryOperator<String> rewriteCall;

	private final Consumer<String> out;

	private final Consumer<String> err;

	/** Whether only a regression fails the check, or every difference */
	private final Strictness strictness;

	/** The file the job summary is appended to, null for none */
	private final Path jobSummary;

	/**
	 * A ratchet that prints to the given places and names the given call for a rewrite, with the
	 * default strictness {@link Strictness#STRICT}
	 *
	 * @param rewriteCall
	 *            gives, for the path of a baseline file, the call that rewrites that file, as
	 *            whoever uses this build tool would type it. A failed check prints it, and so does
	 *            the message about a file that cannot be read. It is also asked with
	 *            {@code <this file>} in place of a path, for the comment at the head of the file
	 *            that update writes
	 * @param out
	 *            takes what the script prints to its standard output, one line per call, without
	 *            the line end
	 * @param err
	 *            takes what the script prints to its standard error, in the same way
	 * @throws NullPointerException
	 *             if one of the three is null
	 */
	public MutationRatchet(UnaryOperator<String> rewriteCall, Consumer<String> out,
		Consumer<String> err)
	{
		this(rewriteCall, out, err, Strictness.STRICT);
	}

	/**
	 * A ratchet that prints to the given places and names the given call for a rewrite, with the
	 * given strictness
	 *
	 * @param rewriteCall
	 *            gives, for the path of a baseline file, the call that rewrites that file, as
	 *            whoever uses this build tool would type it. A failed check prints it, and so does
	 *            the message about a file that cannot be read. It is also asked with
	 *            {@code <this file>} in place of a path, for the comment at the head of the file
	 *            that update writes
	 * @param out
	 *            takes what the script prints to its standard output, one line per call, without
	 *            the line end
	 * @param err
	 *            takes what the script prints to its standard error, in the same way
	 * @param strictness
	 *            whether only a regression fails the check ({@link Strictness#LENIENT}) or every
	 *            difference does ({@link Strictness#STRICT})
	 * @throws NullPointerException
	 *             if one of the four is null
	 */
	public MutationRatchet(UnaryOperator<String> rewriteCall, Consumer<String> out,
		Consumer<String> err, Strictness strictness)
	{
		this(rewriteCall, out, err, strictness, null);
	}

	private MutationRatchet(UnaryOperator<String> rewriteCall, Consumer<String> out,
		Consumer<String> err, Strictness strictness, Path jobSummary)
	{
		this.rewriteCall = Objects.requireNonNull(rewriteCall, "rewriteCall");
		this.out = Objects.requireNonNull(out, "out");
		this.err = Objects.requireNonNull(err, "err");
		this.strictness = Objects.requireNonNull(strictness, "strictness");
		this.jobSummary = jobSummary;
	}

	/**
	 * A ratchet like this one that also appends a short Markdown section to the given file, the job
	 * summary of GitHub Actions: check its counts and a table of the changed mutants, at most 200
	 * rows, update the number of lines it wrote. The section is the one the script writes when
	 * {@code GITHUB_STEP_SUMMARY} names a file, and a build tool that runs in GitHub Actions passes
	 * that file here. A summary that cannot be written is said on the error output and changes
	 * neither the outcome nor the lines printed. This ratchet stays as it is
	 *
	 * @param jobSummary
	 *            the file to append to, which need not exist yet; its directory has to
	 * @return a new ratchet that writes the job summary
	 * @throws NullPointerException
	 *             if the file is null
	 */
	public MutationRatchet withJobSummary(Path jobSummary)
	{
		return new MutationRatchet(rewriteCall, out, err, strictness,
			Objects.requireNonNull(jobSummary, "jobSummary"));
	}

	/**
	 * A ratchet like this one that writes the job summary to the file that
	 * {@code GITHUB_STEP_SUMMARY} names in the given environment, as GitHub Actions sets it for
	 * every step; this ratchet itself where the variable is missing or empty, as outside GitHub
	 * Actions. The rule is the script's, and the plugins pass {@link System#getenv()} when their
	 * task or goal runs
	 *
	 * @param environment
	 *            the environment variables
	 * @return a ratchet that writes the job summary where the variable names a file
	 * @throws NullPointerException
	 *             if the environment is null
	 * @see #withJobSummary(Path)
	 */
	public MutationRatchet withJobSummaryFrom(Map<String, String> environment)
	{
		String file = Objects.requireNonNull(environment, "environment").get(JOB_SUMMARY);
		return file == null || file.isEmpty() ? this : withJobSummary(Path.of(file));
	}

	/**
	 * Compares the detected mutants of the report with the lines of the baseline file and prints
	 * every difference: a mutant that is no longer detected, one that is gone from the report, and
	 * a new detected one that the file does not hold yet. Never writes
	 *
	 * @param report
	 *            PIT's report, the file {@code mutations.xml}
	 * @param baseline
	 *            the baseline file
	 * @return {@link Outcome#OK} if the detected mutants are exactly the lines of the file,
	 *         {@link Outcome#DIFFERENT} if they are not, {@link Outcome#CANNOT_WORK} if the report
	 *         or the file cannot be read or the report holds no mutants
	 * @throws NullPointerException
	 *             if the report or the baseline is null
	 */
	public Outcome check(Path report, Path baseline)
	{
		Objects.requireNonNull(report, "report");
		Objects.requireNonNull(baseline, "baseline");
		try
		{
			PitReport mutants = read(report);
			return compare(mutants, linesOf(baseline), baseline);
		}
		catch (CannotWork reason)
		{
			return cannotWork(reason);
		}
	}

	/**
	 * Rewrites the baseline file from the report: comment lines that say what the file is, then one
	 * line per detected mutant, sorted by code point. The file is written in UTF-8 with a line feed
	 * after every line, on every platform. A report without mutants leaves the file as it is
	 *
	 * @param report
	 *            PIT's report, the file {@code mutations.xml}
	 * @param baseline
	 *            the baseline file, which need not exist yet; its directory has to
	 * @return {@link Outcome#OK} if the file is written, {@link Outcome#CANNOT_WORK} if the report
	 *         cannot be read or holds no mutants, or the file cannot be written
	 * @throws NullPointerException
	 *             if the report or the baseline is null
	 */
	public Outcome update(Path report, Path baseline)
	{
		Objects.requireNonNull(report, "report");
		Objects.requireNonNull(baseline, "baseline");
		try
		{
			PitReport mutants = read(report);
			write(mutants, baseline);
			out.accept(
				nameOf(baseline) + ": written with " + mutants.found() + " detected mutants");
			summarise("### Mutation ratchet: update\n\n" + counted(mutants) + ". "
				+ span(nameOf(baseline)) + " written with " + mutants.found()
				+ " detected mutants.\n\n");
			return Outcome.OK;
		}
		catch (CannotWork reason)
		{
			return cannotWork(reason);
		}
	}

	private PitReport read(Path path) throws CannotWork
	{
		PitReport report;
		try
		{
			report = PitReport.read(path);
		}
		catch (IOException | SAXException | ParserConfigurationException e)
		{
			throw new CannotWork("cannot read the report " + path + ": " + reasonOf(e));
		}
		if (report.total() == 0)
		{
			throw new CannotWork("the report " + path + " holds no mutants: nothing to compare");
		}
		out.accept("report: " + counted(report));
		return report;
	}

	/** The words that count the mutants of a report: how many of how many are detected */
	private static String counted(PitReport report)
	{
		// half to the even number, as round() of the script
		long percent = (long)Math.rint(100.0 * report.found() / report.total());
		return report.found() + " of " + report.total() + " mutants detected (" + percent + "%)";
	}

	/** The lines of the file that name a mutant, each with the number of times it stands there */
	private Map<String, Integer> linesOf(Path path) throws CannotWork
	{
		Map<String, Integer> lines = new HashMap<>();
		try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8))
		{
			for (String raw = reader.readLine(); raw != null; raw = reader.readLine())
			{
				String line = PythonText.strip(raw);
				if (!line.isEmpty() && !line.startsWith("#"))
				{
					lines.merge(line, 1, Integer::sum);
				}
			}
		}
		catch (CharacterCodingException e)
		{
			throw cannotRead(path, "not UTF-8");
		}
		catch (IOException e)
		{
			throw cannotRead(path, reasonOf(e));
		}
		return lines;
	}

	private CannotWork cannotRead(Path path, String reason)
	{
		return new CannotWork("cannot read the baseline file " + path + ": " + reason,
			"make it with: " + rewriteCall.apply(path.toString()));
	}

	private Outcome compare(PitReport report, Map<String, Integer> baseline, Path path)
	{
		String name = nameOf(path);
		int inTheFile = 0;
		for (int times : baseline.values())
		{
			inTheFile += times;
		}
		out.accept(name + ": " + inTheFile + " detected mutants");
		SortedSet<String> lines = new TreeSet<>(PythonText.BY_CODE_POINT);
		lines.addAll(baseline.keySet());
		lines.addAll(report.detected().keySet());
		List<String> lost = new ArrayList<>();
		List<String> gone = new ArrayList<>();
		List<String> added = new ArrayList<>();
		for (String line : lines)
		{
			int detected = report.detected(line);
			int missing = Math.max(baseline.getOrDefault(line, 0) - detected, 0);
			int stillInTheReport = Math.min(missing, report.every(line) - detected);
			lost.addAll(Collections.nCopies(stillInTheReport, line));
			gone.addAll(Collections.nCopies(missing - stillInTheReport, line));
			added.addAll(
				Collections.nCopies(Math.max(detected - baseline.getOrDefault(line, 0), 0), line));
		}
		print(NO_LONGER_DETECTED, lost);
		print("gone from the report", gone);
		print("new and detected, not in the file", added);
		String heading = "### Mutation ratchet: check, "
			+ strictness.name().toLowerCase(Locale.ROOT) + "\n\n" + counted(report) + ". ";
		if (lost.isEmpty() && gone.isEmpty() && added.isEmpty())
		{
			out.accept("ratchet: the detected mutants of the report are the lines of " + name);
			summarise(
				heading + "No difference: the detected mutants of the report are the lines of "
					+ span(name) + ".\n\n");
			return Outcome.OK;
		}
		String counts = lost.size() + " no longer detected, " + gone.size()
			+ " gone from the report, " + added.size() + " new and detected";
		if (strictness == Strictness.LENIENT)
		{
			out.accept("ratchet: lenient: " + counts + "; only no longer detected fails the check");
		}
		else
		{
			out.accept("ratchet: " + counts);
		}
		List<String> missed = new ArrayList<>(lost);
		missed.addAll(gone);
		int renumbered = renumbered(missed, added);
		if (renumbered > 0)
		{
			out.accept("ratchet: " + renumbered + LAMBDA_HINT);
		}
		String rewrite = rewriteCall.apply(path.toString());
		out.accept(
			"ratchet: if this is the intended state, rewrite the file and commit it: " + rewrite);
		if (jobSummary != null)
		{
			StringBuilder text = new StringBuilder(heading).append(counts);
			if (strictness == Strictness.LENIENT)
			{
				text.append("; only no longer detected fails the check");
			}
			text.append(".\n\n");
			if (renumbered > 0)
			{
				text.append(renumbered).append(LAMBDA_HINT).append(".\n\n");
			}
			text.append("| Change | Class | Method | Mutator | Description |\n")
				.append("| --- | --- | --- | --- | --- |\n");
			List<String[]> rows = new ArrayList<>();
			lost.forEach(line -> rows.add(new String[] { NO_LONGER_DETECTED, line }));
			gone.forEach(line -> rows.add(new String[] { "gone from the report", line }));
			added.forEach(line -> rows.add(new String[] { "new and detected", line }));
			for (String[] row : rows.subList(0, Math.min(rows.size(), SUMMARY_ROWS)))
			{
				text.append("| ").append(row[0]);
				if (strictness == Strictness.LENIENT && !NO_LONGER_DETECTED.equals(row[0]))
				{
					text.append(" (information)");
				}
				for (String field : fieldsOf(row[1]))
				{
					text.append(" | ").append(cell(field));
				}
				text.append(" |\n");
			}
			if (rows.size() > SUMMARY_ROWS)
			{
				text.append("\nand ").append(rows.size() - SUMMARY_ROWS)
					.append(" more, see the step log.\n");
			}
			text.append("\nIf this is the intended state, rewrite the file and commit it: ")
				.append(span(rewrite)).append(".\n\n");
			summarise(text.toString());
		}
		if (strictness == Strictness.LENIENT && lost.isEmpty())
		{
			return Outcome.OK;
		}
		return Outcome.DIFFERENT;
	}

	/**
	 * The four fields of a mutant line, class, method, mutator and description, as the script
	 * splits it: at the first three pipes, so that a pipe in the description stays in it, each
	 * field without white space at its ends, and empty fields where the line has fewer
	 */
	static List<String> fieldsOf(String line)
	{
		List<String> fields = new ArrayList<>();
		for (String field : line.split("\\|", 4))
		{
			fields.add(PythonText.strip(field));
		}
		while (fields.size() < 4)
		{
			fields.add("");
		}
		return fields;
	}

	/**
	 * The text as a Markdown code span, which GitHub renders as it is: no mention, emoji, link or
	 * math. The fence is one backtick longer than the longest run of backticks in the text, with a
	 * space inside it where the text starts or ends with a backtick. No text is no span
	 */
	static String span(String text)
	{
		if (text.isEmpty())
		{
			return "";
		}
		int longest = 0;
		int run = 0;
		for (int at = 0; at < text.length(); at++)
		{
			run = text.charAt(at) == '`' ? run + 1 : 0;
			longest = Math.max(longest, run);
		}
		String fence = "`".repeat(longest + 1);
		String pad = text.startsWith("`") || text.endsWith("`") ? " " : "";
		return fence + pad + text + pad + fence;
	}

	/** The text as a cell of a table: a code span with every pipe escaped, as GFM tables need it */
	static String cell(String text)
	{
		return span(text.replace("|", "\\|"));
	}

	/** Appends the text to the job summary, if there is one */
	private void summarise(String text)
	{
		if (jobSummary == null)
		{
			return;
		}
		try
		{
			Files.write(jobSummary, text.getBytes(StandardCharsets.UTF_8),
				StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		}
		catch (IOException e)
		{
			err.accept("cannot write the job summary " + jobSummary + ": " + reasonOf(e));
		}
	}

	/**
	 * How many new lines differ from a line of the file only in the number of a lambda. The lines
	 * are compared with every lambda's number taken out; per such line, the smaller of the two
	 * counts are pairs. Two lines that are the same with their numbers cannot be on both sides, so
	 * only lines with a lambda pair up
	 *
	 * @param missed
	 *            the lines of the file the check misses, gone or no longer detected
	 * @param added
	 *            the new and detected lines
	 * @return the number of pairs
	 */
	static int renumbered(List<String> missed, List<String> added)
	{
		Map<String, Integer> ofTheFile = withoutLambdaNumbers(missed);
		int pairs = 0;
		for (Map.Entry<String, Integer> line : withoutLambdaNumbers(added).entrySet())
		{
			pairs += Math.min(line.getValue(), ofTheFile.getOrDefault(line.getKey(), 0));
		}
		return pairs;
	}

	private static Map<String, Integer> withoutLambdaNumbers(List<String> lines)
	{
		Map<String, Integer> counted = new HashMap<>();
		for (String line : lines)
		{
			counted.merge(LAMBDA_NUMBER.matcher(line).replaceAll("$1\\$<n>"), 1, Integer::sum);
		}
		return counted;
	}

	private void print(String label, List<String> lines)
	{
		for (String line : lines)
		{
			out.accept(label + ": " + line);
		}
	}

	private void write(PitReport report, Path path) throws CannotWork
	{
		StringBuilder text = new StringBuilder();
		for (String line : HEADER)
		{
			text.append(line).append('\n');
		}
		text.append("# ").append(rewriteCall.apply(THIS_FILE)).append('\n');
		Map<String, List<Map.Entry<String, Integer>>> byClass = new TreeMap<>(
			PythonText.BY_CODE_POINT);
		for (Map.Entry<String, Integer> mutant : report.detected().entrySet())
		{
			byClass.computeIfAbsent(classNameOf(mutant.getKey()), ignored -> new ArrayList<>())
				.add(mutant);
		}
		for (Map.Entry<String, List<Map.Entry<String, Integer>>> classEntry : byClass.entrySet())
		{
			text.append("# ").append(classEntry.getKey()).append('\n');
			for (Map.Entry<String, Integer> mutant : classEntry.getValue())
			{
				for (int times = mutant.getValue(); times > 0; times--)
				{
					text.append(mutant.getKey()).append('\n');
				}
			}
		}
		try
		{
			Files.write(path, text.toString().getBytes(StandardCharsets.UTF_8));
		}
		catch (IOException e)
		{
			throw new CannotWork("cannot write the baseline file " + path + ": " + reasonOf(e));
		}
	}

	/** The class part of a mutant line, everything before the first {@code | } */
	private static String classNameOf(String line)
	{
		int separator = line.indexOf(" | ");
		return separator < 0 ? line : line.substring(0, separator);
	}

	private Outcome cannotWork(CannotWork reason)
	{
		reason.lines.forEach(err);
		return Outcome.CANNOT_WORK;
	}

	/** The name of the file without its directories, which is what the messages call it */
	private static String nameOf(Path path)
	{
		Path name = path.getFileName();
		return name == null ? path.toString() : name.toString();
	}

	/**
	 * Why the report or the file could not be read or written. For a missing file and a refused
	 * access the JDK's message is only the path, which the line already holds
	 */
	private static String reasonOf(Exception e)
	{
		if (e instanceof NoSuchFileException)
		{
			return "no such file or directory";
		}
		if (e instanceof AccessDeniedException)
		{
			return "access denied";
		}
		if (e instanceof SAXParseException)
		{
			SAXParseException at = (SAXParseException)e;
			return "line " + at.getLineNumber() + ", column " + at.getColumnNumber() + ": "
				+ at.getMessage();
		}
		return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
	}

	/** Ends a call that cannot do its work, with the lines to print about it */
	private static final class CannotWork extends Exception
	{

		private static final long serialVersionUID = 1L;

		private final transient List<String> lines;

		CannotWork(String... lines)
		{
			super(lines[0]);
			this.lines = List.of(lines);
		}
	}
}
