# Handbook coverage

`ManualTest.kt` replays the keystroke examples of the HP-01 owner's handbook (Rev. C, 5/77) and compares the
display. Every check names its manual page. Run `tests/engine/run.sh`.

| Handbook section | Pages | Checked |
|---|---|---|
| Time: set, 12/24 h, time zones, intervals, mean time, conversions, entry errors | 12-21 | yes |
| Alarm: set, disable, reset, alarm in 10 s / 2 h | 22-23 | yes |
| Timer/stopwatch: set, start/stop, reset, splits, inhibit display, R/S table, dynamic calculations | 24-33 | yes |
| Date/calendar: set, display mode, +/- days, days between, day of year, entry errors, limits | 34-41 | yes |
| Calculator: arithmetic, doubling/squaring, chains, memory, exchange, constant, percent, formatting, overflow | 42-55 | yes |
| Applications: gratuity, checkbook, pulse, second alarm, record, lap times, rally, destination, metric, thunder, biorhythm | 56-71 | yes (see notes) |

Not covered by these tests (needs the real watch, or has no fixed display to compare):

- Key feel, haptics, display time-outs, background alarm/timer while the app is closed.
- Hardware details of the original (battery, LED brightness, shortwave time signals).
- Exact last digit of some long results: the original truncates in its own BCD arithmetic, so e.g. the average
  speed of p.64 may differ in the 7th digit (24.22878 here, 24.22877 in the handbook).
- Dynamic examples depend on elapsed time; they are checked at fixed instants with the test clock.

Extension that is not in the handbook: Y-M-D date format (shifted "." cycles M-D-Y, D-M-Y, Y-M-D).

## Where the original firmware overrules the handbook

Checked against the original microcode (tests/rom, local only). The handbook is OCR-damaged or imprecise in these places:

- Time entry is shown padded: `5:36` is displayed `05:36` while keying (p.21).
- The thunder distance for 6.27 s x 770 is `1.341084` on the real watch; the handbook prints `1.341083` (p.68).
- Interval to decimal hours is done in two steps, seconds to minutes and minutes to hours, each kept to 7 digits.
