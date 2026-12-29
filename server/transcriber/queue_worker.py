#!/usr/bin/env python3
"""Long-running worker that transcribes and summarizes the books Chris picks, plus new arrivals.

Each pass handles, in order: the books the Voice app asked for (one JSON file per request
in requests/, written by the site's POST /api/transcripts/requests), the paths listed in
priority.txt (one per line), then every .m4b under the library that wasn't there when the
worker was first started (.known-books lists those). File dates can't tell: Libation keeps
Audible's original dates, so a new download can look years old. The rest of the library is left alone unless
--all is given. Every book is summarized right after its transcript (summarize.py), and
books transcribed before summaries existed get theirs at the end of the pass. Files whose
output is current are skipped, unless a request says "force" (to redo a book, for example
to add word times). When a pass finds nothing to do, the worker sleeps, and wakes early for
a new request.

When update.sh installs new code, the worker notices between books (or while idle) and exits
with code 75, so systemd starts it again on the new code without cutting a book short.
"""

import argparse
import json
import logging
import re
import sys
import time
from pathlib import Path

import summarize
from transcribe import DEFAULT_OUT, is_up_to_date, transcribe

HERE = Path(__file__).resolve().parent
DEFAULT_LIBRARY = Path("/mnt/f/Libation")
DEFAULT_PRIORITY = HERE / "priority.txt"

RESTART_EXIT = 75

log = logging.getLogger("voice-transcriber")


def code_stamp() -> dict[str, float]:
    """Modification times of the worker's own code, to notice when update.sh replaces it."""
    return {p.name: p.stat().st_mtime for p in HERE.glob("*.py")}


class CodeChanged(Exception):
    pass


STARTED_WITH: dict[str, float] = {}


def check_code() -> None:
    if STARTED_WITH and code_stamp() != STARTED_WITH:
        raise CodeChanged


def read_priority(path: Path) -> list[Path]:
    if not path.exists():
        return []
    lines = (line.strip() for line in path.read_text(encoding="utf-8").splitlines())
    return [Path(line) for line in lines if line and not line.startswith("#")]


def known_books(out_dir: Path, library: Path) -> set[str]:
    """The books that were in the library when the worker first ran, kept in a file; any
    other book is new."""
    path = out_dir / ".known-books"
    if not path.exists():
        out_dir.mkdir(parents=True, exist_ok=True)
        books = sorted(str(p.resolve()) for p in library.rglob("*.m4b"))
        tmp = path.with_name(path.name + ".tmp")
        tmp.write_text("".join(f"{b}\n" for b in books), encoding="utf-8")
        tmp.replace(path)
        log.info("%d books already in the library; only books added after now count as new", len(books))
    return {line for line in path.read_text(encoding="utf-8").splitlines() if line}


def match_key(name: str) -> str:
    """The same key the app's transcriptMatchKey makes: letters and digits, lowercased."""
    return re.sub(r"[^0-9a-z]", "", name.lower())


def requests_dir(out_dir: Path) -> Path:
    return out_dir / "requests"


def read_requests(out_dir: Path, library: Path) -> tuple[list[Path], set[Path]]:
    """The library books the app (or redo.txt) asked for, oldest request first, and those of
    them to transcribe again even though their transcript is current. Requests for a book that
    is already transcribed, or that isn't in the library, are removed."""
    folder = requests_dir(out_dir)
    if not folder.is_dir():
        return [], set()
    files = sorted(folder.glob("*.json"), key=lambda f: f.stat().st_mtime)
    if not files:
        return [], set()
    by_key = {match_key(p.stem): p for p in library.rglob("*.m4b")}
    books = []
    forced = set()
    for file in files:
        try:
            request = json.loads(file.read_text(encoding="utf-8"))
            name = str(request["name"])
            force = request.get("force") is True
        except (OSError, ValueError, KeyError, TypeError, AttributeError):
            log.warning("unreadable request %s", file)
            file.unlink(missing_ok=True)
            continue
        audio = by_key.get(match_key(name))
        if audio is None:
            log.warning("requested book not in the library: %s", name)
            file.unlink(missing_ok=True)
        elif not force and is_up_to_date(audio, out_dir):
            file.unlink(missing_ok=True)
        elif audio not in books:
            log.info("requested %s%s", audio, " (again)" if force else "")
            books.append(audio)
        if force and audio is not None:
            forced.add(audio)
    return books, forced


