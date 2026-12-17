"""A ratchet for mutation testing: the detected mutants of a run against a file in the repository.

Usage: mutation-ratchet.py check <mutations.xml> <baseline file>
       mutation-ratchet.py update <mutations.xml> <baseline file>

The baseline file holds one line per detected mutant of the last accepted run:
class | method | mutator | description. The line number is left out, so that code moving up
or down does not look like a new mutant. A mutant that occurs twice is two lines. Lines that
start with # and empty lines are ignored.

check fails with 1 when the detected mutants of the report are not exactly the lines of the
file, and says for every difference what it is: a mutant that is no longer detected, one that
is gone from the report, or a new detected one the file does not hold yet. It demands
equality, not only "nothing lost": otherwise new code would never be protected, and a removed
line in a pull request is what the reviewer sees. check never writes. When new detected lines
differ from lines of the file only in the number javac gives a lambda, check says how many.

update rewrites the file from the report. That is the deliberate act of accepting a new state.
It writes UTF-8 with a line feed after every line, on every platform.

Both fail with 2 when they cannot do their work: a wrong call, a report or a file that cannot
be read, a report without mutants.

When GITHUB_STEP_SUMMARY names a file, as GitHub Actions does for every step, both append a
short Markdown section to it, the job summary: check its counts and a table of the changed
mutants (at most 200 rows, the log holds the rest), update the number of lines it wrote. A
summary that cannot be written is said on standard error and changes neither the exit code nor
the log. Without the variable nothing is written.
"""
import os
import re
import sys
import xml.etree.ElementTree as ET
from collections import Counter

USAGE = ("usage: mutation-ratchet.py check|update <mutations.xml> <baseline file>\n"
         "       [strict|lenient]  strictness of check (default strict): lenient fails only on\n"
         "       a mutant that is no longer detected; deletions and newly detected mutants\n"
         "       are reported as information, not as a failure")
REWRITE = "mutation-ratchet.py update <mutations.xml> %s"
HEADER = (
    "# The detected mutants of the last accepted PIT run, one per line:\n"
    "# class | method | mutator | description\n"
    "# mutation-ratchet (https://github.com/astrapi69/mutation-ratchet) fails when the detected mutants of a run\n"
    "# are not these lines. Do not edit by hand. Rewrite with:\n"
    "# mutation-ratchet.py update <mutations.xml> <this file>\n"
)
# The number javac gives a lambda's method: lambda$<method>$<n>, and lambda$<method>$<hash>$<n>
# for a serializable lambda. javac counts it per class (JDK 23 and older) or per enclosing method
# name (JDK 24 and newer), so a lambda inserted before others renames the later ones (#77).
LAMBDA_NUMBER = re.compile(r"(lambda\$[^ |]*?)\$[0-9]+(?![0-9A-Za-z_$])")
LAMBDA_HINT = ("ratchet: %d new and detected differ from a line of the file only in a lambda's number; "
               "javac renumbers lambdas when one is inserted or removed before others, or when javac "
               "moves from 23 to 24; see which lambdas were renamed before you rewrite the file")
# The rows of the table in the job summary; GitHub takes at most 1 MiB of summary per step (#75)
SUMMARY_ROWS = 200


def stop(message):
    print(message, file=sys.stderr)
    sys.exit(2)


def span(text):
    """The text as a Markdown code span, which GitHub renders as it is: no mention, emoji, link or
    math. The fence is one backtick longer than the longest run of backticks in the text, with a
    space inside it where the text starts or ends with a backtick. No text is no span."""
    if not text:
        return ""
    fence = "`" * (max((len(run) for run in re.findall("`+", text)), default=0) + 1)
    pad = " " if text[0] == "`" or text[-1] == "`" else ""
    return fence + pad + text + pad + fence


def cell(text):
    """The text as a cell of a table: a code span with every pipe escaped, as GFM tables need it."""
    return span(text.replace("|", "\\|"))


def fields(line):
    """The four fields of a mutant line, class, method, mutator and description; a pipe in the
    description stays in it, and a line with fewer fields gets empty ones."""
    parts = [part.strip() for part in line.split("|", 3)]
    return parts + [""] * (4 - len(parts))


def summarise(text):
    """Appends the text to the job summary of the step, when GitHub Actions names its file."""
    path = os.environ.get("GITHUB_STEP_SUMMARY")
    if not path:
        return
    try:
        with open(path, "a", encoding="utf-8", newline="\n") as handle:
            handle.write(text)
    except OSError as error:
        print("cannot write the job summary %s: %s" % (path, error), file=sys.stderr)


def check_summary(strictness, counted, counts, pairs, rows, path):
    """The job summary of a check with a difference: rows are (change, line) in the order of the log."""
    lenient = strictness == "lenient"
    text = "### Mutation ratchet: check, %s\n\n%s. %s%s.\n\n" % (
        strictness, counted, counts, "; only no longer detected fails the check" if lenient else "")
    if pairs:
        text += (LAMBDA_HINT % pairs)[len("ratchet: "):] + ".\n\n"
    text += "| Change | Class | Method | Mutator | Description |\n| --- | --- | --- | --- | --- |\n"
    for change, line in rows[:SUMMARY_ROWS]:
        if lenient and change != "no longer detected":
            change += " (information)"
        text += "| %s | %s |\n" % (change, " | ".join(cell(field) for field in fields(line)))
    if len(rows) > SUMMARY_ROWS:
        text += "\nand %d more, see the step log.\n" % (len(rows) - SUMMARY_ROWS)
    text += "\nIf this is the intended state, rewrite the file and commit it: %s.\n\n" % span(REWRITE % path)
    return text


