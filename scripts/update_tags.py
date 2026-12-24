"""Collect and validate the next bundled tag snapshot before writing any output."""

import argparse
import json
import re
import shutil
import tempfile
import time
from collections import Counter
from collections.abc import Callable
from datetime import datetime, timezone
from email.utils import parsedate_to_datetime
from pathlib import Path

import requests

if __package__:
    from .tag_catalog import (MAX_BYTES, MAX_INTEGER, MAX_ROWS, MIN_ROWS, TAG_TYPES,
                              TagInfo, atomic_write, decode_json, parse_catalog, read_bounded)
else:
    from tag_catalog import (MAX_BYTES, MAX_INTEGER, MAX_ROWS, MIN_ROWS, TAG_TYPES,
                             TagInfo, atomic_write, decode_json, parse_catalog, read_bounded)

DATA_DIR = Path(__file__).resolve().parents[1] / "data"
API_URL = "https://nhentai.net/api/v2/"
PAGE_SIZE = 100
MAX_PAGES = MAX_ROWS // PAGE_SIZE + 1
MAX_PAGE_BYTES = 1024 * 1024
MAX_ATTEMPTS = 3
MAX_SNAPSHOT_ATTEMPTS = 3
MIN_REQUEST_INTERVAL = 4.2
REQUEST_DEADLINE = 30
MAX_RETRY_DELAY = 60
TRANSACTION = ".tag-catalog-transaction.json"
TRANSACTION_FILES = ("tagsPretty.json", "tags.json", "tagsVersion")
COUNT_CHANGE_PERCENT = 10
MIN_RETAINED_PERCENT = 90
MIN_IDS_FOR_PERCENT_COVERAGE = 10


class CatalogSnapshotChanged(ValueError):
    pass


class CatalogSession(requests.Session):
    def get_redirect_target(self, response):
        # Requests otherwise reads the redirect body while constructing Response.next.
        return None


class CatalogApi:
    def __init__(self, session: requests.Session):
        self.session = session
        self.next_request = 0.0

    def get(self, endpoint: str) -> dict:
        for attempt in range(MAX_ATTEMPTS):
            delay = self.next_request - time.monotonic()
            if delay > 0:
                time.sleep(delay)
            started = time.monotonic()
            self.next_request = started + MIN_REQUEST_INTERVAL
            try:
                with self.session.get(API_URL + endpoint, timeout=(5, 10), stream=True,
                                      allow_redirects=False) as response:
                    if response.status_code in (429, 502, 503, 504):
                        if attempt + 1 == MAX_ATTEMPTS:
                            raise ValueError(f"Tag collection exhausted retries (HTTP {response.status_code})")
                        retry_delay = read_retry_delay(response.headers.get("Retry-After"))
                        self.next_request = max(self.next_request, time.monotonic() + max(2 ** attempt, retry_delay))
                        continue
                    if response.status_code != 200:
                        raise ValueError(f"Tag collection failed (HTTP {response.status_code})")
                    if response.headers.get("Content-Encoding", "identity").lower() != "identity":
                        raise ValueError("Unexpected tag API content encoding")
                    data = bytearray()
                    for block in response.iter_content(4096):
                        if time.monotonic() - started > REQUEST_DEADLINE or len(data) + len(block) > MAX_PAGE_BYTES:
                            raise ValueError("Tag API page exceeded its time or size limit")
                        data.extend(block)
                    if time.monotonic() - started > REQUEST_DEADLINE:
                        raise ValueError("Tag API page exceeded its time limit")
                    return decode_json(data)
            except requests.exceptions.SSLError:
                raise
            except (requests.exceptions.Timeout, requests.exceptions.ConnectionError,
                    requests.exceptions.ChunkedEncodingError) as error:
                if attempt + 1 == MAX_ATTEMPTS:
                    raise ValueError("Tag collection exhausted retries (network error)") from error
                self.next_request = max(self.next_request, time.monotonic() + 2 ** attempt)
        raise AssertionError("Unreachable retry state")


def read_retry_delay(value: str | None) -> float:
    if value is None:
        return 0
    if len(value) > 128:
        raise ValueError("Invalid tag API retry delay")
    if re.fullmatch("[0-9]+", value):
        delay = int(value)
    else:
        date = parsedate_to_datetime(value)
        if date.tzinfo is None:
            raise ValueError("Tag API retry date has no timezone")
        delay = max(0, (date - datetime.now(timezone.utc)).total_seconds())
    if delay > MAX_RETRY_DELAY:
        raise ValueError("Tag API requested a delay outside the retry budget")
    return delay


