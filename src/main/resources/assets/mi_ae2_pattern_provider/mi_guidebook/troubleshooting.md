---
navigation:
  title: "Troubleshooting"
  icon: "modern_industrialization:guidebook"
  parent: index.md
  position: 7
---

# Troubleshooting

| Symptom | Most likely cause | Fix |
| --- | --- | --- |
| Craft is stuck showing **Waiting** in the terminal | The hatch has no room for the products, so it refuses ingredients | Let the network pull the products out, or make room in it; see below |
| Nothing happens at all | No power, no machines inserted, or a crafting pattern instead of a processing one | See below |
| Quantum module refuses to go in | It only fits a Processing Array controller | Expected everywhere else — use <ItemLink id="mi_ae2_pattern_provider:advanced_overclock_module" /> |
| A huge craft restarts after a reload | Upstream `recipeEnergy` `long`/`int` truncation | Keep the Quantum module off that recipe |
| A fluid output vanishes when a craft produces several fluids | Upstream multi-fluid feasibility bug | Split the recipe into separate crafts |
| Jade / TOP says **Device Offline** | No cable, no channel, or the network is unpowered | Check the cable and give the hatch a channel |

Note: placing **multiple provider hatches** in the same array does **not** cause Structure Invalid — they share work
via one-active-hatch-at-a-time rotation (see [Patterns & Autocrafting](patterns.md)). Just avoid mixing in vanilla
MI item/fluid output hatches in that array.

## "Waiting" in the ME terminal

Waiting is not a failure — AE2 retries every tick. What it usually means here:

* **The output slots are full.** The hatch refuses the whole push rather than accepting ingredients it cannot
  turn into products (products would be destroyed otherwise). Let the network drain the hatch's output, or free
  space in the network's storage, and the craft continues on the next tick.
* **The batch had to be split.** Large crafts are run as several smaller batches so nothing is lost. The craft
  completes normally, just in more steps.
* **The batch size is enormous.** A single push is capped at `input slots × Integer.MAX_VALUE` per ingredient. A
  pattern that exceeds that is refused as a whole and retried forever — split the pattern into a couple of smaller
  ones.

## The craft never starts

Check, in this order:

1. **Is the array formed and powered?** The controller should be lit and the energy input hatch supplied with MI
   cables. Remember the array's EU/t is `recipe EU/t × batch size` — a 256-parallel array needs a lot of power.
2. **Are there machines inside the array?** Open the controller and insert the electric single-block machines whose
   recipes you want. No machines = nothing the array can run.
3. **Is the pattern a processing pattern?** A crafting pattern (<ItemLink id="ae2:crafting_pattern" />, 3×3 grid) cannot
   be executed by a machine. Re-encode a <ItemLink id="ae2:processing_pattern" /> in processing mode in your
   <ItemLink id="ae2:pattern_encoding_terminal" />.
4. **Does the pattern's output match what the inserted machines actually produce?** AE2 only cares about the
   pattern's declared outputs; the array produces what the machine produces. If they disagree, the craft waits for
   items that will never exist.
5. **Is the hatch online?** Hover it with Jade/TOP: **Device Online** means the network sees it.

## After a reload, a different hatch takes over the order

If you save and quit in the middle of a craft, the order may be continued by a **different** provider hatch after
you come back: the materials end up in hatch B instead of the one that pushed them (A). This is expected — "who is
currently working" is deliberately **not** stored in the save (otherwise a reload could pin an order to the wrong
hatch forever), so when AE2 retries it may pick another hatch that carries the same pattern.

**The result is unaffected**: the hatch that takes over locks its own output slots, products still return to the
network and the craft completes normally. No manual action is needed; once the order is done both hatches are back
to "either may take the next one".

## The Quantum module does not add parallel

* Make sure it is in a **Processing Array controller** — that is the only place parallel applies. In any other
  machine, quantum and advanced modules behave identically.
* Check the multiplier: `config/mi_ae2_pattern_provider-common.toml` → `parallel_multiplier`
  (2–16, default 4), or the in-game config screen (Mods → this mod → Config). The startup log prints the file path.
* Remember the multiplier is a **ceiling**: if the array's inputs or its output space only allow 3 batches, you get
  3 batches no matter what the config says.

## Upstream issues that a higher multiplier amplifies

These come from the upstream array code, not from this mod, but they are worth avoiding:

* **Packer's quantum upgrade and the Fusion Reactor**: their total EU is high enough that `total EU × multiplier`
  can exceed `2^31`, which corrupts the in-progress craft across a reload (upstream writes the value as a `long`
  and reads it back as an `int`). With the Quantum module fitted, prefer a plain Advanced module on those.
* **Recipes with several fluid outputs**: the feasibility check does not subtract one fluid output's space from the
  next, so a share can be truncated and lost. Split such recipes into separate crafts.
* **Recipes with probability outputs**: those outputs are not part of the feasibility check at all, so a roll that
  does not fit is lost. This can already happen at the vanilla 64× ceiling.

## Modules are missing from JEI / how to open this guide

The overclock modules are in **MI's own creative tab**, right after MI's Overdrive Module. JEI builds its item
list from creative tab contents, so an item that is in no tab is in no JEI list either — if you cannot find them,
search MI's general tab.

This guide is part of MI's own Guidebook (<ItemLink id="modern_industrialization:guidebook" />): right-click MI's Guidebook
and pick *ME Pattern Provider Hatch* in the left sidebar. There is no separate handbook item from this mod.
