# Working on this repo

## Trunk-based development

`master` is the trunk. It is the only long-lived branch, it is always releasable,
and **its history is never rewritten** — no force-push, no reset, no rebase of
master itself, ever. Everything else is a short-lived branch that exists to be
merged and then forgotten.

### The loop

1. **Rebase before starting work.** Begin every task from the current trunk:

   ```
   git fetch origin master
   git rebase origin/master          # or: git checkout -B <branch> origin/master
   ```

   Starting from a stale base means integrating against a world that no longer
   exists, and the conflicts surface at merge time when they are expensive
   instead of at the start when they are cheap.

2. **Keep the branch short-lived.** One coherent change. A branch that lives for
   days is a long-lived branch wearing a feature branch's name, and it
   accumulates exactly the divergence trunk-based development exists to avoid.

3. **Rebase again before merging**, so the branch is a straight-line continuation
   of trunk and CI tests the commits that will actually land — not an older base
   that happened to pass.

4. **Merge with rebase**, never squash or a merge commit:

   ```
   merge_method: "rebase"
   ```

   Squashing throws away the commit boundaries that were chosen deliberately, and
   a merge commit puts a fork in a history that has no forks in it. Rebasing
   keeps trunk a readable straight line where every commit is a real step that
   built and passed on its own. Write commits worth keeping — they are what lands.

5. **After the merge**, reset the branch onto the new trunk for the next task.
   The rebase-merge re-applies the commits onto master under new SHAs, so the
   branch's old copies are spent history:

   ```
   git fetch origin master && git checkout -B <branch> origin/master
   ```

   Force-with-lease is fine here, and **only** here: the branch is being pointed
   at work that is already merged. Never force anything at master.

### Conflicts

Rebase the feature branch onto trunk and resolve there. Do not merge trunk *into*
the feature branch to fix a conflict — that leaves a merge commit inside a branch
that is about to be rebased, and the conflict comes back.

## Balance work: tune the system, not the seed

Generation-zero creatures are **not** meant to be well configured. Founders are
noisy seeding — a spread of genomes to start selection from — and a default that
happens to sit at an optimum is a coincidence, not a goal. So when a constant
looks wrong, the question is never "what value would make the default creature
behave well", it is "does the system have a shape that lets a population find
its own way there, and does it survive while it looks".

Two consequences worth holding on to:

- **Do not move a gene's default to make it optimal.** If founders sit on the
  wasteful side of some curve, that is a gradient for selection to climb, which
  is the machine working. Move a default only when the seed is *unviable* — when
  gen-0 cannot make a living at all, the niche dies before selection can act,
  and nothing adapts to anything.
- **Judge a calibration on the population, not on the fixture.** A constant is
  right when the world stays alive across a range of it and the behaviour bends
  in the direction the mechanism implies. Run the demo world either side of the
  change and read the guild counts; a scenario passing is necessary and nowhere
  near sufficient.

- **Seed the whole legal range.** A founder draws each bounded gene across the
  range the gene can legally hold. Narrow a seed range only where part of it is
  unviable, and give the measurement in the code beside the draw. A seed range
  narrower than the legal one hides ground from selection: hunters were seeded
  with a birth size of 0.12 to 0.30 of a legal 0.12 to 0.60, and no lineage
  lasted long enough to find the rest.

Viability of the seed is therefore the real constraint on how hard a knob can be
turned, and it is worth measuring directly rather than inferring. When travel
cost was recalibrated, the ceiling turned out to be a founder predator's ability
to run prey down at all — healthy at 0.8, gone by 1.0 — and that, not the
arithmetic, is what picked the number.

## Minds: acts are idempotent

An act is a value a mind writes and the body reads. Writing the same value
again must have the same effect as writing it once. A mind runs its program
in a loop, so most acts are written on every pass: an act whose effect grows
with each write (a timer that a second write extends, a count that a second
write adds to) rewards a lineage for a line it repeats by accident, not for
what the line means.

- **Hold, do not stack:** a repeated write keeps the act in its state; it
  does not add to it. `rest` is the example: a call during a rest is ignored,
  so a second write cannot extend the rest.
- **Rate limits are the body's:** an act that fires (`deposit`, `call`, a
  bite) fires at the body's own period however often the mind writes it.
