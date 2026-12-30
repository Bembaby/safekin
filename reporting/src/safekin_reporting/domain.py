"""One closed week of daily totals. A missing calendar day never becomes zero."""

from __future__ import annotations

from dataclasses import dataclass
from datetime import date, timedelta
from enum import StrEnum
from math import ceil
from statistics import median

START = date(2026, 12, 1)
END = date(2026, 12, 7)
EFFECTIVE = date(2026, 12, 8)
SOURCE = "synthetic-combined-steps"
ZONE = "America/New_York"


class ExportId(StrEnum):
    WEEK = "week"
    ZERO = "zero"
    EMPTY = "empty"
    INVALID = "invalid"


class Status(StrEnum):
    PENDING = "pending"
    READY = "ready"
    FAILED = "failed"


@dataclass(frozen=True)
class Day:
    date: date
    steps: int | None


@dataclass(frozen=True)
class Period:
    start: date = START
    end: date = END

    def __post_init__(self) -> None:
        if not START <= self.start <= self.end <= END:
            raise ValueError("Invalid period")

    def dates(self) -> tuple[date, ...]:
        return tuple(
            self.start + timedelta(days=i) for i in range((self.end - self.start).days + 1)
        )


@dataclass(frozen=True)
class Result:
    export_id: ExportId
    status: Status
    days: tuple[Day, ...] = ()

    def window(self, period: Period) -> Result:
        days = tuple(day for day in self.days if period.start <= day.date <= period.end)
        return Result(self.export_id, self.status, days)


@dataclass(frozen=True)
class Facts:
    period: Period
    recorded: int
    missing: tuple[date, ...]
    median_steps: float | None

    def describe(self) -> str:
        total = self.recorded + len(self.missing)
        count = f"Daily steps recorded on {self.recorded} of {total} days."
        if total == 1:
            count = (
                "One daily total was recorded." if self.recorded else "No daily total was recorded."
            )
        if self.median_steps is None:
            return count + " Too few readings to show a median."
        value = f"{self.median_steps:,.1f}".removesuffix(".0")
        return count + f" The median was {value} steps."


def summarize(period: Period, days: tuple[Day, ...]) -> Facts:
    if tuple(day.date for day in days) != period.dates():
        raise ValueError("Incomplete calendar")
    readings = [day.steps for day in days if day.steps is not None]
    missing = tuple(day.date for day in days if day.steps is None)
    enough = len(readings) >= max(2, ceil(len(days) * 0.7))
    return Facts(period, len(readings), missing, median(readings) if enough else None)
