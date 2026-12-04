# Electrolyte Analyzer — Handwritten Sequence Analysis

**Status:** Draft interpretation of three handwritten notebook pages  
**Purpose:** Consolidate the visible workflow and board commands into a readable review document. This is not yet a confirmed hardware protocol.

## 1. Main components mentioned

- **Android app:** Displays operator prompts and sends commands over USB.
- **Probe sensor:** Described in the notes as an optical sensor. The agreed meanings are `1 = probe open` and `0 = probe closed`.
- **Fluid sensor board:** Reports when fluid/sample is detected. The notes refer to values `1` and `10`; the later workflow discussion refers to a Boolean `true`.
- **Motor control board:** Receives motor commands. In the app’s current mapping, `0 = stop`, `1 = fast`, and `2 = slow`.
- **Valve control board:** One note mentions sending `C` to this board.

## 2. Consolidated operator and analyzer flow

1. **Lift the probe.** The app asks the operator to lift the probe and checks the probe sensor.
2. **Confirm the probe is open.** A probe sensor status of `1` means open; `0` means it remains closed. The sample placement prompt should appear only after status `1`.
3. **Place the sample tube.** The app asks the operator to place the probe in the sample tube and confirm with **Yes**.
4. **Start aspiration.** The notes describe sending a motor start command and waiting for the fluid sensor. One page appears to specify command `1`; elsewhere, the app workflow uses `2` for slow motor operation. This command choice needs confirmation.
5. **Wait for fluid detection.** The app should display an aspiration/wait message while monitoring the fluid sensor. On the confirmed detection signal, send motor command `0` to stop.
6. **Continue analysis/calibration.** The notes mention valve command `C`, motor commands `1` (fast) and `2` (slow), AIR command `A`, and CALA command `C`. The exact order and sensor conditions are unclear; see the open questions below.
7. **Finish the run.** The notes mention waiting for a CALA reading, removing the sample tube, closing the probe, and returning to the main menu.

## 3. Commands and signals found in the notes

| Value | Apparent meaning | Confidence / qualification |
|---|---|---|
| `0` | Stop motor | Repeated in notes and matches the app mapping |
| `1` | Fast motor; also appears as a sensor signal and a start command | Meaning depends on which board is speaking |
| `2` | Slow motor | Matches the app mapping; also appears in the analyzer workflow |
| `A` | AIR operation | Written as an AIR command |
| `C` | CALA operation or valve command | Same character appears for two different boards; confirm routing |
| `B` | CALB operation | Present in the app controls, not clearly described in these pages |
| `10` | Possible fluid/sample status | Handwriting is unclear; confirm whether this is a literal value, two bits, or a transcription issue |
| `true` | Fluid-detected status from the later workflow discussion | Confirm its USB byte/string encoding with the board firmware |

## 4. Timing values visible in the notes

The pages appear to mention **200 ms, 400 ms, 500 ms, and 800 ms**. Their exact placement is not reliably readable. One passage seems to associate 400 ms with a motor command and 800 ms / 200 ms with stop commands; another mentions waiting around 400–500 ms around valve/motor operations and before a CALA reading.

Treat these as **unconfirmed timing notes**. Do not use them as fixed delays until the board sequence owner confirms which event each delay follows.

## 5. Items to confirm before treating this as a firmware specification

1. What exact bytes does the fluid sensor send for **no fluid** and **fluid detected**? Are the values `0`, `1`, `10`, or Boolean text such as `true`?
2. Does the fluid sensor signal arrive on the same USB device and input endpoint as the motor control connection?
3. After the operator confirms sample placement, should the motor start with `1` (fast) or `2` (slow)?
4. Which board receives `C` in each step: the valve board or the motor board for CALA?
5. What is the exact order for AIR (`A`), CALA (`C`), and the motor commands? Which sensor signal advances each step?
6. What do the 200 ms, 400 ms, 500 ms, and 800 ms delays apply to?
7. Does a `0` sensor status mean “no fluid” or “probe closed” in each context? The probe sensor and fluid sensor must be distinguished.

## 6. Recommended review sequence

Confirm the signal encoding, board/endpoint mapping, command order, and timing values with the analyzer firmware or hardware owner. Then validate the resulting sequence on the instrument before using it for sample processing. Until those details are confirmed, this document should be used as a discussion draft rather than an executable control specification.