def build_queue(library: Path, out_dir: Path, priority_file: Path, everything: bool) -> tuple[list[Path], set[Path]]:
    requested, forced = read_requests(out_dir, library)
    priority = [p for p in read_priority(priority_file) if p.is_file()]
    seen = {p.resolve() for p in requested}
    priority = [p for p in priority if p.resolve() not in seen]
    seen |= {p.resolve() for p in priority}
    known = set() if everything else known_books(out_dir, library)
    rest = sorted(
        (p for p in library.rglob("*.m4b") if p.resolve() not in seen and str(p.resolve()) not in known),
        key=lambda p: str(p),
    )
    return requested + priority + rest, forced


def summarize_book(audio: Path, out_dir: Path) -> bool:
    try:
        stats = summarize.summarize(audio, out_dir)
    except Exception:
        # Ollama may be down or busy; the summaries are picked up again next pass
        log.exception("summaries failed %s", audio)
        return False
    if stats:
        log.info(
            "summarized %s chapters=%d half_hours=%d written=%d wall=%.0fs",
            audio,
            stats["chapters"],
            stats["half_hours"],
            stats["written"],
            stats["wall_s"],
        )
    return stats is not None


def run_pass(library: Path, out_dir: Path, priority_file: Path, everything: bool = False) -> int:
    done = 0
    queue, forced = build_queue(library, out_dir, priority_file, everything)
    for audio in queue:
        check_code()
        force = audio in forced
        if force or not is_up_to_date(audio, out_dir):
            log.info("start %s", audio)
            try:
                stats = transcribe(audio, out_dir, force=force)
            except Exception:
                log.exception("failed %s", audio)
                continue
            if stats:
                done += 1
                log.info(
                    "done %s duration=%.0fs wall=%.0fs speed=%.1fx segments=%d",
                    audio,
                    stats["duration_s"],
                    stats["wall_s"],
                    stats["speed"],
                    stats["segments"],
                )
        if summarize_book(audio, out_dir):
            done += 1
        # a request is done once its book is
        for request in requests_dir(out_dir).glob("*.json") if requests_dir(out_dir).is_dir() else []:
            try:
                if match_key(str(json.loads(request.read_text(encoding="utf-8"))["name"])) == match_key(audio.stem):
                    request.unlink(missing_ok=True)
            except (OSError, ValueError, KeyError, TypeError):
                pass
        if read_requests_waiting(out_dir, queue):
            # a new request goes ahead of the rest of this pass
            break
    else:
        # books transcribed before summaries existed
        for audio in transcribed_books(library, out_dir):
            check_code()
            if summarize_book(audio, out_dir):
                done += 1
            if any(requests_dir(out_dir).glob("*.json")) if requests_dir(out_dir).is_dir() else False:
                break
    return done


def read_requests_waiting(out_dir: Path, queue: list[Path]) -> bool:
    """True when a request came in for a book that isn't in this pass's queue."""
    folder = requests_dir(out_dir)
    if not folder.is_dir():
        return False
    queued = {match_key(p.stem) for p in queue}
    for request in folder.glob("*.json"):
        try:
            if match_key(str(json.loads(request.read_text(encoding="utf-8"))["name"])) not in queued:
                return True
        except (OSError, ValueError, KeyError, TypeError):
            return True
    return False


def transcribed_books(library: Path, out_dir: Path) -> list[Path]:
    """Library books that have a transcript, most recently transcribed first."""
    books = [p for p in library.rglob("*.m4b") if (out_dir / f"{p.stem}.json").exists()]
    books.sort(key=lambda p: (out_dir / f"{p.stem}.json").stat().st_mtime, reverse=True)
    return books


def idle(out_dir: Path, seconds: int) -> None:
    """Sleeps up to `seconds`, waking early when the app asks for a book."""
    deadline = time.monotonic() + seconds
    folder = requests_dir(out_dir)
    while time.monotonic() < deadline:
        if folder.is_dir() and any(folder.glob("*.json")):
            return
        check_code()
        time.sleep(30)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--library", type=Path, default=DEFAULT_LIBRARY)
    parser.add_argument("--out", type=Path, default=DEFAULT_OUT)
    parser.add_argument("--priority", type=Path, default=DEFAULT_PRIORITY)
    parser.add_argument("--idle-sleep", type=int, default=3600, help="seconds between rescans when idle")
    parser.add_argument("--once", action="store_true", help="exit after one pass")
    parser.add_argument("--all", action="store_true", help="also transcribe the books already in the library")
    args = parser.parse_args()

    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
    if not args.once:
        STARTED_WITH.update(code_stamp())
    try:
        while True:
            done = run_pass(args.library, args.out, args.priority, args.all)
            log.info("pass complete, %d transcribed", done)
            if args.once:
                return 0
            if done == 0:
                idle(args.out, args.idle_sleep)
    except CodeChanged:
        log.info("new code installed, restarting")
        return RESTART_EXIT


if __name__ == "__main__":
    sys.exit(main())