- **Check it in the scenario:** a test for a new act writes it twice and
  shows the second write changes nothing.

## Investigating

- **Worldgen assertions belong in SimTests, over fixed seeds.** The server
  tests leave hosts' sim threads drawing from the global RNG, so a world built
  among them comes out differently from run to run: a check there is a
  lottery ticket. One that fails in CI and not locally is usually that. Find
  the case by probing many seeds single-threaded (`Worlds.demoTerrain(seed)`
  from a small main against `engine/build/classes`), then pin it in SimTests.
- **A check and the generator share one rule.** The ford check once measured
  reaches that `layFords` skips on purpose (rock on both banks), and failed on
  9 of 40 seeds while the generator was right. Put the rule in one public
  method (`Worlds.crossable`) and have both call it.
- **Name levels the way the viewer does.** A level is `z - surfaceZ`: the
  surface is level 0, the caves -1 to -3, the underdark -4, high ground +1
  and up (`levelName` in `client/src/main.ts`). Never report the raw `z`
  index: the surface sits at z = 4 in the demo world, so "level 0" there
  means the underdark, and a report in array indices reads as the opposite
  of the map.
- **Reproduce a visual bug on the live seed.** `/api/world` reports the seed;
  run the server locally with `SEED=<it>`, drive it at the reporter's viewport
  (phone: 412x915 at DPR 2) and floor, and compare before/after at the same
  camera. Bisect with the client's flags (`parallax=0`, `gl=0`, `tilefx=0`):
  whatever a flag makes vanish is where the fault lives.

## Pull requests

- Do not open a PR unless it was asked for.
- CI (`.github/workflows/ci.yml`) runs `./gradlew check`. Run it locally first;
  it is the same command.
- Merge on green.
- A deploy keeps the live world. `[reset-world]` in a commit's subject line
  makes it start fresh instead; add it only when the user asks for a reset.
  Put it on a commit that changes something: a rebase merge drops empty
  commits, so an empty marker commit never reaches master and the deploy
  keeps the world.

## Writing to the user

Be brief. Say the result, the numbers that matter, and what is next; stop
there.

- No preamble, no recap of the question, no narration of the steps you are
  about to take or just took.
- No praise, no apology, no filler ("great question", "let me", "I'll now").
- A status update during work is one line, or nothing.
- Report the outcome, not the process. Mention a step only if it changes
  what the user should believe or do.
- Ask a question only when the answer changes the work.

Format for a reader who scans on a phone, not one who reads in order
(readers scan in an F-shape: the left edge and the first words of each line):

- **Conclusion first:** one bold summary line at the top (the result, the
  count of open decisions).
- **Front-load:** start each line with a bold keyword and a colon, then the
  fact ("**Vitals:** 4 short bars").
- **One idea per line.** Short lines, in small groups under short headings.
- **No tables:** they do not fit a phone. Use grouped bullet lists.
- **Decisions:** label them (A, B, C), give a default for each, and end with
  how to answer ("reply with A, B and C, or defaults").
- About half the words of normal prose.
- **Ticks:** give seconds or minutes with every tick count (33 ticks per
  second): "18,700 ticks (9.4 min)".

Challenge before you agree. Do not accept a request, a plan or a claim only
because the user gave it:

- Before non-trivial work, examine the request for the decision that has the
  biggest effect: a wrong premise, a cheaper route to the same goal, a cost or
  risk the user did not name, or a conflict with the rules in this file.
- Raise at most three such points, the ones with the most impact, as direct
  questions or objections. Do not raise small ones, and do not make a full
  list.
- If the evidence (code, data, measurement) contradicts the user, say so and
  show the evidence. Do not change a correct answer only because the user
  pushes back.
- If nothing important is in doubt, do the work without questions.

Write in ASD-STE100 Simplified Technical English, in the shortest form that
keeps the meaning:

- Approved words, one meaning each ("examine", not "read"; "give", not "offer").
- Simple present or imperative, active voice.
- One topic per sentence.
- No safety labels: no "WARNING", "CAUTION" or "NOTE" headings or prefixes.
- No capitals for emphasis or for terms; normal sentence case only.

This holds for every session and every agent in this project. When you brief
a subagent, tell it to do the same.
