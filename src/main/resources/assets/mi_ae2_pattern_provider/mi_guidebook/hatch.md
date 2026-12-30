---
navigation:
  title: "The Hatch"
  icon: "modern_industrialization:me_pattern_provider_hatch"
  parent: index.md
  position: 2
item_ids:
  - modern_industrialization:me_pattern_provider_hatch
  - modern_industrialization:me_extended_pattern_provider_hatch
---

# The Hatch

<BlockImage id="modern_industrialization:me_pattern_provider_hatch" scale="6" />

<ItemLink id="modern_industrialization:me_pattern_provider_hatch" /> is a MI machine block, so it behaves like
every other MI hatch — with three additions: it is an AE2 network node, an AE2 pattern provider, and it packs four
hatches into one block.

## Four hatches in one block

| Hatch it replaces | Slots | Capacity per slot |
| --- | --- | --- |
| Item input | **36** (page 1) | **unbounded** (`Integer.MAX_VALUE`) |
| Fluid input | **36** (page 2) | **unbounded** (`Integer.MAX_VALUE` mB) |
| Item output | **72** (pages 3 & 4) | 64 |
| Fluid output | **36** (page 5) | **unbounded** (`Integer.MAX_VALUE` mB) |

**Right-click with a wrench** to open this MI slot GUI: slots are split into **5 pages** (4×9 = 36 per page) with
**◀ / ▶** buttons and a page label at the bottom strip. Right-clicking bare-handed opens the AE2 pattern screen instead.

The input side is unbounded on purpose: AE2 pushes a whole pattern's worth of ingredients in one go, and a single
slot has to be able to swallow it. The **output** side is deliberately *not* unbounded — read the next section.

## Why the output slots stay at 64

The Processing Array decides how many batches it can run by asking the hatch **how much room its output slots
have left**, and then inserts into those same slots for real. If the hatch claimed infinite space, the array would
happily plan a 64-machine batch, the real insert would keep only 64 items per slot, and tesseract would
**silently discard** the rest — the ME crafting job would then wait forever for products that no longer exist.

So the output slots report the truth (64 per slot, 72 slots = **4608 items** of buffer), and the array splits large
crafts into several smaller batches instead of losing anything. Total energy is unchanged by that splitting.

To make sure the two views can never drift apart, the hatch also runs an **output capacity guard** before
accepting any ingredients: it compares the space its capacity query promises with what a real insert can deliver,
and refuses the whole push if they disagree. The job then simply shows as *Waiting* in the ME terminal and AE2
retries every tick — better a pause than vanished products.

## The two GUIs

| Click with | Opens |
| --- | --- |
| Empty hand | <ItemLink id="ae2:pattern_provider" /> interface (put patterns in here) |
| Any **wrench** | The **MI machine** interface: every configurable item/fluid slot, so you can pull out stuck contents by hand |

MI recognises wrenches through the common `c:tools/wrench` tag, so wrenches from other mods work just as well as
MI's own.

<Row gap="12">
  <ItemImage id="modern_industrialization:me_pattern_provider_hatch" />
  <ItemImage id="ae2:pattern_provider" />
  <ItemImage id="ae2:processing_pattern" />
</Row>

## Output spreading

When a craft produces several different items, the hatch spreads them across the 72 output slots (pages 3 and 4):
every product gets at least one slot of its own, and any slots left over go to the product that needs them most.
This keeps a recipe with one bulky output and one small output from being limited by a single slot.

## Naming in the ME terminal

The hatch uses a short automatic name in the ME terminal based on its multiblock (**no long "… Pattern Supply Hatch" suffix**):

* If you renamed it yourself (or gave it an AE custom name): your **custom name wins**.
* On a Processing Array: `<work block name> Processing Array` (for example *Electric Blast Furnace Processing Array*).
  If the work block itself was renamed on an anvil, its custom name is used as-is (without the suffix).
* On an ordinary MI multiblock (electric blast furnace, distillery, …): just the **controller's name**
  (for example *Electric Blast Furnace*), without a suffix.
* Not formed yet (no controller found): falls back to the default name *ME Pattern Supply Hatch*
  (*ME Extended Pattern Supply Hatch* for the extended hatch).

The detection is generic — it looks for a work block through the tesseract `ComponentStackHolder` interface, so
arrays from other mods (for example Industrialization Overdrive's multi-block Processing Array) are recognised too,
and it does not treat an upgrade item sitting in an upgrade slot as a work block.

## Status in Jade / The One Probe

Hovering the hatch shows **Device Online** or **Device Offline**, exactly like AE2's own machines. Both plugins are
independent of AE2's shared tooltip extension point, so other MI machines' tooltips are unaffected. Jade and TOP
are optional.

## Several providers per array (only one works at a time)

An array used to accept a single ME Pattern Provider Hatch. It now accepts **several** — without ExtendedAE the basic
hatch only has 9 pattern slots, which is often not enough. The rule is **one active provider at a time**:

* exactly one hatch takes the order, locks its output slots and receives the products;
* the others **lock all their output slots empty** and **refuse new orders**, yielding to the active one;
* once the active hatch has delivered its own products (about two seconds), it releases the claim and the next
  hatch may take over.

**Note:** the output-slot locks of a provider are **managed by the mod** — they are cleared and re-set on every
order (including locks you set by hand), so products can only land in the hatch that is actually working. If you
want to control slots manually, use an interface hatch instead. [Patterns & Autocrafting](patterns.md) explains why.