def mutant_line(mutation):
    """The line of a mutant: class | method | mutator without its package | description.

    Without white space at its ends, as load_baseline reads a line: an empty first or last field
    would otherwise leave the space of the separator there, and the written line would not be the
    line that is read.
    """
    def text(tag):
        return " ".join((mutation.findtext(tag) or "").split())
    return " | ".join((text("mutatedClass"), text("mutatedMethod"),
                       text("mutator").rsplit(".", 1)[-1], text("description"))).strip()


def load_report(path):
    """Returns two counters of mutant lines, every mutant of the report and the detected ones, and
    the words that count them: "<found> of <total> mutants detected (<percent>%)"."""
    try:
        mutations = ET.parse(path).getroot().findall("mutation")
    except (OSError, ET.ParseError, LookupError, ValueError) as error:
        stop("cannot read the report %s: %s" % (path, error))
    every, detected = Counter(), Counter()
    for mutation in mutations:
        line = mutant_line(mutation)
        every[line] += 1
        if mutation.get("detected") == "true":
            detected[line] += 1
    if not every:
        stop("the report %s holds no mutants: nothing to compare" % path)
    total, found = sum(every.values()), sum(detected.values())
    counted = "%d of %d mutants detected (%d%%)" % (found, total, round(100 * found / total))
    print("report: " + counted)
    return every, detected, counted


def load_baseline(path):
    try:
        with open(path, encoding="utf-8") as handle:
            lines = [line.strip() for line in handle]
    except (OSError, UnicodeDecodeError) as error:
        stop("cannot read the baseline file %s: %s\nmake it with: %s" % (path, error, REWRITE % path))
    return Counter(line for line in lines if line and not line.startswith("#"))


def renumbered(of_the_file, new):
    """How many new lines differ from a line of the file only in the number of a lambda.

    of_the_file are the lines the check misses, gone or no longer detected. The lines are compared
    with every lambda's number taken out; per such line, the smaller of the two counts are pairs.
    Two lines that are the same with their numbers cannot be on both sides, so only lines with a
    lambda pair up.
    """
    def without_numbers(lines):
        return Counter(LAMBDA_NUMBER.sub(r"\1$<n>", line) for line in lines)
    missed = without_numbers(of_the_file)
    return sum(min(count, missed[line]) for line, count in without_numbers(new).items())


def check(report, path, strictness="strict"):
    every, detected, counted = load_report(report)
    baseline = load_baseline(path)
    name = os.path.basename(path)
    print("%s: %d detected mutants" % (name, sum(baseline.values())))
    lost, gone, new = [], [], []
    for line in sorted(set(baseline) | set(detected)):
        missing = baseline[line] - detected[line]
        still_in_the_report = min(max(missing, 0), every[line] - detected[line])
        lost += [line] * still_in_the_report
        gone += [line] * (max(missing, 0) - still_in_the_report)
        new += [line] * max(-missing, 0)
    for label, lines in (("no longer detected", lost), ("gone from the report", gone),
                         ("new and detected, not in the file", new)):
        for line in lines:
            print("%s: %s" % (label, line))
    if not (lost or gone or new):
        print("ratchet: the detected mutants of the report are the lines of %s" % name)
        summarise("### Mutation ratchet: check, %s\n\n%s. No difference: the detected mutants of the report "
                  "are the lines of %s.\n\n" % (strictness, counted, span(name)))
        return 0
    counts = "%d no longer detected, %d gone from the report, %d new and detected" % (len(lost), len(gone), len(new))
    if strictness == "lenient":
        print("ratchet: lenient: %s; only no longer detected fails the check" % counts)
    else:
        print("ratchet: %s" % counts)
    pairs = renumbered(lost + gone, new)
    if pairs:
        print(LAMBDA_HINT % pairs)
    print("ratchet: if this is the intended state, rewrite the file and commit it: %s" % (REWRITE % path))
    rows = ([("no longer detected", line) for line in lost] + [("gone from the report", line) for line in gone]
            + [("new and detected", line) for line in new])
    summarise(check_summary(strictness, counted, counts, pairs, rows, path))
    if strictness == "lenient" and not lost:
        return 0
    return 1


def update(report, path):
    _, detected, counted = load_report(report)
    lines = sorted(detected.elements())
    by_class = {}
    for line in lines:
        class_name = line.split(" | ", 1)[0]
        by_class.setdefault(class_name, []).append(line)
    try:
        # a line feed after every line on every platform, as the Java library writes it (#25)
        with open(path, "w", encoding="utf-8", newline="\n") as handle:
            handle.write(HEADER)
            for class_name in sorted(by_class):
                handle.write("# " + class_name + "\n")
                for line in by_class[class_name]:
                    handle.write(line + "\n")
    except OSError as error:
        stop("cannot write the baseline file %s: %s" % (path, error))
    print("%s: written with %d detected mutants" % (os.path.basename(path), len(lines)))
    summarise("### Mutation ratchet: update\n\n%s. %s written with %d detected mutants.\n\n"
              % (counted, span(os.path.basename(path)), len(lines)))
    return 0


if len(sys.argv) < 4 or len(sys.argv) > 5 or sys.argv[1] not in ("check", "update"):
    stop(USAGE)
strictness = sys.argv[4] if len(sys.argv) == 5 else "strict"
if strictness not in ("strict", "lenient"):
    stop(USAGE)
if sys.argv[1] == "check":
    sys.exit(check(sys.argv[2], sys.argv[3], strictness))
sys.exit(update(sys.argv[2], sys.argv[3]))
