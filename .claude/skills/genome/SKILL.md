---
name: genome
description: Analyse one or more uploaded creature genomes (.genome files, as the inspector's save button writes them) -- what the mind does, how far the creature is from its founder, and its program with registers marked. Use whenever the user uploads or attaches a .genome file, pastes an encoded genome string, or asks to analyse, read or compare a creature's genome or mind. With several files in order, also say how the line drifted from one to the next.
---

# Genome analysis

The input is one or more `.genome` files: one line each, the encoded genome
(`GenomeCodec`). Uploaded files are under `/root/.claude/uploads/`, or at the
path the message names. A pasted string works the same: write it to a file in
the scratchpad first.

## 1 · Get the facts

```
./gradlew -q :engine:classes
java -cp engine/build/classes/java/main net.hedinger.prototype.sim.GenomeReport <files, oldest first>
```

`GenomeReport` prints, per file:

- **Clade, strategy, mutation rate.**
- **Every gene** against 2,000 founder draws of the same clade: the middle
  95% of founders, and a verdict (`founder-like`, `low`, `high`,
  `as founded`, `beyond all founders (±x%)`).
- **Colour:** the 3 markers, the distance from founder grey (0.5 each),
  the mate reach.
- **Mind:** length, the nearest seed program (forager, hunter,
  hitch-hiker) and how many of its lines survive in order, then the
  disassembly. A network mind has no listing.
- **Drift** (several files): every gene that changed, and the lines kept
  from one program to the next.

Founders are random within ranges (`Worlds.founderGenome`), so no single
founder is on record: "deviation from the founder" means deviation from
that founder spread, from grey, and from the seed program.

## 2 · Write the answer

In the order below, in the phone format and ASD-STE100 of CLAUDE.md.

### Sentence 1 · what the mind does

One sentence: the creature's behaviour as the program and the genes
produce it together. Read the program for what it writes to which actuator
under which condition, then let the genes say how that act plays out
(the reference below). Examples of the form:

- "Grazes until a threat comes within a quarter of its sight, then flees;
  a slow, choosy grazer (pace 0.47, greed 0.58) that waits until its
  store is 65% full before it buds."
- "Hunts the weakest prey in sight and holds a chase for 1,800 ticks; it
  never courts, because no line writes `mate`."

Name only what the program can reach. A line that writes an actuator under
a skip that is never taken does nothing: say so if it matters.

### Sentence 2 · how it differs from the founder

One sentence: the largest deviations, in order of effect. Use the
verdicts, the colour distance and the seed lines kept. Example:
"It has lost its taste for company (gregariousness 0, below every founder),
kept 13 of the forager seed's 14 lines, and is still founder grey."

### Then · the mind, as a page

The mind goes on an interactive page, not in the chat: the user chose it
over an image and over plain text. Tapping a register lights every line
that reads or writes it, and tapping a line shows what it does and the
genes that shape it.

1. Copy `page.html` (this folder) into the scratchpad as
   `mind-<id>.html`, one file per creature, so each keeps its own URL.
2. Fill the one `DATA` block at the top of its script. Change nothing else.
   - `title`: "<Role> #<id> · its mind"; `sub`: length, passes per tick,
     sexual or asexual.
   - `what`, `dev`: sentences 1 and 2 above.
   - `acts`: one card per actuator the program really drives:
     heading, what and when, the line, the register that feeds it.
   - `regs`: all 12 registers, R0 first: a short name and what it holds
     ("zero, never written" for one that is only read; "unused, never
     read" for one that is only written).
   - `lines`: one per disassembly line, pc marker (`>`) and number
     dropped, with its kind: `act` (writes an actuator), `skip`, `gated`
     (the line after a skip), `dead` (changes nothing that is read later),
     or `set`. Give each a one-sentence note, and genes on the act lines
     (`["pace 0.99", "greed 2.44"]`), the ones the reference below names
     for that act.
3. Publish it with the Artifact tool (`quickstart` with intent `other`
   first, then publish the file; icon `chip`).

The register colours are fixed in the page (R0 red, R1 orange, R2 yellow,
R3 green, R4 blue, R5 purple, R6 brown, R7 grey, R8 dark red, R9 dark
orange, R10 dark yellow, R11 dark green), so a register reads the same in
every creature's page.

In the chat, give the two sentences and the page link, nothing more.

### With several files

After the mind, a short **drift** group: the genes that moved most from
the first file to the last, with direction, and how much of the program
survived. One line per gene.

## Reference · reading a program

- **Two lines per tick:** the program runs 2 lines each tick, in a loop
  (`Brain.DEFAULT_STEPS_PER_TICK`), so a 32-line program goes round in 16
  ticks. A long program reacts slowly.
- **R0 is the carry:** every line that produces a value (SET, MOV, the
  arithmetic, GT, SENSE, WRITE) also leaves it in R0. So `act mate = R0`
  writes what the line before it produced. Trace R0 line by line; it is
  the most common source of a wrong reading.
- **Registers persist** across ticks and start at 0. A register that is
  read but never written is always 0.
- **For a hunter, `seek` forage (0.1) is the hunt:** it bites what it
  reaches, the same as `seek` prey.
- **Skip lines:** `skip next if …` gates only the line after it. Chains of
  skips build if-else.
- **Writes:** most actuators act when written above 0.5. A write holds
  until the program writes the actuator again.
- **`seek` (the intent):** the magnitude names a target, the sign flips it
  (negative steers away): 0.1 forage patch, 0.25 kin, 0.5 prey, 1 threat,
  2 item, 4 waypoint, 8 fixture. Seeking forage grazes on arrival,
  seeking prey bites, seeking an item takes it; steering away never acts.
- **`prey`:** which quarry a hunter prefers: 0 or 0.1 nearest, 0.25
  biggest meal, 0.5 weakest, 1 or more the easiest meal per bite.
- **`tile`:** which ground to seek: −0.1 shade, −0.25 damp, −0.5 warm,
  −1 cool.
- **`turn`:** the body ignores it today, so a write there does nothing.
- **Reserved slots:** `sprint` and `vertical` are gone; their slots now
  mean `tile` and `prey`.
- **`seek water until …`:** one instruction that drinks to the level it
  names.
- **Instinct:** a newborn forages at the `instinct` gene's throttle until
  the program first writes. A program that never writes `seek` leaves
  the instinct running.

## Reference · genes that shape each act

The program names an act; these genes decide how it plays out. Name the
ones that are far from the founders when they shape an act the program
uses.

- **Walking:** `pace` is the walking speed (the throttle's size is not
  read); `speed` is the top speed, used only to flee or chase. `cast`
  (search cast) is how widely a body combs ground when its target is out
  of sight.
- **Sight:** `los` (range) and `fov` (angle) bound what any seek can find;
  `dark` (night eye) is how much light the eye needs.
- **Foraging:** `greed` is when a meal starts (0 waits until starving and
  gorges, high never stops snacking) and how thin a tile may be grazed
  before the body leaves it for richer ground; a hunter's `prey` choice
  weighs size by it. `det` (determination) is how much better a new goal
  must be before the body gives up the current one.
- **Hunting:** `pred` (predatory) is the gain on the prey channel; for a
  parasite it is also how much bigger a host must be. Glycogen ends a
  chase; a `patience` key in an old file is ignored.
- **Fleeing and company:** `xeno` (xenophobia) flees bigger and unlike
  bodies and narrows the mate reach; `greg` (gregariousness) draws the
  body to similar bodies; `bold` (boldness) reduces flight.
- **Breeding:** `sex` (sexuality, above 0.5 is sexual) decides whether the
  `mate` actuator courts or the body buds alone. `reproF` is how full the
  store must be before it breeds, `reproC` what each young costs, `litter`
  how many young per birth, `born` their size, `milk` their start.
- **Climate:** `topt` and `tband` are the comfort band in degrees,
  `thermo` how much warmth the body makes, `coat` its insulation; they
  decide what `tile` warm/cool seeking is for.
- **Colour:** the markers are the mate signal: two bodies mate only within
  the mate reach (0.30, less for a xenophobic line).

Names and meanings come from `AgentIO` (actuators, sensors), `Brain`
(opcodes) and `Genome` (genes). When a gene's effect is in doubt, read its
doc comment there rather than guessing.
