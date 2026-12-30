#!/usr/bin/env python3
"""Makes app/src/main/assets/edit/functions-ru.tsv: the Russian names of spreadsheet functions and their hints.

    python -I tools/functions-ru.py

Everything comes from LibreOffice of the version the app ships (MPL-2.0): names and descriptions from its Russian
translation, the English names and what belongs to what from its sources. Only the hints of HINTS are ours, they are the
texts of the approved design.
"""

import io
import re
import sys
import urllib.request
from pathlib import Path

TAG = "libreoffice-26.2.7.3"
RAW = "https://raw.githubusercontent.com/LibreOffice"
OUT = Path(__file__).resolve().parent.parent / "app/src/main/assets/edit/functions-ru.tsv"

# docs/design/editing/XlEdit.dc.html
HINTS = {
    "SUM": ("число1; число2; …", "складывает числа"),
    "AVERAGE": ("число1; число2; …", "считает среднее"),
    "IF": ("условие; если да; если нет", "выбирает одно из двух"),
    "MAX": ("число1; число2; …", "находит наибольшее"),
    "MIN": ("число1; число2; …", "находит наименьшее"),
    "COUNT": ("значение1; …", "считает ячейки с числами"),
    "ROUND": ("число; знаки", "округляет число"),
}

# Operators and the parts of table references are in the same list as the functions
NAME = re.compile(r"[A-Z][A-Z0-9._]*$")
ERROR = re.compile(r"#[^ ]+[!?]$|#N/A$")
CSTRING = r'"((?:[^"\\]|\\.)*)"'
NC = re.compile(r"NC_\(\s*" + CSTRING + r"\s*,\s*" + CSTRING + r"\s*\)")
ARRAY = re.compile(r"const TranslateId (\w+?)\[\]\s*=\s*\{(.*?)\};", re.S)
VARIADIC = re.compile(r"1\s*[,;].*2.*(\.\.\.|…)", re.S)


def fetch(repo, path):
    with urllib.request.urlopen(f"{RAW}/{repo}/{TAG}/{path}", timeout=60) as answer:
        return answer.read().decode("utf-8")


def unescape(text):
    return re.sub(r"\\(.)", lambda m: {"n": "\n", "t": "\t"}.get(m[1], m[1]), text)


def po(text):
    """(msgctxt, msgid) -> msgstr, without empty and fuzzy entries."""
    found = {}
    for block in re.split(r"\n\s*\n", text):
        parts, last, fuzzy = {}, None, False
        for line in io.StringIO(block):
            line = line.strip()
            if line.startswith("#,"):
                fuzzy = "fuzzy" in line
            elif line.startswith(("msgctxt ", "msgid ", "msgstr ")):
                last, value = line.split(" ", 1)
                parts[last] = unescape(value[1:-1])
            elif line.startswith('"') and last:
                parts[last] += unescape(line[1:-1])
        if not fuzzy and parts.get("msgstr") and "msgctxt" in parts:
            found[(parts["msgctxt"], parts["msgid"])] = parts["msgstr"]
    return found


def arrays(text):
    """Name of the array -> its strings, as (context, English)."""
    return {name: [(unescape(c), unescape(t)) for c, t in NC.findall(body)] for name, body in ARRAY.findall(text)}


def clean(text):
    return " ".join(text.split())


def lower_first(text):
    return text[:1].lower() + text[1:] if len(text) < 2 or not text[1].isupper() else text


def hint(strings, russian):
    """A description, then pairs of an argument's name and its explanation."""
    if not strings:
        return "", ""
    say = lambda key: clean(russian.get(key, key[1]))
    args, many = [], []

    def flush():
        if many:
            args.extend([f"{n}1" for n in many] + [f"{n}2" for n in many] + ["…"])
            many.clear()

    for i in range(1, len(strings) - 1, 2):
        name = lower_first(say(strings[i])).replace(";", ",")
        if VARIADIC.search(strings[i + 1][1]):
            many.append(name)
        else:
            flush()
            args.append(name)
    flush()
    return "; ".join(args), lower_first(say(strings[0])).rstrip(".")


def main():
    core = lambda path: fetch("core", path)
    ru = {}
    for module in ("formula", "sc", "scaddins"):
        ru.update(po(fetch("translations", f"source/ru/{module}/messages.po")))

    table = core("formula/inc/core_resource.hrc")
    table = table[table.index("RID_STRLIST_FUNCTION_NAMES[] ="):]
    table = table[:table.index("\n};")]
    builtin = re.findall(r"NC_\(\s*" + CSTRING + r"\s*,\s*" + CSTRING + r"\s*\)\s*,\s*(SC_OPCODE_\w+)", table)
    described = arrays(core("sc/inc/scfuncs.hrc"))

    functions, errors = [], []
    for context, english, opcode in builtin:
        russian = clean(ru.get((context, english), english))
        if NAME.match(english):
            functions.append([english, russian, *hint(described.get(opcode + "_ARY"), ru)])
        elif ERROR.match(english):
            errors.append([english, russian, "", ""])
    if not functions or not errors:
        sys.exit("The list of names was not found: the layout of core_resource.hrc changed")

    # The add-ins: analysis, date and pricing functions
    addin = {}
    for name in ("analysis", "datefunc", "pricing"):
        addin.update(arrays(core(f"scaddins/inc/{name}.hrc")))
    have = {row[0] for row in functions}
    names = core("scaddins/inc/strings.hrc")
    for kind, key, context, english in re.findall(
        r"#define\s+(ANALYSIS|DATE|PRICING)_FUNCNAME_(\w+)\s+NC_\(\s*" + CSTRING + r"\s*,\s*" + CSTRING, names
    ):
        if english in have or not NAME.match(english):
            continue
        have.add(english)
        strings = addin.get(f"{kind}_{key}") or addin.get(f"{kind}_FUNCDESC_{key}")
        functions.append([english, clean(ru.get((context, english), english)), *hint(strings, ru)])

    # One Russian name, one function: a later one keeps its English name, so that both directions agree
    taken = {}
    for row in functions:
        key = row[1].upper().replace("Ё", "Е")
        if key in taken:
            print(f"{row[0]} keeps its English name: {row[1]} is {taken[key]}", file=sys.stderr)
            row[1] = row[0]
        else:
            taken[key] = row[0]
        if row[0] in HINTS:
            row[2], row[3] = HINTS[row[0]]

    odd = [row[1] for row in functions if not re.match(r"[^\W\d][\w.]*$", row[1])]
    if odd:
        sys.exit(f"Names the formula reader cannot take: {odd}")

    header = [
        "Russian names of spreadsheet functions and error values, with hints. Made by tools/functions-ru.py, do not edit.",
        f"Source: LibreOffice {TAG.removeprefix('libreoffice-')}, licence MPL-2.0 (https://mozilla.org/MPL/2.0/).",
        f"Russian: https://github.com/LibreOffice/translations/tree/{TAG}/source/ru (formula, sc, scaddins)",
        f"English: https://github.com/LibreOffice/core/tree/{TAG} (formula/inc, sc/inc, scaddins/inc)",
        "Columns, tab separated: English name, Russian name, arguments, what it does.",
    ]
    lines = [f"# {line}" for line in header] + ["\t".join(row) for row in errors + functions]
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")
    print(f"{OUT}: {len(functions)} functions, {len(errors)} errors, "
          f"{sum(not row[3] for row in functions)} without a description, "
          f"{sum(row[0] == row[1] for row in functions)} with the English name")


if __name__ == "__main__":
    main()