def collect(get_page: Callable[[str], dict], previous: dict[int, TagInfo]) -> dict[int, TagInfo]:
    observed = {}
    known_by_type = Counter(tag.category for tag in previous.values())
    active_by_type = Counter(tag.category for tag in previous.values() if tag.amount > 0)
    for name, category in TAG_TYPES:
        known = known_by_type[category]
        active = active_by_type[category]
        for attempt in range(1, MAX_SNAPSHOT_ATTEMPTS + 1):
            type_observed = {}
            page_count = None
            page_size = None
            matched = 0
            matched_active = 0
            try:
                for page in range(1, MAX_PAGES + 1):
                    result = get_page(f"tags/{name}?page={page}&per_page={PAGE_SIZE}")
                    advertised = result.get("num_pages") if isinstance(result, dict) else None
                    if type(advertised) is not int or not 1 <= advertised <= MAX_PAGES:
                        raise ValueError(f"Invalid page count for {name} page {page}: {advertised}")
                    if page > advertised or (page_count is not None and page_count != advertised):
                        raise CatalogSnapshotChanged(
                            f"Inconsistent page count for {name}: page {page}, "
                            f"previously {page_count}, now {advertised}")
                    page_count = advertised
                    advertised_page_size = result.get("per_page", PAGE_SIZE)
                    if type(advertised_page_size) is not int or not 1 <= advertised_page_size <= MAX_ROWS:
                        raise ValueError(f"Invalid page size for {name} page {page}: {advertised_page_size}")
                    if page_size is not None and page_size != advertised_page_size:
                        raise CatalogSnapshotChanged(
                            f"Inconsistent page size for {name}: page {page}, "
                            f"previously {page_size}, now {advertised_page_size}")
                    page_size = advertised_page_size
                    rows = result.get("result")
                    if not isinstance(rows, list) or len(rows) > page_size:
                        raise ValueError(f"Invalid tag API result for {name} page {page}")
                    if (not rows or (page < page_count and len(rows) != page_size)):
                        row_count = str(len(rows))
                        raise CatalogSnapshotChanged(
                            f"Incomplete page for {name}: page {page} of {page_count}, "
                            f"received {row_count} rows (expected {page_size})")
                    for row in rows:
                        if not isinstance(row, dict) or not {"id", "name", "count"} <= row.keys():
                            raise ValueError(f"Invalid tag API row in {name} page {page}")
                        tag = TagInfo(row["id"], row["name"], row["count"], category)
                        if tag.id_ in type_observed:
                            raise CatalogSnapshotChanged(
                                f"Duplicate tag ID {tag.id_} while collecting {name} page {page}")
                        if len(observed) + len(type_observed) >= MAX_ROWS:
                            raise ValueError("Catalog row limit exceeded during collection")
                        prior = previous.get(tag.id_)
                        if prior is not None:
                            if prior.category != tag.category:
                                raise ValueError(f"Catalog type changed for tag ID {tag.id_}")
                            matched += 1
                            if prior.amount > 0:
                                matched_active += 1
                        type_observed[tag.id_] = tag
                    if page == page_count:
                        break
                if (known > 0 and matched == 0
                        or known >= MIN_IDS_FOR_PERCENT_COVERAGE
                        and matched * 100 < known * MIN_RETAINED_PERCENT):
                    raise CatalogSnapshotChanged(
                        f"Too many known {name} IDs missing: {matched}/{known} retained")
                if known < MIN_IDS_FOR_PERCENT_COVERAGE and matched_active < active:
                    raise CatalogSnapshotChanged(
                        f"Known {name} IDs with nonzero prior counts missing: {matched_active}/{active} retained")
            except CatalogSnapshotChanged as error:
                if attempt == MAX_SNAPSHOT_ATTEMPTS:
                    raise ValueError(
                        f"Could not collect a consistent {name} snapshot after {attempt} attempts: {error}") from error
                print(f"Retrying {name} snapshot ({attempt}/{MAX_SNAPSHOT_ATTEMPTS}): {error}")
                continue

            collision = set(observed).intersection(type_observed)
            if collision:
                tag_id = min(collision)
                raise ValueError(f"Duplicate tag ID {tag_id} across catalog types")
            observed.update(type_observed)
            print(f"Validated {name}: {page_count} pages, {matched} known IDs")
            break
    if len(observed) < MIN_ROWS:
        raise ValueError("The collected catalog does not meet the minimum size")
    return observed


def merge(previous: dict[int, TagInfo], observed: dict[int, TagInfo]) -> dict[int, TagInfo]:
    result = previous.copy()
    for tag_id, tag in observed.items():
        prior = previous.get(tag_id)
        if prior is not None:
            if prior.category != tag.category:
                raise ValueError(f"Catalog type changed for tag ID {tag_id}")
            if abs(prior.amount - tag.amount) * 100 <= prior.amount * COUNT_CHANGE_PERCENT:
                tag = TagInfo(tag_id, tag.title, prior.amount, tag.category)
        result[tag_id] = tag
    return result


def update_report(previous: dict[int, TagInfo], observed: dict[int, TagInfo],
                  updated: dict[int, TagInfo], revision: int) -> str:
    lines = [
        f"## Tag catalog update (revision {revision})",
        "",
        "Missing upstream IDs are retained in the bundled catalog and listed for review. "
        f"Count changes at or below {COUNT_CHANGE_PERCENT}% are retained from the prior snapshot.",
        "",
        "| Type | API rows | Known IDs | Missing | Added | Renamed | Count changed | Count threshold retained |",
        "| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |",
    ]
    missing_examples = []
    added_examples = []
    rename_examples = []
    for name, category in TAG_TYPES:
        old = {tag_id: tag for tag_id, tag in previous.items() if tag.category == category}
        seen = {tag_id: tag for tag_id, tag in observed.items() if tag.category == category}
        missing = old.keys() - seen.keys()
        added = seen.keys() - old.keys()
        renamed = [tag_id for tag_id in old.keys() & seen.keys()
                   if old[tag_id].title != seen[tag_id].title]
        raw_count_changes = [tag_id for tag_id in old.keys() & seen.keys()
                             if old[tag_id].amount != seen[tag_id].amount]
        applied_count_changes = [tag_id for tag_id in old.keys() & updated.keys()
                                 if old[tag_id].amount != updated[tag_id].amount
                                 and updated[tag_id].category == category]
        retained_counts = len(raw_count_changes) - len(applied_count_changes)
        lines.append(
            f"| {name} | {len(seen)} | {len(old)} | {len(missing)} | {len(added)} | "
            f"{len(renamed)} | {len(applied_count_changes)} | {retained_counts} |")
        missing_examples.extend((name, old[tag_id]) for tag_id in sorted(missing)[:5])
        added_examples.extend((name, seen[tag_id]) for tag_id in sorted(added)[:5])
        rename_examples.extend((name, old[tag_id], seen[tag_id]) for tag_id in sorted(renamed)[:5])

    def code(value: str) -> str:
        return "`" + value.replace("`", "\\`").replace("\n", " ") + "`"

    for title, entries in (("Missing IDs (retained)", missing_examples),
                           ("New IDs", added_examples)):
        if entries:
            lines.extend(["", f"### {title}"])
            for name, tag in entries:
                lines.append(f"- {name}: {code(tag.title)} (ID {tag.id_})")
    if rename_examples:
        lines.extend(["", "### Renamed IDs"])
        for name, before, after in rename_examples:
            lines.append(f"- {name}: {code(before.title)} -> {code(after.title)} (ID {after.id_})")
    if not missing_examples and not added_examples and not rename_examples:
        lines.extend(["", "No missing IDs, additions, or renames."])
    return "\n".join(lines) + "\n"


def recover_snapshot(directory: Path) -> None:
    journal = directory / TRANSACTION
    if not journal.exists():
        return
    state = decode_json(read_bounded(journal, 4096))
    if not isinstance(state, dict) or set(state) != {"directory", "previous"}:
        raise ValueError("Invalid interrupted catalog transaction")
    stage_name = state["directory"]
    previous = state["previous"]
    if (not isinstance(stage_name, str) or not re.fullmatch(r"\.tag-catalog-[A-Za-z0-9_-]+", stage_name)
            or not isinstance(previous, dict) or set(previous) != set(TRANSACTION_FILES)
            or any(type(existed) is not bool for existed in previous.values())):
        raise ValueError("Invalid interrupted catalog transaction")
    staging = directory / stage_name
    if not staging.is_dir():
        raise ValueError("Catalog transaction recovery files are missing")
    backups = {}
    for name, existed in previous.items():
        if not existed:
            continue
        backup = staging / (name + ".previous")
        if not backup.is_file():
            raise ValueError("Catalog transaction recovery files are incomplete")
        backups[name] = read_bounded(backup, MAX_BYTES * 4)
    for name in TRANSACTION_FILES:
        if name in backups:
            atomic_write(directory / name, backups[name])
        else:
            (directory / name).unlink(missing_ok=True)
    journal.unlink()
    shutil.rmtree(staging)


def write_snapshot(directory: Path, contents: dict[str, bytes]) -> None:
    if set(contents) != set(TRANSACTION_FILES):
        raise ValueError("Invalid catalog transaction file set")
    if any(len(content) > MAX_BYTES * 4 for content in contents.values()):
        raise ValueError("Catalog transaction file exceeds size limit")
    stage_name = Path(tempfile.mkdtemp(prefix=".tag-catalog-txn-", dir=directory)).name
    staging = directory / stage_name
    previous = {}
    try:
        for name in TRANSACTION_FILES:
            target = directory / name
            previous[name] = target.is_file()
            if previous[name]:
                atomic_write(staging / (name + ".previous"), read_bounded(target, MAX_BYTES * 4))
            atomic_write(staging / (name + ".next"), contents[name])
        atomic_write(directory / TRANSACTION, json.dumps(
            {"directory": stage_name, "previous": previous}, separators=(",", ":")).encode("utf-8"))
        try:
            for name in TRANSACTION_FILES:
                atomic_write(directory / name, read_bounded(staging / (name + ".next"), MAX_BYTES * 4))
        except BaseException:
            recover_snapshot(directory)
            raise
        (directory / TRANSACTION).unlink()
        shutil.rmtree(staging)
    finally:
        # Without a journal no target has changed, so an incomplete preparation is disposable.
        if (directory / TRANSACTION).exists():
            recover_snapshot(directory)
        elif staging.exists():
            shutil.rmtree(staging)


def update_snapshot(directory: Path, get_page: Callable[[str], dict], report_path: Path | None = None) -> bool:
    directory.mkdir(parents=True, exist_ok=True)
    recover_snapshot(directory)
    catalog = directory / "tags.json"
    version = directory / "tagsVersion"
    previous = parse_catalog(read_bounded(catalog, MAX_BYTES))
    current_version = read_bounded(version, 32).decode("ascii").strip()
    if not re.fullmatch("[1-9][0-9]*", current_version) or int(current_version) >= MAX_INTEGER:
        raise ValueError("Invalid or exhausted bundled catalog revision")
    observed = collect(get_page, previous)
    updated = merge(previous, observed)
    next_version = int(current_version) + (updated != previous)
    report = update_report(previous, observed, updated, next_version)
    if report_path is not None:
        report_path.parent.mkdir(parents=True, exist_ok=True)
        report_path.write_text(report, encoding="utf-8", newline="\n")
    if updated == previous:
        print(report, end="")
        print("No catalog changes")
        return False

    tags = sorted(updated.values(), key=lambda tag: (tag.category, tag.id_))
    rows = [tag.to_list() for tag in tags]
    compact = json.dumps(rows, separators=(",", ":")).encode("utf-8")
    if len(rows) > MAX_ROWS or len(compact) > MAX_BYTES:
        raise ValueError("Merged catalog exceeds its row or byte limit")
    pretty = json.dumps(rows, indent=4).encode("utf-8")
    new_ids = len(updated.keys() - previous.keys())
    renamed = sum(previous[tag_id].title != updated[tag_id].title for tag_id in previous)
    changed_counts = sum(previous[tag_id].amount != updated[tag_id].amount for tag_id in previous)
    write_snapshot(directory, {
        "tagsPretty.json": pretty,
        "tags.json": compact,
        "tagsVersion": f"{next_version}\n".encode("ascii"),
    })
    print(report, end="")
    print(f"Catalog update: {new_ids} added, {renamed} renamed, {changed_counts} count changes")
    return True


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--report-path", type=Path)
    args = parser.parse_args()
    with CatalogSession() as session:
        session.trust_env = False
        session.headers["User-Agent"] = "NReader/tag-update-ci (https://github.com/TheSkyC/NReader)"
        session.headers["Accept-Encoding"] = "identity"
        update_snapshot(DATA_DIR, CatalogApi(session).get, args.report_path)


if __name__ == "__main__":
    main()
